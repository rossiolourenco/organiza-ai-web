package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.CategoriaArquivadaException;
import br.com.organizaai.backend.financas.dominio.CategoriaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.ContaArquivadaException;
import br.com.organizaai.backend.financas.dominio.ContaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LancamentoNaoEncontradoException;
import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dominio.MoedaIncompativelException;
import br.com.organizaai.backend.financas.dominio.NaturezaIncompativelException;
import br.com.organizaai.backend.financas.dominio.TransferenciaEmParException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroCriacaoRequest;
import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Casos de uso dos lançamentos de receita/despesa (RF-030/031/033, F1-T03).
 *
 * <p>Todo método abre transação, define o contexto de RLS (<code>app.usuario_id</code>/<code>app.espaco_id</code>)
 * e só enxerga o espaço do usuário autenticado — o {@code espacoId} vem do servidor, nunca do cliente (ADR-0005,
 * ADR-0006). Lançamento, conta ou categoria de outro espaço é indistinguível de inexistente: 404
 * {@code NAO_ENCONTRADO}.</p>
 *
 * <p><b>Dinheiro:</b> o valor é {@code long} positivo em centavos (ADR-0003), o sinal vem do tipo (RN-012) e a
 * moeda é a da conta (RN-005). Nenhum saldo é calculado aqui (F1-T05).</p>
 *
 * <p><b>Conta/categoria:</b> as duas precisam ser do espaço e a categoria precisa ter a natureza do tipo
 * (RN-071). Conta/categoria arquivada não aceita lançamento novo nem troca para ela; em um lançamento que já as
 * usa, a edição de outros campos continua permitida (o histórico não fica imutável por arquivamento).</p>
 *
 * <p><b>Concorrência:</b> o {@code PUT} exige a {@code versao} lida pelo cliente (RN-103) e a gravação usa
 * {@code @Version}; duas transações com a mesma versão fazem uma receber 409 {@code CONFLITO_CONCORRENCIA} em
 * vez de sobrescrever.</p>
 *
 * <p><b>Auditoria:</b> criação, edição e exclusão gravam na trilha append-only (ADR-0008) na mesma transação com
 * o retrato antes/depois. Nenhuma linha é apagada ou alterada na trilha por este serviço.</p>
 *
 * <p><b>Transferências</b> (F1-T04, D123): a perna de uma transferência é editada/excluída pela rota do grupo
 * ({@code /api/financas/transferencias/{grupoId}}); aqui o {@code PUT}/{@code DELETE} de uma perna responde 422
 * {@code TRANSFERENCIA_EM_PAR}, para não deixar o par inconsistente. A leitura continua normal.</p>
 */
@Service
public class LancamentoFinanceiroService {

    /** Mesmo limite do DTO/coluna: defesa em profundidade para chamadas internas. */
    private static final int DESCRICAO_MAXIMA = 200;

    /** Mesmo limite do DTO: a coluna é TEXT, o limite é de contrato/abuso. */
    private static final int OBSERVACAO_MAXIMA = 2000;

