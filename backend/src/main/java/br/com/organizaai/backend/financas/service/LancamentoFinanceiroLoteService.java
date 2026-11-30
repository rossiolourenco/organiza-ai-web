package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.AjusteEmRotaPropriaException;
import br.com.organizaai.backend.financas.dominio.CategoriaArquivadaException;
import br.com.organizaai.backend.financas.dominio.CategoriaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.LancamentoNaoEncontradoException;
import br.com.organizaai.backend.financas.dominio.NaturezaIncompativelException;
import br.com.organizaai.backend.financas.dominio.TransferenciaEmParException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.AcaoLoteLancamentoRequest;
import br.com.organizaai.backend.financas.dto.ItemAcaoLoteRequest;
import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Ações em lote sobre lançamentos digitados pelo usuário (F1-T06, RF-033/RN-103/RN-112).
 *
 * <p><b>Atômico:</b> carrega e confere todos os itens (existência, espaço, transferência, versão e, no caso de
 * mudar categoria, a natureza) antes de alterar qualquer linha; um item inválido/vencido deixa todos intactos.
 * A gravação é uma única transação com {@code @Version}; a corrida real no {@code flush} vira 409 e desfaz o
 * lote. Não há {@code Idempotency-Key}: a versão por item é a barreira contra reaplicação (D189).</p>
 *
 * <p><b>Transferência:</b> a perna é uma unidade com a outra (RN-021); qualquer item de transferência recusa o
 * lote com 422 {@code TRANSFERENCIA_EM_PAR} e o cliente usa a rota do grupo. <b>Trilha:</b> uma linha
 * {@code ALTERAR}/{@code EXCLUIR} por item, na mesma transação (ADR-0008).</p>
 *
 * <p><b>Dívida (F1-T08):</b> a validação carrega um lançamento por item (no máximo 100 SELECTs por lote). É
 * aceitável no volume pessoal; consolidar em uma consulta por ids
 * ({@code findByIdInAndEspacoId}) quando o dashboard medir o p95.</p>
 */
@Service
public class LancamentoFinanceiroLoteService {

    private final LancamentoFinanceiroRepository lancamentos;
    private final CategoriaFinanceiraRepository categorias;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public LancamentoFinanceiroLoteService(LancamentoFinanceiroRepository lancamentos,
                                           CategoriaFinanceiraRepository categorias,
                                           ContextoEspacoRls contextoRls,
                                           AuditoriaFinanceiraService auditoria) {
        this.lancamentos = lancamentos;
        this.categorias = categorias;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /**
     * Executa a ação nos itens e devolve a quantidade afetada.
     *
     * @throws LancamentoNaoEncontradoException  id inexistente/de outro espaço
     * @throws ConflitoConcorrenciaException     versão vencida em qualquer item
     * @throws TransferenciaEmParException       item é perna de transferência
     * @throws CategoriaNaoEncontradaException   categoria do filtro de mudança não existe no espaço
     * @throws CategoriaArquivadaException       categoria de destino arquivada
     * @throws NaturezaIncompativelException     categoria de natureza diferente do tipo do item
     * @throws ValorInvalidoException            ação/data/categoria/ids repetidos inválidos
     */
    @Transactional
    public int executar(Long usuarioId, Long espacoId, AcaoLoteLancamentoRequest dados) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
        Acao acao = Acao.de(dados.acao());
        exigirSemRepeticao(dados.itens());

        LocalDate pagoEm = null;
        CategoriaFinanceira categoria = null;
        switch (acao) {
            case MARCAR_PAGO -> pagoEm = dataObrigatoria(dados.pagoEm());
            case MARCAR_PENDENTE, EXCLUIR -> {
                // Sem campo adicional: o estado é o próprio pagoEm nulo / a remoção.
            }
            case MUDAR_CATEGORIA -> {
                categoria = categoriaDeDestino(espacoId, dados.categoriaId());
                exigirCategoriaAtiva(categoria);
            }
        }

        List<LancamentoFinanceiro> carregados = new ArrayList<>(dados.itens().size());
        for (ItemAcaoLoteRequest item : dados.itens()) {
            LancamentoFinanceiro lancamento = lancamentos.findByIdAndEspacoId(item.id(), espacoId)
                .orElseThrow(LancamentoNaoEncontradoException::new);
            if (lancamento.getTipo() == TipoLancamento.TRANSFERENCIA) {
                throw new TransferenciaEmParException();
            }
            if (lancamento.getTipo() == TipoLancamento.AJUSTE) {
                throw new AjusteEmRotaPropriaException();
            }
            if (!Objects.equals(item.versao(), lancamento.getVersao())) {
                throw conflito();
            }
            if (categoria != null) {
                validarNatureza(lancamento, categoria);
            }
            carregados.add(lancamento);
        }

        List<Map<String, Object>> antes = carregados.stream().map(RetratoLancamento::de).toList();
        if (acao == Acao.EXCLUIR) {
            excluir(usuarioId, espacoId, carregados, antes);
        } else {
            aplicar(usuarioId, espacoId, acao, pagoEm, categoria, carregados, antes);
        }
        return carregados.size();
    }

