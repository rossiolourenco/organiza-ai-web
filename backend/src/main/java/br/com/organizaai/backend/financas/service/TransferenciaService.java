package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.ContaArquivadaException;
import br.com.organizaai.backend.financas.dominio.ContaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dominio.MoedaIncompativelException;
import br.com.organizaai.backend.financas.dominio.MoedasDiferentesException;
import br.com.organizaai.backend.financas.dominio.TransferenciaMesmaContaException;
import br.com.organizaai.backend.financas.dominio.TransferenciaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.TransferenciaAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.TransferenciaCriacaoRequest;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.model.TipoLancamento;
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
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Casos de uso das transferências entre contas financeiras (RN-020..022/100/103/110/112, F1-T04).
 *
 * <p>Uma transferência é <b>duas pernas</b> de {@link TipoLancamento#TRANSFERENCIA} na mesma transação: {@code SAIDA}
 * na conta de origem e {@code ENTRADA} na de destino, com o mesmo {@code grupo_transferencia_id} (gerado aqui, nunca
 * pelo cliente), valor, moeda, data, {@code pago_em} e descrição. Sem categoria: fora dos totais de receita/despesa
 * (RN-022). O saldo é a F1-T05.</p>
 *
 * <p>Todo método abre transação, define o contexto de RLS ({@code app.usuario_id}/{@code app.espaco_id}) e só
 * enxerga o espaço autenticado (ADR-0005/0006). Conta e transferência de outro espaço são indistinguíveis de
 * inexistente: 404 {@code NAO_ENCONTRADO}. O par é editado/excluído como unidade pelo {@code grupoId}, com
 * {@code @Version} nas duas pernas (RN-103) e trilha append-only por perna (ADR-0008/D122).</p>
 */
@Service
public class TransferenciaService {

    /** Mesmo limite do DTO/coluna: defesa em profundidade para chamadas internas. */
    private static final int DESCRICAO_MAXIMA = 200;

    /** Caracteres que a descrição não pode ter (mesma defesa das contas/categorias/lançamentos). */
    private static final Pattern DESCRICAO_INVALIDA =
        Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /** Descrição precisa ter conteúdo real: ao menos uma letra ou número. */
    private static final Pattern TEXTO_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    private final LancamentoFinanceiroRepository lancamentos;
    private final ContaFinanceiraRepository contas;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public TransferenciaService(LancamentoFinanceiroRepository lancamentos, ContaFinanceiraRepository contas,
                                ContextoEspacoRls contextoRls, AuditoriaFinanceiraService auditoria) {
        this.lancamentos = lancamentos;
        this.contas = contas;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /**
     * Cria as duas pernas na mesma transação. Idempotência e replay são do controller (via
     * {@code IdempotenciaFinanceira}), que envolve este método na mesma transação do efeito + chave.
     */
    @Transactional
    public List<LancamentoFinanceiro> criar(Long usuarioId, Long espacoId, TransferenciaCriacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        ContaFinanceira origem = contaDoEspaco(espacoId, dados.contaOrigemId());
        ContaFinanceira destino = contaDoEspaco(espacoId, dados.contaDestinoId());
        validarContas(origem, destino, dados.moeda());
        exigirContasAtivas(origem, destino);
        long valor = centavos(dados.valorCentavos());
        LocalDate data = data(dados.data(), "data");
        LocalDate pagoEm = dataOpcional(dados.pagoEm(), "pagoEm");
        String descricao = descricao(dados.descricao());

        UUID grupo = UUID.randomUUID();
        LancamentoFinanceiro saida = perna(espacoId, usuarioId, grupo, DirecaoTransferencia.SAIDA, origem,
            valor, data, pagoEm, descricao);
        LancamentoFinanceiro entrada = perna(espacoId, usuarioId, grupo, DirecaoTransferencia.ENTRADA, destino,
            valor, data, pagoEm, descricao);
        List<LancamentoFinanceiro> pernas = gravar(List.of(saida, entrada));
        for (LancamentoFinanceiro perna : pernas) {
            auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, perna.getId(),
                OperacaoAuditoria.CRIAR, null, RetratoLancamento.de(perna));
        }
        return pernas;
    }

    /**
     * Substituição completa das duas pernas (RC-06) com controle otimista pela {@code versao} enviada. Conta
     * arquivada só é recusada quando é uma troca; manter a já usada preserva o histórico editável (D77).
     */
    @Transactional
    public List<LancamentoFinanceiro> alterar(Long usuarioId, Long espacoId, String grupoId,
                                              TransferenciaAtualizacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        UUID grupo = grupo(grupoId);
        List<LancamentoFinanceiro> pernas = carregarPar(espacoId, grupo);
        LancamentoFinanceiro saida = perna(pernas, DirecaoTransferencia.SAIDA);
        LancamentoFinanceiro entrada = perna(pernas, DirecaoTransferencia.ENTRADA);

        ContaFinanceira origem = contaDoEspaco(espacoId, dados.contaOrigemId());
        ContaFinanceira destino = contaDoEspaco(espacoId, dados.contaDestinoId());
        validarContas(origem, destino, dados.moeda());
        if (origem.arquivada() && !Objects.equals(origem.getId(), saida.getContaId())) {
            throw new ContaArquivadaException("A conta de origem está arquivada. Desarquive-a para usar.");
        }
        if (destino.arquivada() && !Objects.equals(destino.getId(), entrada.getContaId())) {
            throw new ContaArquivadaException("A conta de destino está arquivada. Desarquive-a para usar.");
        }
        long valor = centavos(dados.valorCentavos());
        LocalDate data = data(dados.data(), "data");
        LocalDate pagoEm = dataOpcional(dados.pagoEm(), "pagoEm");
        String descricao = descricao(dados.descricao());
        if (!Objects.equals(dados.versao(), saida.getVersao())
            || !Objects.equals(dados.versao(), entrada.getVersao())) {
            throw conflito();
        }

        Map<String, Object> antesSaida = RetratoLancamento.de(saida);
        Map<String, Object> antesEntrada = RetratoLancamento.de(entrada);
        aplicar(saida, usuarioId, origem, valor, data, pagoEm, descricao);
        aplicar(entrada, usuarioId, destino, valor, data, pagoEm, descricao);
        pernas = gravar(List.of(saida, entrada));
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, saida.getId(),
            OperacaoAuditoria.ALTERAR, antesSaida, RetratoLancamento.de(saida));
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO, entrada.getId(),
            OperacaoAuditoria.ALTERAR, antesEntrada, RetratoLancamento.de(entrada));
        return pernas;
    }

    /** Exclui as duas pernas (204). Exclusão/editável conforme RN-110/ADR-0008; repetir → 404. */
    @Transactional
    public void excluir(Long usuarioId, Long espacoId, String grupoId) {
        definirContexto(usuarioId, espacoId);
        UUID grupo = grupo(grupoId);
        List<LancamentoFinanceiro> pernas = carregarPar(espacoId, grupo);
        List<Map<String, Object>> antes = pernas.stream().map(RetratoLancamento::de).toList();
        try {
            lancamentos.deleteAll(pernas);
            lancamentos.flush();
        } catch (OptimisticLockingFailureException perdida) {
            // Outra transação alterou/excluiu uma perna entre o carregamento e o flush: o @Version evita o
            // DELETE cego (0 linhas) e a resposta é 409, nunca 500.
            throw conflito();
        }
        for (int i = 0; i < pernas.size(); i++) {
            auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO,
                pernas.get(i).getId(), OperacaoAuditoria.EXCLUIR, antes.get(i), null);
        }
    }

    /**
     * Carrega as pernas do grupo no espaço. Grupo inexistente/de outro espaço/UUID malformado → 404. Um grupo com
     * menos de duas pernas ou sem as duas direções é estado impossível (falha alto, nunca edição parcial).
     */
    private List<LancamentoFinanceiro> carregarPar(Long espacoId, UUID grupo) {
        List<LancamentoFinanceiro> pernas =
            lancamentos.findByEspacoIdAndGrupoTransferenciaIdOrderByIdAsc(espacoId, grupo);
        if (pernas.isEmpty()) {
            throw new TransferenciaNaoEncontradaException();
        }
        if (pernas.size() != 2 || !temAsDuasDirecoes(pernas)) {
            throw new IllegalStateException(
                "Transferência " + grupo + " inconsistente: esperadas duas pernas SAIDA/ENTRADA.");
        }
        return pernas;
    }

    private static boolean temAsDuasDirecoes(List<LancamentoFinanceiro> pernas) {
        return pernas.stream().filter(p -> p.getDirecaoTransferencia() == DirecaoTransferencia.SAIDA)
                .count() == 1
            && pernas.stream().filter(p -> p.getDirecaoTransferencia() == DirecaoTransferencia.ENTRADA)
                .count() == 1;
    }

    private static LancamentoFinanceiro perna(List<LancamentoFinanceiro> pernas, DirecaoTransferencia direcao) {
        return pernas.stream()
            .filter(perna -> perna.getDirecaoTransferencia() == direcao)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException(
                "Transferência inconsistente: falta a perna " + direcao + "."));
    }

    private LancamentoFinanceiro perna(Long espacoId, Long usuarioId, UUID grupo, DirecaoTransferencia direcao,
                                       ContaFinanceira conta, long valor, LocalDate data, LocalDate pagoEm,
                                       String descricao) {
        LancamentoFinanceiro perna = new LancamentoFinanceiro();
        perna.setEspacoId(espacoId);
        perna.setCriadoPor(usuarioId);
        perna.setAtualizadoPor(usuarioId);
        perna.setTipo(TipoLancamento.TRANSFERENCIA);
        perna.setGrupoTransferenciaId(grupo);
        perna.setDirecaoTransferencia(direcao);
        perna.setContaId(conta.getId());
        perna.setCategoriaId(null);
        perna.setValorCentavos(valor);
        perna.setMoeda(conta.getMoeda());
        perna.setData(data);
        perna.setPagoEm(pagoEm);
        perna.setDescricao(descricao);
        perna.setObservacao(null);
        return perna;
    }

    private static void aplicar(LancamentoFinanceiro perna, Long usuarioId, ContaFinanceira conta, long valor,
                                LocalDate data, LocalDate pagoEm, String descricao) {
        perna.setContaId(conta.getId());
        perna.setCategoriaId(null);
        perna.setValorCentavos(valor);
        perna.setMoeda(conta.getMoeda());
        perna.setData(data);
        perna.setPagoEm(pagoEm);
        perna.setDescricao(descricao);
        perna.setAtualizadoPor(usuarioId);
        perna.setAtualizadoEm(Instant.now());
    }

    private List<LancamentoFinanceiro> gravar(List<LancamentoFinanceiro> pernas) {
        try {
            return lancamentos.saveAllAndFlush(pernas);
        } catch (OptimisticLockingFailureException perdida) {
            throw conflito();
        }
    }

    private ContaFinanceira contaDoEspaco(Long espacoId, Long contaId) {
        if (contaId == null) {
            throw new ContaNaoEncontradaException();
        }
        return contas.findByIdAndEspacoId(contaId, espacoId).orElseThrow(ContaNaoEncontradaException::new);
    }

    private static void validarContas(ContaFinanceira origem, ContaFinanceira destino, String moeda) {
        if (Objects.equals(origem.getId(), destino.getId())) {
            throw new TransferenciaMesmaContaException();
        }
        if (!origem.getMoeda().equals(destino.getMoeda())) {
            throw new MoedasDiferentesException("As contas da transferência precisam usar a mesma moeda: "
                + origem.getMoeda() + " e " + destino.getMoeda() + ".");
        }
        if (moeda != null && !moeda.equals(origem.getMoeda())) {
            throw new MoedaIncompativelException(
                "A moeda da transferência precisa ser a da conta: " + origem.getMoeda() + ".");
        }
    }

    private static void exigirContasAtivas(ContaFinanceira origem, ContaFinanceira destino) {
        if (origem.arquivada()) {
            throw new ContaArquivadaException("A conta de origem está arquivada. Desarquive-a para usar.");
        }
        if (destino.arquivada()) {
            throw new ContaArquivadaException("A conta de destino está arquivada. Desarquive-a para usar.");
        }
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }

    private static UUID grupo(String grupoId) {
        if (grupoId == null || grupoId.isBlank()) {
            throw new TransferenciaNaoEncontradaException();
        }
        try {
            return UUID.fromString(grupoId.strip());
        } catch (IllegalArgumentException invalido) {
            throw new TransferenciaNaoEncontradaException();
        }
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

    private static ConflitoConcorrenciaException conflito() {
        return new ConflitoConcorrenciaException(
            "A transferência foi alterada por outra sessão. Recarregue e tente novamente.");
    }

    /** Erro de entrada com campo, para o serviço manter o mesmo {@code errors[]} da borda (ADR-0007). */
    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }
}
