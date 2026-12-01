package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.EstouroAritmeticoException;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.dominio.ResumoFinanceiro;
import br.com.organizaai.backend.financas.dominio.ResumoFinanceiro.CategoriaDaArvore;
import br.com.organizaai.backend.financas.dominio.ResumoFinanceiro.DespesaCategoria;
import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioCategoria;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioTipo;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resumo financeiro do dashboard (RF-060, F1-T08).
 *
 * <p><b>Leitura pura:</b> transação somente leitura, contexto de RLS ({@code app.usuario_id}/
 * {@code app.espaco_id}) e nenhuma trilha/chave/lock. O espaço vem do servidor; toda consulta filtra por ele
 * e a RLS é a segunda camada (ADR-0005/ADR-0006).</p>
 *
 * <p><b>Saldos reaproveitados (RN-010/011/014/015):</b> o serviço chama
 * {@link SaldoFinanceiroService#calcular(Long, Long, LocalDate, boolean)} com
 * {@code incluirArquivadas=true} duas vezes — uma sem data (o "hoje" no fuso do espaço, RN-080) e outra no
 * fim do mês — e separa em Java as contas ativas (total) e arquivadas (bloco separado, RN-015). Quando o
 * fim do mês é o próprio hoje, a primeira chamada é reaproveitada. A fórmula do saldo continua num único
 * lugar (F1-T05); o dashboard não repete a consulta de saldo nem carrega lançamentos na memória.</p>
 *
 * <p><b>Fluxos do mês (RF-060):</b> receitas e despesas por competência ({@code data}), pagas e pendentes,
 * com os tipos fixos {@link TipoLancamento#RECEITA}/{@link TipoLancamento#DESPESA}; transferência e ajuste
 * não são receita/despesa (RN-022/RN-012). O resultado é {@link ResumoFinanceiro#resultadoDoMes}. As
 * despesas por categoria são agrupadas pela raiz no domínio (RN-060/RN-070).</p>
 *
 * <p><b>Próximas contas:</b> uma consulta, pendentes de receita/despesa com {@code data >= hoje}, ordem
 * {@code data, id} e limite {@value #LIMITE_PROXIMAS_CONTAS}. É o recorte da F1-T08; o módulo de contas a
 * pagar/receber com lembretes é a F2-T09. Não há N+1: conta e categoria vêm dos mapas já carregados.</p>
 *
 * <p><b>Ordem das consultas (concorrência benigna):</b> os mapas de conta e categoria são carregados
 * <b>depois</b> das três consultas de lançamentos (somas por tipo, somas por categoria e próximas
 * pendentes). Um lançamento criado por outra requisição entre as consultas só pode apontar para conta e
 * categoria que já existiam (as FKs {@code RESTRICT} impedem apagá-las em uso), então a leitura posterior
 * as encontra e o resumo resolve os nomes em vez de falhar com 500. A conta é lida por
 * {@link ContaFinanceiraRepository#findByEspacoIdOrderByNomeAsc(Long)} (o {@code hojeSaldos} continua
 * fornecendo só os totais e a lista da RN-015). Custo fixo: 3 agregações + 1 leitura de categorias + 1
 * leitura de contas.</p>
 *
 * <p><b>Falha alta (D160/D161/D165):</b> moeda/agregado/categoria/estouro de valor <b>gravado</b> é estado
 * de servidor, não entrada do cliente; o serviço converte em {@link IllegalStateException} (500 genérico com
 * correlação) com o original suprimido, nunca 4xx de entrada nem número errado. As mensagens carregam no
 * máximo o id da conta/categoria, nunca o valor em centavos (que iria ao log).</p>
 */
@Service
public class ResumoFinanceiroService {

    /** Teto de próximas contas no dashboard; o restante é a lista paginada da F1-T06/F2-T09. */
    static final int LIMITE_PROXIMAS_CONTAS = 10;

    private static final List<TipoLancamento> TIPOS_RECEITA_DESPESA =
        List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA);

    private final SaldoFinanceiroService saldos;
    private final LancamentoFinanceiroRepository lancamentos;
    private final ContaFinanceiraRepository contas;
    private final CategoriaFinanceiraRepository categorias;
    private final ContextoEspacoRls contextoRls;

    public ResumoFinanceiroService(SaldoFinanceiroService saldos, LancamentoFinanceiroRepository lancamentos,
                                   ContaFinanceiraRepository contas, CategoriaFinanceiraRepository categorias,
                                   ContextoEspacoRls contextoRls) {
        this.saldos = saldos;
        this.lancamentos = lancamentos;
        this.contas = contas;
        this.categorias = categorias;
        this.contextoRls = contextoRls;
    }

    /**
     * Monta o resumo do espaço.
     *
     * @throws IllegalStateException dado gravado incoerente, moeda inválida ou estouro aritmético (500)
     */
    @Transactional(readOnly = true)
    public ResumoDoEspaco calcular(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);

        SaldosDoEspaco hojeSaldos = saldos.calcular(usuarioId, espacoId, null, true);
        LocalDate hoje = hojeSaldos.hoje();
        LocalDate mesInicio = hoje.withDayOfMonth(1);
        LocalDate mesFim = hoje.withDayOfMonth(hoje.lengthOfMonth());
        SaldosDoEspaco fimSaldos = mesFim.equals(hoje)
            ? hojeSaldos : saldos.calcular(usuarioId, espacoId, mesFim, true);
        Moeda moeda = hojeSaldos.moeda();

        Set<Long> contasDoSaldo = new HashSet<>();
        Dinheiro saldoTotal = Dinheiro.zero(moeda);
        Dinheiro saldoArquivadas = Dinheiro.zero(moeda);
        for (SaldosDoEspaco.SaldoDeConta saldo : hojeSaldos.contas()) {
            ContaFinanceira conta = saldo.conta();
            if (conta == null || conta.getId() == null || !contasDoSaldo.add(conta.getId())) {
                throw new IllegalStateException("Conta repetida ou sem id no resumo financeiro.");
            }
            if (conta.arquivada()) {
                saldoArquivadas = somarComFalhaAlta(saldoArquivadas, saldo.realizado(), espacoId);
            } else {
                saldoTotal = somarComFalhaAlta(saldoTotal, saldo.realizado(), espacoId);
            }
        }

        Dinheiro saldoPrevistoFimMes = Dinheiro.zero(moeda);
        for (SaldosDoEspaco.SaldoDeConta saldo : fimSaldos.contas()) {
            if (saldo.conta() != null && !saldo.conta().arquivada()) {
                saldoPrevistoFimMes = somarComFalhaAlta(saldoPrevistoFimMes, saldo.previsto(), espacoId);
            }
        }

        try {
            Dinheiro receitasMes = Dinheiro.zero(moeda);
            Dinheiro despesasMes = Dinheiro.zero(moeda);
            for (SomatorioTipo soma : lancamentos.somarPorTipoNoPeriodo(espacoId, mesInicio, mesFim,
                TIPOS_RECEITA_DESPESA)) {
                validarSomatorio(soma);
                Dinheiro total = Dinheiro.de(soma.getTotal(), moeda);
                switch (soma.getTipo()) {
                    case RECEITA -> receitasMes = receitasMes.somar(total);
                    case DESPESA -> despesasMes = despesasMes.somar(total);
                    default -> throw new IllegalStateException(
                        "Resumo recebeu tipo que não é receita/despesa: " + soma.getTipo());
                }
            }
            Dinheiro resultadoMes = ResumoFinanceiro.resultadoDoMes(receitasMes, despesasMes);

            Map<Long, Dinheiro> despesasPorCategoria = new LinkedHashMap<>();
            for (SomatorioCategoria soma : lancamentos.somarDespesasPorCategoriaNoPeriodo(espacoId,
                mesInicio, mesFim, TipoLancamento.DESPESA)) {
                if (soma == null || soma.getCategoriaId() == null || soma.getTotal() == null) {
                    throw new IllegalStateException("Agregado de despesa por categoria incompleto.");
                }
                despesasPorCategoria.merge(soma.getCategoriaId(), Dinheiro.de(soma.getTotal(), moeda),
                    Dinheiro::somar);
            }

            List<LancamentoFinanceiro> proximas = lancamentos.proximasPendentes(espacoId, hoje,
                TIPOS_RECEITA_DESPESA, PageRequest.of(0, LIMITE_PROXIMAS_CONTAS));

            // Só depois das três consultas de lançamentos: um lançamento criado por outra requisição entre
            // elas aponta para conta/categoria que já existia (FK RESTRICT impede apagá-la em uso) e a
            // leitura seguinte a encontra. Carregar os mapas antes deixaria o resumo sensível a essa corrida
            // benigna e um lançamento recém-criado viraria 500.
            List<CategoriaFinanceira> todasCategorias = categorias.findByEspacoId(espacoId);
            Map<Long, CategoriaFinanceira> categoriasPorId = new LinkedHashMap<>();
            List<CategoriaDaArvore> arvore = new ArrayList<>(todasCategorias.size());
            for (CategoriaFinanceira categoria : todasCategorias) {
                if (categoria == null || categoria.getId() == null || categoria.getNome() == null
                    || categoria.getNome().isBlank()) {
                    throw new IllegalStateException("Categoria inválida no resumo financeiro.");
                }
                if (categoriasPorId.put(categoria.getId(), categoria) != null) {
                    throw new IllegalStateException(
                        "Categoria repetida no resumo financeiro: " + categoria.getId());
                }
                arvore.add(new CategoriaDaArvore(categoria.getId(), categoria.getCategoriaPaiId(),
                    categoria.getNome(), categoria.getCor()));
            }

            Map<Long, ContaFinanceira> contasPorId = new LinkedHashMap<>();
            for (ContaFinanceira conta : contas.findByEspacoIdOrderByNomeAsc(espacoId)) {
                if (conta == null || conta.getId() == null || conta.getNome() == null
                    || conta.getNome().isBlank()) {
                    throw new IllegalStateException("Conta inválida no resumo financeiro.");
                }
                if (contasPorId.put(conta.getId(), conta) != null) {
                    throw new IllegalStateException("Conta repetida no resumo financeiro: " + conta.getId());
                }
            }

            List<DespesaCategoria> porCategoria =
                ResumoFinanceiro.agruparDespesasPorRaiz(arvore, despesasPorCategoria);
            List<ResumoDoEspaco.ProximaConta> proximasContas = new ArrayList<>(proximas.size());
            for (LancamentoFinanceiro lancamento : proximas) {
                proximasContas.add(proximaConta(lancamento, contasPorId, categoriasPorId));
            }

            return new ResumoDoEspaco(hoje, mesInicio, mesFim, moeda, saldoTotal, saldoArquivadas,
                saldoPrevistoFimMes, receitasMes, despesasMes, resultadoMes, porCategoria,
                proximasContas);
        } catch (EstouroAritmeticoException estouro) {
            throw falhaAlta("Estouro aritmético no resumo financeiro do espaço " + espacoId
                + ": valor gravado fora do intervalo de long em centavos.", estouro);
        }
    }

    private static void validarSomatorio(SomatorioTipo soma) {
        if (soma == null || soma.getTipo() == null || soma.getTotal() == null) {
            throw new IllegalStateException("Agregado de receita/despesa incompleto no resumo financeiro.");
        }
    }

    /**
     * Próxima conta com conta/categoria resolvidas nos mapas já carregados (sem N+1). O lançamento precisa
     * ser receita/despesa com conta e categoria do espaço, valor positivo e a moeda da conta; qualquer
     * divergência é dado corrompido e falha alto.
     */
    private static ResumoDoEspaco.ProximaConta proximaConta(LancamentoFinanceiro lancamento,
                                                            Map<Long, ContaFinanceira> contasPorId,
                                                            Map<Long, CategoriaFinanceira> categoriasPorId) {
        if (lancamento == null || lancamento.getId() == null || lancamento.getTipo() == null
            || lancamento.getData() == null || lancamento.getDescricao() == null
            || lancamento.getDescricao().isBlank() || lancamento.getValorCentavos() <= 0) {
            throw new IllegalStateException("Lançamento inválido nas próximas contas do resumo.");
        }
        ContaFinanceira conta = lancamento.getContaId() == null ? null : contasPorId.get(lancamento.getContaId());
        CategoriaFinanceira categoria = lancamento.getCategoriaId() == null ? null
            : categoriasPorId.get(lancamento.getCategoriaId());
        if (conta == null || categoria == null) {
            throw new IllegalStateException("Próxima conta " + lancamento.getId()
                + " aponta para conta/categoria ausente do espaço.");
        }
        if (lancamento.getMoeda() == null || !lancamento.getMoeda().equals(conta.getMoeda())) {
            throw new IllegalStateException("Moeda do lançamento " + lancamento.getId()
                + " difere da moeda da conta " + conta.getId() + ".");
        }
        return new ResumoDoEspaco.ProximaConta(lancamento.getId(), lancamento.getTipo(),
            lancamento.getDescricao(), lancamento.getValorCentavos(), lancamento.getMoeda(),
            lancamento.getData(), conta.getId(), conta.getNome(), categoria.getId(), categoria.getNome());
    }

    /**
     * Falha alta de valor lido do banco (D160/D161/D165). O erro original fica como <b>suprimido</b>, nunca
     * como causa: o {@code ExceptionHandlerExceptionResolver} do Spring procura handler também na cadeia de
     * causas, e um {@code ErroDominio} ali faria o 500 virar 422, culpando a requisição por um estado
     * gravado. O suprimido preserva o contexto para o log sem esse efeito.
     */
    private static IllegalStateException falhaAlta(String mensagem, RuntimeException original) {
        IllegalStateException falha = new IllegalStateException(mensagem);
        falha.addSuppressed(original);
        return falha;
    }

    /** Soma de saldo lido do banco; estouro vira falha alta (D165) em vez de 422 de entrada. */
    private static Dinheiro somarComFalhaAlta(Dinheiro total, Dinheiro parcela, long espacoId) {
        try {
            return total.somar(parcela);
        } catch (EstouroAritmeticoException estouro) {
            throw falhaAlta("Estouro aritmético no resumo financeiro do espaço " + espacoId
                + ": valor gravado fora do intervalo de long em centavos.", estouro);
        }
    }
}