    private void aplicar(Long usuarioId, Long espacoId, Acao acao, LocalDate pagoEm,
                         CategoriaFinanceira categoria, List<LancamentoFinanceiro> carregados,
                         List<Map<String, Object>> antes) {
        for (LancamentoFinanceiro lancamento : carregados) {
            if (acao == Acao.MARCAR_PAGO) {
                lancamento.setPagoEm(pagoEm);
            } else if (acao == Acao.MARCAR_PENDENTE) {
                lancamento.setPagoEm(null);
            } else if (acao == Acao.MUDAR_CATEGORIA) {
                lancamento.setCategoriaId(categoria.getId());
            }
            lancamento.setAtualizadoPor(usuarioId);
            lancamento.setAtualizadoEm(Instant.now());
        }
        List<LancamentoFinanceiro> salvos = gravar(carregados);
        for (int i = 0; i < salvos.size(); i++) {
            auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO,
                salvos.get(i).getId(), OperacaoAuditoria.ALTERAR, antes.get(i), RetratoLancamento.de(salvos.get(i)));
        }
    }

    private void excluir(Long usuarioId, Long espacoId, List<LancamentoFinanceiro> carregados,
                         List<Map<String, Object>> antes) {
        try {
            lancamentos.deleteAll(carregados);
            lancamentos.flush();
        } catch (OptimisticLockingFailureException perdida) {
            throw conflito();
        }
        for (int i = 0; i < carregados.size(); i++) {
            auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO,
                carregados.get(i).getId(), OperacaoAuditoria.EXCLUIR, antes.get(i), null);
        }
    }

    private List<LancamentoFinanceiro> gravar(List<LancamentoFinanceiro> carregados) {
        try {
            return lancamentos.saveAllAndFlush(carregados);
        } catch (OptimisticLockingFailureException perdida) {
            throw conflito();
        }
    }

    /**
     * Defesa em profundidade da lista: o DTO já recusa vazio/maior/nulo, mas o serviço também não pode deixar
     * um item nulo virar NPE nem aceitar uma seleção fora do contrato.
     */
    private static void exigirSemRepeticao(List<ItemAcaoLoteRequest> itens) {
        if (itens == null || itens.isEmpty()) {
            throw valorInvalido("itens", "Informe ao menos um lançamento.");
        }
        if (itens.size() > 100) {
            throw valorInvalido("itens", "Uma ação em lote aceita no máximo 100 lançamentos.");
        }
        Set<Long> ids = new HashSet<>();
        for (ItemAcaoLoteRequest item : itens) {
            if (item == null) {
                throw valorInvalido("itens", "Lançamento obrigatório.");
            }
            if (!ids.add(item.id())) {
                throw valorInvalido("itens", "Há lançamentos repetidos na seleção.");
            }
        }
    }

    private static LocalDate dataObrigatoria(LocalDate pagoEm) {
        if (pagoEm == null) {
            throw valorInvalido("pagoEm", "Informe a data de pagamento.");
        }
        if (pagoEm.getYear() < 1 || pagoEm.getYear() > 9999) {
            throw valorInvalido("pagoEm",
                "Data inválida. Use AAAA-MM-DD entre 0001-01-01 e 9999-12-31.");
        }
        return pagoEm;
    }

    private CategoriaFinanceira categoriaDeDestino(Long espacoId, Long categoriaId) {
        if (categoriaId == null || categoriaId <= 0) {
            throw valorInvalido("categoriaId", "Informe a categoria de destino.");
        }
        return categorias.findByIdAndEspacoId(categoriaId, espacoId)
            .orElseThrow(CategoriaNaoEncontradaException::new);
    }

    private static void exigirCategoriaAtiva(CategoriaFinanceira categoria) {
        if (categoria.arquivada()) {
            throw new CategoriaArquivadaException("A categoria está arquivada. Desarquive-a para usar.");
        }
    }

    private static void validarNatureza(LancamentoFinanceiro lancamento, CategoriaFinanceira categoria) {
        NaturezaCategoria esperada = switch (lancamento.getTipo()) {
            case RECEITA -> NaturezaCategoria.RECEITA;
            case DESPESA -> NaturezaCategoria.DESPESA;
            case TRANSFERENCIA -> throw new TransferenciaEmParException();
            case AJUSTE -> throw new AjusteEmRotaPropriaException();
        };
        if (categoria.getNatureza() != esperada) {
            throw new NaturezaIncompativelException("categoriaId",
                "O lançamento " + lancamento.getId() + " é de "
                    + (esperada == NaturezaCategoria.RECEITA ? "receita" : "despesa")
                    + " e a categoria escolhida é de "
                    + (categoria.getNatureza() == NaturezaCategoria.RECEITA ? "receita" : "despesa") + ".");
        }
    }

    private static ConflitoConcorrenciaException conflito() {
        return new ConflitoConcorrenciaException(
            "Um dos lançamentos foi alterado por outra sessão. Recarregue e tente novamente.");
    }

    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem,
            List.of(new br.com.organizaai.backend.financas.dominio.ErroCampo(campo, mensagem)));
    }

    /** Operações aceitas na rota (o DTO também restringe; o serviço é a defesa em profundidade). */
    private enum Acao {
        MARCAR_PAGO,
        MARCAR_PENDENTE,
        MUDAR_CATEGORIA,
        EXCLUIR;

        static Acao de(String texto) {
            if (texto == null) {
                throw valorInvalido("acao", "Ação obrigatória.");
            }
            try {
                return valueOf(texto.strip());
            } catch (IllegalArgumentException invalida) {
                throw valorInvalido("acao",
                    "Ação inválida. Use MARCAR_PAGO, MARCAR_PENDENTE, MUDAR_CATEGORIA ou EXCLUIR.");
            }
        }
    }
}
