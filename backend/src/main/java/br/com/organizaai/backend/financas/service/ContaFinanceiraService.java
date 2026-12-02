package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.ContaArquivadaException;
import br.com.organizaai.backend.financas.dominio.ContaComLancamentosException;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.ContaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import br.com.organizaai.backend.financas.dominio.MoedaIncompativelException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.ContaFinanceiraAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.ContaFinanceiraCriacaoRequest;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.model.TipoConta;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Casos de uso das contas financeiras (RF-010/011/013, F1-T01).
 *
 * <p>Todo método abre transação, define o contexto de RLS (<code>app.usuario_id</code>/<code>app.espaco_id</code>)
 * e só enxerga o espaço do usuário autenticado — o {@code espacoId} vem do servidor, nunca do cliente (ADR-0005,
 * ADR-0006). Conta de outro espaço é indistinguível de inexistente: 404 {@code NAO_ENCONTRADO}.</p>
 *
 * <p><b>Dinheiro:</b> o saldo inicial é {@code long} de centavos (ADR-0003) e não é calculado aqui; a moeda da
 * conta é a do espaço (RN-005) e moeda diferente no request é 422 {@code MOEDA_INCOMPATIVEL}. O saldo inicial
 * aceita negativo (RN-010) mas fica no teto seguro dos clientes {@code [-(2^53 - 1), 2^53 - 1]}
 * ({@link LimiteCentavos#TETO_SEGURO}, DD-05) — acima disso o JavaScript leria outro número. Saldo
 * realizado/previsto é a F1-T05.</p>
 *
 * <p><b>Concorrência:</b> o {@code PUT} exige a {@code versao} lida pelo cliente (RN-103) e a gravação usa
 * {@code @Version}; duas transações com a mesma versão fazem uma receber 409 {@code CONFLITO_CONCORRENCIA} em vez
 * de sobrescrever. Arquivar/desarquivar também usam {@code saveAndFlush} para a edição concorrente virar 409.</p>
 *
 * <p><b>Auditoria:</b> criação, edição, arquivamento e exclusão gravam na trilha append-only (ADR-0008) na mesma
 * transação; arquivar é {@code ALTERAR}. Nenhuma linha é apagada ou alterada na trilha por este serviço.</p>
 */
@Service
public class ContaFinanceiraService {

    /** Mesmo limite do DTO/coluna: defesa em profundidade para chamadas internas. */
    private static final int NOME_MAXIMO = 80;

    /** Caracteres que um nome de conta não pode ter: controle (C0/C1), invisíveis (formato/bidi, par substituto
     * solto, uso privado) e os delimitadores de HTML. O NBSP puro cai na regra de "ao menos uma letra ou número". */
    private static final Pattern NOME_INVALIDO =
        Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /** Nome precisa ter conteúdo real: ao menos uma letra ou número (não basta espaço/NBSP/pontuação). */
    private static final Pattern NOME_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    /** Ícone é um slug: minúsculas, números e hífen, 1–40; vazio/nulo vira nulo em {@link #textoOpcional}. */
    private static final Pattern ICONE_VALIDO = Pattern.compile("[a-z0-9][a-z0-9-]{0,39}");

    private final ContaFinanceiraRepository contas;
    private final EspacoRepository espacos;
    private final LancamentoFinanceiroRepository lancamentos;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public ContaFinanceiraService(ContaFinanceiraRepository contas, EspacoRepository espacos,
                                  LancamentoFinanceiroRepository lancamentos,
                                  ContextoEspacoRls contextoRls, AuditoriaFinanceiraService auditoria) {
        this.contas = contas;
        this.espacos = espacos;
        this.lancamentos = lancamentos;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /** Lista as contas do espaço; por padrão só as ativas (a arquivada "some das listas", RF-013). */
    @Transactional(readOnly = true)
    public List<ContaFinanceira> listar(Long usuarioId, Long espacoId, boolean incluirArquivadas) {
        definirContexto(usuarioId, espacoId);
        return incluirArquivadas
            ? contas.findByEspacoIdOrderByNomeAsc(espacoId)
            : contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(espacoId);
    }

    /** Conta do espaço ou 404 (inclusive para id de outro espaço). */
    @Transactional(readOnly = true)
    public ContaFinanceira buscar(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        return carregar(id, espacoId);
    }

    /**
     * Cria a conta com a moeda do espaço. Idempotência e resposta de replay são responsabilidade do controller
     * (via {@code IdempotenciaFinanceira}), que envolve este método na mesma transação do efeito + chave.
     */
    @Transactional
    public ContaFinanceira criar(Long usuarioId, Long espacoId, ContaFinanceiraCriacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        String moedaEspaco = moedaDoEspaco(espacoId);
        if (dados.moeda() != null && !dados.moeda().equals(moedaEspaco)) {
            throw new MoedaIncompativelException(
                "A conta precisa usar a moeda do espaço: " + moedaEspaco + ".");
        }
        ContaFinanceira conta = new ContaFinanceira();
        conta.setEspacoId(espacoId);
        conta.setMoeda(moedaEspaco);
        aplicar(conta, dados.nome(), dados.tipo(), centavos(dados.saldoInicialCentavos()),
            dados.dataSaldoInicial(), dados.cor(), dados.icone());
        conta = contas.saveAndFlush(conta);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CONTA_FINANCEIRA, conta.getId(),
            OperacaoAuditoria.CRIAR, null, retrato(conta));
        return conta;
    }

    /** Substituição completa (RC-04) com controle otimista pela {@code versao} enviada. */
    @Transactional
    public ContaFinanceira atualizar(Long usuarioId, Long espacoId, Long id,
                                     ContaFinanceiraAtualizacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        ContaFinanceira conta = carregar(id, espacoId);
        if (conta.arquivada()) {
            throw new ContaArquivadaException();
        }
        if (dados.moeda() != null && !dados.moeda().equals(conta.getMoeda())) {
            throw new MoedaIncompativelException(
                "A moeda da conta não pode ser alterada; use " + conta.getMoeda() + ".");
        }
        if (!Objects.equals(dados.versao(), conta.getVersao())) {
            throw new ConflitoConcorrenciaException();
        }
        Map<String, Object> antes = retrato(conta);
        aplicar(conta, dados.nome(), dados.tipo(), centavos(dados.saldoInicialCentavos()),
            dados.dataSaldoInicial(), dados.cor(), dados.icone());
        conta.setAtualizadoEm(Instant.now());
        conta = gravar(conta);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CONTA_FINANCEIRA, conta.getId(),
            OperacaoAuditoria.ALTERAR, antes, retrato(conta));
        return conta;
    }

    /**
     * Arquiva (RF-013) ou desarquiva. Idempotente: repetir o estado atual devolve a conta sem nova linha de
     * trilha. Conta arquivada continua legível e pode ser excluída; só a edição é bloqueada (D7).
     */
    @Transactional
    public ContaFinanceira definirArquivamento(Long usuarioId, Long espacoId, Long id, boolean arquivada) {
        definirContexto(usuarioId, espacoId);
        ContaFinanceira conta = carregar(id, espacoId);
        if (conta.arquivada() == arquivada) {
            return conta;
        }
        Map<String, Object> antes = retrato(conta);
        conta.setArquivadoEm(arquivada ? Instant.now() : null);
        conta.setAtualizadoEm(Instant.now());
        conta = gravar(conta);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CONTA_FINANCEIRA, conta.getId(),
            OperacaoAuditoria.ALTERAR, antes, retrato(conta));
        return conta;
    }

    /**
     * Exclui a conta (204). Com lançamentos, responde 409 {@code CONTA_COM_LANCAMENTOS} (RC-07/D15): o histórico
     * financeiro não é apagado e o caminho é arquivar (RF-013) ou excluir/reclassificar os lançamentos. A FK
     * composta da V011 é {@code ON DELETE RESTRICT}; a pré-checagem cobre o caminho comum (e o H2 sem FK) e a
     * violação nomeada cobre a corrida.
     */
    @Transactional
    public void excluir(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        ContaFinanceira conta = carregar(id, espacoId);
        if (lancamentos.existsByEspacoIdAndContaId(espacoId, id)) {
            throw new ContaComLancamentosException();
        }
        Map<String, Object> antes = retrato(conta);
        try {
            contas.delete(conta);
            contas.flush();
        } catch (OptimisticLockingFailureException perdida) {
            // Outra transação excluiu/alterou a conta entre o carregamento e o flush: o @Version evita o
            // DELETE cego (0 linhas) e a resposta é 409, nunca 500.
            throw new ConflitoConcorrenciaException();
        } catch (DataIntegrityViolationException integridade) {
            if (RestricoesBanco.chaveEstrangeira(integridade, "fk_lancamentos_conta_espaco_fkey")) {
                // Um lançamento foi criado entre a pré-checagem e o DELETE (FK composta RESTRICT da V011).
                throw new ContaComLancamentosException();
            }
            throw integridade;
        }
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CONTA_FINANCEIRA, id,
            OperacaoAuditoria.EXCLUIR, antes, null);
    }

    private ContaFinanceira carregar(Long id, Long espacoId) {
        if (id == null) {
            throw new ContaNaoEncontradaException();
        }
        return contas.findByIdAndEspacoId(id, espacoId).orElseThrow(ContaNaoEncontradaException::new);
    }

    private ContaFinanceira gravar(ContaFinanceira conta) {
        try {
            return contas.saveAndFlush(conta);
        } catch (OptimisticLockingFailureException perdida) {
            throw new ConflitoConcorrenciaException();
        }
    }

    private String moedaDoEspaco(Long espacoId) {
        return espacos.findById(espacoId)
            .map(espaco -> espaco.getMoedaPadrao())
            .orElseThrow(() -> new IllegalStateException(
                "Espaço " + espacoId + " não encontrado no contexto da conta financeira."));
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }

    private static void aplicar(ContaFinanceira conta, String nome, String tipo, long saldoInicialCentavos,
                                LocalDate dataSaldoInicial, String cor, String icone) {
        String nomeLimpo = nome == null ? ""
            : Normalizer.normalize(nome, Normalizer.Form.NFC).strip();
        if (nomeLimpo.isEmpty() || nomeLimpo.length() > NOME_MAXIMO) {
            throw valorInvalido("nome", "Nome obrigatório, até 80 caracteres.");
        }
        if (NOME_INVALIDO.matcher(nomeLimpo).find()) {
            throw valorInvalido("nome",
                "Nome não pode conter caracteres invisíveis, de controle, '<' ou '>'.");
        }
        if (!NOME_UTIL.matcher(nomeLimpo).find()) {
            throw valorInvalido("nome", "Nome deve ter ao menos uma letra ou número.");
        }
        conta.setNome(nomeLimpo);
        conta.setTipo(tipo(tipo));
        conta.setSaldoInicialCentavos(saldoInicialCentavos);
        if (dataSaldoInicial == null) {
            throw valorInvalido("dataSaldoInicial", "Data do saldo inicial obrigatória.");
        }
        if (dataSaldoInicial.getYear() < 1 || dataSaldoInicial.getYear() > 9999) {
            throw valorInvalido("dataSaldoInicial", "Data deve estar entre 0001-01-01 e 9999-12-31.");
        }
        conta.setDataSaldoInicial(dataSaldoInicial);
        conta.setCor(textoOpcional(cor));
        String iconeLimpo = textoOpcional(icone);
        if (iconeLimpo != null && !ICONE_VALIDO.matcher(iconeLimpo).matches()) {
            throw valorInvalido("icone",
                "Ícone deve usar apenas minúsculas, números e hífen, até 40 caracteres.");
        }
        conta.setIcone(iconeLimpo);
    }

    /** Erro de entrada com campo, para o serviço manter o mesmo {@code errors[]} da borda (ADR-0007). */
    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }

    /**
     * Centavos estritamente inteiros e no teto seguro dos clientes (ADR-0003, DD-05): o DTO já valida na borda,
     * mas chamadas internas não podem depender de coerção do Jackson. Decimal, string, valor fora do {@code long}
     * ou fora de {@code [-(2^53 - 1), 2^53 - 1]} é 400.
     */
    private static long centavos(JsonNode valor) {
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong()) {
            throw valorInvalido("saldoInicialCentavos",
                "Informe o valor em centavos inteiros (sem casas decimais).");
        }
        long centavos = valor.longValue();
        if (centavos < -LimiteCentavos.TETO_SEGURO || centavos > LimiteCentavos.TETO_SEGURO) {
            throw valorInvalido("saldoInicialCentavos", LimiteCentavos.MENSAGEM_SALDO_INICIAL);
        }
        return centavos;
    }

    private static TipoConta tipo(String tipo) {
        if (tipo == null) {
            throw valorInvalido("tipo", "Tipo obrigatório.");
        }
        try {
            return TipoConta.valueOf(tipo.strip());
        } catch (IllegalArgumentException invalido) {
            throw valorInvalido("tipo", "Tipo de conta inválido.");
        }
    }

    private static String textoOpcional(String valor) {
        if (valor == null) {
            return null;
        }
        String limpo = valor.strip();
        return limpo.isEmpty() ? null : limpo;
    }

    /**
     * Retrato do registro para a trilha: só campos simples e serializáveis (sem entidade, sem associação). Datas
     * e instantes viram texto ISO para o snapshot não depender do módulo de data do Jackson.
     */
    private static Map<String, Object> retrato(ContaFinanceira conta) {
        Map<String, Object> retrato = new LinkedHashMap<>();
        retrato.put("id", conta.getId());
        retrato.put("nome", conta.getNome());
        retrato.put("tipo", conta.getTipo() == null ? null : conta.getTipo().name());
        retrato.put("saldoInicialCentavos", conta.getSaldoInicialCentavos());
        retrato.put("dataSaldoInicial", conta.getDataSaldoInicial() == null
            ? null : conta.getDataSaldoInicial().toString());
        retrato.put("moeda", conta.getMoeda());
        retrato.put("cor", conta.getCor());
        retrato.put("icone", conta.getIcone());
        retrato.put("arquivada", conta.arquivada());
        retrato.put("arquivadoEm", conta.getArquivadoEm() == null ? null : conta.getArquivadoEm().toString());
        retrato.put("versao", conta.getVersao());
        return retrato;
    }
}
