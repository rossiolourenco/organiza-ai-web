package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.AjusteNaoEncontradoException;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.ContaArquivadaException;
import br.com.organizaai.backend.financas.dominio.ContaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.MoedaIncompativelException;
import br.com.organizaai.backend.financas.dto.AjusteSaldoAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.AjusteSaldoCriacaoRequest;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.DirecaoAjuste;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Casos de uso do ajuste de saldo (RF-014, RN-001/005/012/100/103/110/112; F1-T07).
 *
 * <p>Um ajuste é <b>uma</b> linha de {@link TipoLancamento#AJUSTE} com {@code direcao_ajuste}
 * {@code POSITIVO}/{@code NEGATIVO} (entrada/saída — RN-012) e magnitude sempre positiva em centavos (ADR-0003):
 * nunca um valor negativo gravado. Não tem categoria (é correção de saldo, fora dos relatórios por categoria) e a
 * moeda é a da conta. O saldo realizado/previsto (F1-T05) aplica o sinal via {@link SinalLancamento}.</p>
 *
 * <p>Todo método abre transação, define o contexto de RLS e só enxerga o espaço autenticado (ADR-0005/0006); ajuste
 * ou conta de outro espaço é indistinguível de inexistente (404). Criação com {@code Idempotency-Key} (do
 * controller), edição com {@code versao} (RN-103) e trilha append-only por operação (ADR-0008).</p>
 */
@Service
public class AjusteSaldoService {

    /**
     * Observação aceita texto livre, mas não caracteres de controle (exceto \n, \t e \r), invisíveis
     * (formato/bidi, par substituto solto, uso privado) nem `<`/`>`: é devolvida crua para web/app (mesma defesa
     * da descrição/observação do lançamento, D78).
     */
    private static final Pattern OBSERVACAO_INVALIDA =
        Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\p{Cf}\\p{Cs}\\p{Co}<>]");

    private final LancamentoFinanceiroRepository lancamentos;
    private final ContaFinanceiraRepository contas;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public AjusteSaldoService(LancamentoFinanceiroRepository lancamentos, ContaFinanceiraRepository contas,
                              ContextoEspacoRls contextoRls, AuditoriaFinanceiraService auditoria) {
        this.lancamentos = lancamentos;
        this.contas = contas;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /**
     * Cria o ajuste com a moeda da conta. Idempotência e replay são do controller (via
     * {@code IdempotenciaFinanceira}), que envolve este método na mesma transação do efeito + chave.
     */
    @Transactional
    public LancamentoFinanceiro criar(Long usuarioId, Long espacoId, AjusteSaldoCriacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        DirecaoAjuste direcao = direcao(dados.direcao());
        ContaFinanceira conta = contaDoEspaco(espacoId, dados.contaId());
        validarMoeda(dados.moeda(), conta.getMoeda());
        exigirContaAtiva(conta);

        LancamentoFinanceiro ajuste = new LancamentoFinanceiro();
        ajuste.setEspacoId(espacoId);
        ajuste.setCriadoPor(usuarioId);
        ajuste.setAtualizadoPor(usuarioId);
        aplicar(ajuste, dados, direcao, conta);
        ajuste = gravar(ajuste);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, ajuste.getId(),
            OperacaoAuditoria.CRIAR, null, RetratoLancamento.de(ajuste));
        return ajuste;
    }

    /**
     * Substituição completa (RC-06) com controle otimista pela {@code versao} enviada. Conta arquivada só é
     * recusada quando é uma troca; manter a já usada preserva o histórico editável (D77).
     */
    @Transactional
    public LancamentoFinanceiro atualizar(Long usuarioId, Long espacoId, Long id,
                                          AjusteSaldoAtualizacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        LancamentoFinanceiro ajuste = carregar(id, espacoId);
        DirecaoAjuste direcao = direcao(dados.direcao());
        ContaFinanceira conta = contaDoEspaco(espacoId, dados.contaId());
        validarMoeda(dados.moeda(), conta.getMoeda());
        if (conta.arquivada() && !Objects.equals(conta.getId(), ajuste.getContaId())) {
            throw new ContaArquivadaException("A conta está arquivada. Desarquive-a para usar.");
        }
        if (!Objects.equals(dados.versao(), ajuste.getVersao())) {
            throw new ConflitoConcorrenciaException(
                "O ajuste foi alterado por outra sessão. Recarregue e tente novamente.");
        }

        Map<String, Object> antes = RetratoLancamento.de(ajuste);
        aplicar(ajuste, dados, direcao, conta);
        ajuste.setAtualizadoPor(usuarioId);
        ajuste.setAtualizadoEm(Instant.now());
        ajuste = gravar(ajuste);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, ajuste.getId(),
            OperacaoAuditoria.ALTERAR, antes, RetratoLancamento.de(ajuste));
        return ajuste;
    }

    /** Exclui o ajuste (204). Editável/excluível por ser digitado pelo usuário (RN-110, ADR-0008). */
    @Transactional
    public void excluir(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        LancamentoFinanceiro ajuste = carregar(id, espacoId);
        Map<String, Object> antes = RetratoLancamento.de(ajuste);
        try {
            lancamentos.delete(ajuste);
            lancamentos.flush();
        } catch (OptimisticLockingFailureException perdida) {
            throw new ConflitoConcorrenciaException(
                "O ajuste foi alterado por outra sessão. Recarregue e tente novamente.");
        }
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, id,
            OperacaoAuditoria.EXCLUIR, antes, null);
    }

    private LancamentoFinanceiro carregar(Long id, Long espacoId) {
        if (id == null) {
            throw new AjusteNaoEncontradoException();
        }
        LancamentoFinanceiro ajuste = lancamentos.findByIdAndEspacoId(id, espacoId)
            .orElseThrow(AjusteNaoEncontradoException::new);
        if (ajuste.getTipo() != TipoLancamento.AJUSTE) {
            // Um id de lançamento/transferência enviado à rota de ajuste é indistinguível de "não é um ajuste".
            throw new AjusteNaoEncontradoException();
        }
        return ajuste;
    }

    private ContaFinanceira contaDoEspaco(Long espacoId, Long contaId) {
        if (contaId == null) {
            throw new ContaNaoEncontradaException();
        }
        return contas.findByIdAndEspacoId(contaId, espacoId).orElseThrow(ContaNaoEncontradaException::new);
    }

    private static void aplicar(LancamentoFinanceiro ajuste, AjusteSaldoCriacaoRequest dados,
                                DirecaoAjuste direcao, ContaFinanceira conta) {
        ajuste.setTipo(TipoLancamento.AJUSTE);
        ajuste.setDirecaoAjuste(direcao);
        ajuste.setDescricao(CamposLancamento.descricao(dados.descricao()));
        ajuste.setValorCentavos(CamposLancamento.centavos(dados.valorCentavos()));
        ajuste.setMoeda(conta.getMoeda());
        ajuste.setData(CamposLancamento.data(dados.data(), "data"));
        ajuste.setPagoEm(CamposLancamento.dataOpcional(dados.pagoEm(), "pagoEm"));
        ajuste.setContaId(conta.getId());
        ajuste.setCategoriaId(null);
        ajuste.setGrupoTransferenciaId(null);
        ajuste.setDirecaoTransferencia(null);
        ajuste.setObservacao(observacao(dados.observacao()));
    }

    private static void aplicar(LancamentoFinanceiro ajuste, AjusteSaldoAtualizacaoRequest dados,
                                DirecaoAjuste direcao, ContaFinanceira conta) {
        ajuste.setDirecaoAjuste(direcao);
        ajuste.setDescricao(CamposLancamento.descricao(dados.descricao()));
        ajuste.setValorCentavos(CamposLancamento.centavos(dados.valorCentavos()));
        ajuste.setMoeda(conta.getMoeda());
        ajuste.setData(CamposLancamento.data(dados.data(), "data"));
        ajuste.setPagoEm(CamposLancamento.dataOpcional(dados.pagoEm(), "pagoEm"));
        ajuste.setContaId(conta.getId());
        ajuste.setCategoriaId(null);
        ajuste.setObservacao(observacao(dados.observacao()));
    }

    private LancamentoFinanceiro gravar(LancamentoFinanceiro ajuste) {
        try {
            return lancamentos.saveAndFlush(ajuste);
        } catch (OptimisticLockingFailureException perdida) {
            throw new ConflitoConcorrenciaException(
                "O ajuste foi alterado por outra sessão. Recarregue e tente novamente.");
        }
    }

    private static DirecaoAjuste direcao(String direcao) {
        if (direcao == null) {
            throw CamposLancamento.valorInvalido("direcao", "Direção obrigatória.");
        }
        try {
            return DirecaoAjuste.valueOf(direcao.strip());
        } catch (IllegalArgumentException invalido) {
            throw CamposLancamento.valorInvalido("direcao", "Direção inválida. Use POSITIVO ou NEGATIVO.");
        }
    }

    private static void validarMoeda(String moeda, String moedaConta) {
        if (moeda != null && !moeda.equals(moedaConta)) {
            throw new MoedaIncompativelException(
                "A moeda do ajuste precisa ser a da conta: " + moedaConta + ".");
        }
    }

    private static void exigirContaAtiva(ContaFinanceira conta) {
        if (conta.arquivada()) {
            throw new ContaArquivadaException("A conta está arquivada. Desarquive-a para usar.");
        }
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }

    /** Observação com a mesma defesa do lançamento (opcional, até 2000, NFC, sem controle/invisíveis/`<`/`>`). */
    private static String observacao(String observacao) {
        if (observacao == null) {
            return null;
        }
        String limpo = Normalizer.normalize(observacao, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty()) {
            return null;
        }
        if (limpo.length() > 2000) {
            throw CamposLancamento.valorInvalido("observacao", "Observação deve ter até 2000 caracteres.");
        }
        if (OBSERVACAO_INVALIDA.matcher(limpo).find()) {
            throw CamposLancamento.valorInvalido("observacao",
                "Observação não pode conter caracteres de controle, invisíveis, '<' ou '>'.");
        }
        return limpo;
    }
}