    /** Caracteres que a descrição não pode ter (mesma defesa das contas/categorias, D19/D24). */
    private static final Pattern DESCRICAO_INVALIDA =
        Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /** Descrição precisa ter conteúdo real: ao menos uma letra ou número. */
    private static final Pattern TEXTO_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    /**
     * Observação aceita texto livre, mas não caracteres de controle (exceto \n, \t e \r), invisíveis
     * (formato/bidi, par substituto solto, uso privado) nem `<`/`>`: é devolvida crua para web/app e não pode
     * virar HTML (mesma defesa da descrição).
     */
    private static final Pattern OBSERVACAO_INVALIDA =
        Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\p{Cf}\\p{Cs}\\p{Co}<>]");

    private final LancamentoFinanceiroRepository lancamentos;
    private final ContaFinanceiraRepository contas;
    private final CategoriaFinanceiraRepository categorias;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public LancamentoFinanceiroService(LancamentoFinanceiroRepository lancamentos,
                                       ContaFinanceiraRepository contas,
                                       CategoriaFinanceiraRepository categorias,
                                       ContextoEspacoRls contextoRls,
                                       AuditoriaFinanceiraService auditoria) {
        this.lancamentos = lancamentos;
        this.contas = contas;
        this.categorias = categorias;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /** Lista os lançamentos do espaço, mais recentes primeiro (data desc, id desc). */
    @Transactional(readOnly = true)
    public List<LancamentoFinanceiro> listar(Long usuarioId, Long espacoId) {
        definirContexto(usuarioId, espacoId);
        return lancamentos.findByEspacoIdOrderByDataDescIdDesc(espacoId);
    }

    /** Lançamento do espaço ou 404 (inclusive para id de outro espaço). */
    @Transactional(readOnly = true)
    public LancamentoFinanceiro buscar(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        return carregar(id, espacoId);
    }

    /**
     * Cria o lançamento com a moeda da conta. Idempotência e resposta de replay são responsabilidade do
     * controller (via {@code IdempotenciaFinanceira}), que envolve este método na mesma transação do efeito +
     * chave.
     */
    @Transactional
    public LancamentoFinanceiro criar(Long usuarioId, Long espacoId, LancamentoFinanceiroCriacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        TipoLancamento tipo = tipo(dados.tipo());
        ContaFinanceira conta = contaDoEspaco(espacoId, dados.contaId());
        CategoriaFinanceira categoria = categoriaDoEspaco(espacoId, dados.categoriaId());
        validarMoeda(dados.moeda(), conta.getMoeda());
        exigirContaAtiva(conta);
        exigirCategoriaAtiva(categoria);
        validarNatureza(tipo, categoria);

        LancamentoFinanceiro lancamento = new LancamentoFinanceiro();
        lancamento.setEspacoId(espacoId);
        lancamento.setCriadoPor(usuarioId);
        lancamento.setAtualizadoPor(usuarioId);
        aplicar(lancamento, dados, tipo, conta);
        lancamento = gravar(lancamento);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, lancamento.getId(),
            OperacaoAuditoria.CRIAR, null, retrato(lancamento));
        return lancamento;
    }

    /**
     * Substituição completa (RC-06) com controle otimista pela {@code versao} enviada. Conta/categoria arquivada
     * só é recusada quando é uma troca; manter a já usada preserva o histórico editável.
     */
    @Transactional
    public LancamentoFinanceiro atualizar(Long usuarioId, Long espacoId, Long id,
                                          LancamentoFinanceiroAtualizacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        LancamentoFinanceiro lancamento = carregar(id, espacoId);
        exigirNaoTransferencia(lancamento);
        TipoLancamento tipo = tipo(dados.tipo());
        ContaFinanceira conta = contaDoEspaco(espacoId, dados.contaId());
        CategoriaFinanceira categoria = categoriaDoEspaco(espacoId, dados.categoriaId());
        validarMoeda(dados.moeda(), conta.getMoeda());
        if (conta.arquivada() && !Objects.equals(conta.getId(), lancamento.getContaId())) {
            throw new ContaArquivadaException("A conta está arquivada. Desarquive-a para usar.");
        }
        if (categoria.arquivada() && !Objects.equals(categoria.getId(), lancamento.getCategoriaId())) {
            throw new CategoriaArquivadaException("A categoria está arquivada. Desarquive-a para usar.");
        }
        validarNatureza(tipo, categoria);
        if (!Objects.equals(dados.versao(), lancamento.getVersao())) {
            throw new ConflitoConcorrenciaException(
                "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
        }

        Map<String, Object> antes = retrato(lancamento);
        aplicar(lancamento, dados, tipo, conta);
        lancamento.setAtualizadoPor(usuarioId);
        lancamento.setAtualizadoEm(Instant.now());
        lancamento = gravar(lancamento);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, lancamento.getId(),
            OperacaoAuditoria.ALTERAR, antes, retrato(lancamento));
        return lancamento;
    }

    /** Exclui o lançamento (204). Editável/excluível por ser digitado pelo usuário (RN-110, ADR-0008). */
    @Transactional
    public void excluir(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        LancamentoFinanceiro lancamento = carregar(id, espacoId);
        exigirNaoTransferencia(lancamento);
        Map<String, Object> antes = retrato(lancamento);
        try {
            lancamentos.delete(lancamento);
            lancamentos.flush();
        } catch (OptimisticLockingFailureException perdida) {
            // Outra transação alterou/excluiu o lançamento entre o carregamento e o flush: o @Version evita o
            // DELETE cego (0 linhas) e a resposta é 409, nunca 500.
            throw new ConflitoConcorrenciaException(
                "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
        }
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, id,
            OperacaoAuditoria.EXCLUIR, antes, null);
    }

    private LancamentoFinanceiro carregar(Long id, Long espacoId) {
        if (id == null) {
            throw new LancamentoNaoEncontradoException();
        }
        return lancamentos.findByIdAndEspacoId(id, espacoId)
            .orElseThrow(LancamentoNaoEncontradoException::new);
    }

    private ContaFinanceira contaDoEspaco(Long espacoId, Long contaId) {
        if (contaId == null) {
            throw new ContaNaoEncontradaException();
        }
        return contas.findByIdAndEspacoId(contaId, espacoId).orElseThrow(ContaNaoEncontradaException::new);
    }

    private CategoriaFinanceira categoriaDoEspaco(Long espacoId, Long categoriaId) {
        if (categoriaId == null) {
            throw new CategoriaNaoEncontradaException();
        }
        return categorias.findByIdAndEspacoId(categoriaId, espacoId)
            .orElseThrow(CategoriaNaoEncontradaException::new);
    }

    private LancamentoFinanceiro gravar(LancamentoFinanceiro lancamento) {
        try {
            return lancamentos.saveAndFlush(lancamento);
        } catch (OptimisticLockingFailureException perdida) {
            throw new ConflitoConcorrenciaException(
                "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
        }
    }

    private void aplicar(LancamentoFinanceiro lancamento, LancamentoFinanceiroCriacaoRequest dados,
                         TipoLancamento tipo, ContaFinanceira conta) {
        lancamento.setTipo(tipo);
        lancamento.setDescricao(descricao(dados.descricao()));
        lancamento.setValorCentavos(centavos(dados.valorCentavos()));
        lancamento.setMoeda(conta.getMoeda());
        lancamento.setData(data(dados.data(), "data"));
        lancamento.setPagoEm(dataOpcional(dados.pagoEm(), "pagoEm"));
        lancamento.setContaId(conta.getId());
        lancamento.setCategoriaId(dados.categoriaId());
        lancamento.setObservacao(observacao(dados.observacao()));
    }

    private void aplicar(LancamentoFinanceiro lancamento, LancamentoFinanceiroAtualizacaoRequest dados,
                         TipoLancamento tipo, ContaFinanceira conta) {
        lancamento.setTipo(tipo);
        lancamento.setDescricao(descricao(dados.descricao()));
        lancamento.setValorCentavos(centavos(dados.valorCentavos()));
        lancamento.setMoeda(conta.getMoeda());
        lancamento.setData(data(dados.data(), "data"));
        lancamento.setPagoEm(dataOpcional(dados.pagoEm(), "pagoEm"));
        lancamento.setContaId(conta.getId());
        lancamento.setCategoriaId(dados.categoriaId());
        lancamento.setObservacao(observacao(dados.observacao()));
    }

    private static void validarMoeda(String moeda, String moedaConta) {
        if (moeda != null && !moeda.equals(moedaConta)) {
            throw new MoedaIncompativelException(
                "A moeda do lançamento precisa ser a da conta: " + moedaConta + ".");
        }
    }

    private static void validarNatureza(TipoLancamento tipo, CategoriaFinanceira categoria) {
        NaturezaCategoria esperada = tipo == TipoLancamento.RECEITA
            ? NaturezaCategoria.RECEITA : NaturezaCategoria.DESPESA;
        if (categoria.getNatureza() != esperada) {
            throw new NaturezaIncompativelException("categoriaId",
                tipo == TipoLancamento.RECEITA
                    ? "A categoria da receita precisa ser de receita."
                    : "A categoria da despesa precisa ser de despesa.");
        }
    }

    private static void exigirContaAtiva(ContaFinanceira conta) {
        if (conta.arquivada()) {
            throw new ContaArquivadaException("A conta está arquivada. Desarquive-a para usar.");
        }
    }

    private static void exigirCategoriaAtiva(CategoriaFinanceira categoria) {
        if (categoria.arquivada()) {
            throw new CategoriaArquivadaException("A categoria está arquivada. Desarquive-a para usar.");
        }
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }

    private static String descricao(String descricao) {
        String limpo = descricao == null ? ""
            : Normalizer.normalize(descricao, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty() || limpo.length() > DESCRICAO_MAXIMA) {
            throw valorInvalido("descricao", "Descrição obrigatória, até 200 caracteres.");
        }
        if (DESCRICAO_INVALIDA.matcher(limpo).find()) {
            throw valorInvalido("descricao",
                "Descrição não pode conter caracteres invisíveis, de controle, '<' ou '>'.");
        }
        if (!TEXTO_UTIL.matcher(limpo).find()) {
            throw valorInvalido("descricao", "Descrição deve ter ao menos uma letra ou número.");
        }
        return limpo;
    }

    private static String observacao(String observacao) {
        if (observacao == null) {
            return null;
        }
        String limpo = Normalizer.normalize(observacao, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty()) {
            return null;
        }
        if (limpo.length() > OBSERVACAO_MAXIMA) {
            throw valorInvalido("observacao", "Observação deve ter até 2000 caracteres.");
        }
        if (OBSERVACAO_INVALIDA.matcher(limpo).find()) {
            throw valorInvalido("observacao",
                "Observação não pode conter caracteres de controle, invisíveis, '<' ou '>'.");
        }
        return limpo;
    }

    /** Centavos estritamente inteiros, positivos e dentro do teto de negócio (ADR-0003, RN-012). */
    private static long centavos(JsonNode valor) {
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong()
            || valor.longValue() <= 0 || valor.longValue() > LimiteValorLancamento.TETO_CENTAVOS) {
            throw valorInvalido("valorCentavos", "Informe o valor em centavos inteiros, maior que zero e até"
                + " R$ 100.000.000.000,00.");
        }
        return valor.longValue();
    }

    private static LocalDate data(LocalDate data, String campo) {
        if (data == null) {
            throw valorInvalido(campo, "Data obrigatória.");
        }
        if (data.getYear() < 1 || data.getYear() > 9999) {
            throw valorInvalido(campo, "Data deve estar entre 0001-01-01 e 9999-12-31.");
        }
        return data;
    }

    private static LocalDate dataOpcional(LocalDate data, String campo) {
        return data == null ? null : data(data, campo);
    }

    private static TipoLancamento tipo(String tipo) {
        if (tipo == null) {
            throw valorInvalido("tipo", "Tipo obrigatório.");
        }
        TipoLancamento lancamento;
        try {
            lancamento = TipoLancamento.valueOf(tipo.strip());
        } catch (IllegalArgumentException invalido) {
            throw valorInvalido("tipo", "Tipo inválido. Use RECEITA ou DESPESA.");
        }
        // TRANSFERENCIA existe no domínio, mas nasce só pelo TransferenciaService (duas pernas): a rota
        // individual nunca a cria/edita.
        if (lancamento != TipoLancamento.RECEITA && lancamento != TipoLancamento.DESPESA) {
            throw valorInvalido("tipo", "Tipo inválido. Use RECEITA ou DESPESA.");
        }
        return lancamento;
    }

    /** A perna de transferência é uma unidade com a outra: a rota individual não a edita/exclui (D123). */
    private static void exigirNaoTransferencia(LancamentoFinanceiro lancamento) {
        if (lancamento.getTipo() == TipoLancamento.TRANSFERENCIA) {
            throw new TransferenciaEmParException();
        }
    }

    /** Erro de entrada com campo, para o serviço manter o mesmo {@code errors[]} da borda (ADR-0007). */
    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }

    /**
     * Retrato do registro para a trilha (ADR-0008): só campos simples e serializáveis. Datas viram texto ISO
     * para o snapshot não depender do módulo de data do Jackson. O formato é o mesmo das pernas de transferência
     * (D122).
     */
    private static Map<String, Object> retrato(LancamentoFinanceiro lancamento) {
        return RetratoLancamento.de(lancamento);
    }
}
