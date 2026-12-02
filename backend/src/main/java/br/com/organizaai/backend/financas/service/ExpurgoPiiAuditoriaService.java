package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Expurgo da PII da trilha ({@code ip}/{@code user_agent}) após 6 meses — DD-03, ADR-0012, F1-T03.
 *
 * <p>A trilha {@code auditoria_financeira} é append-only por privilégio; a única exceção é anular IP e user-agent
 * antigos. O {@code UPDATE} toca <b>somente</b> essas duas colunas e linhas com {@code ocorrido_em} anterior ao
 * corte; no PostgreSQL a política {@code auditoria_financeira_expurgo_pii} (por {@code app.espaco_id}, idade e
 * {@code WITH CHECK} nulo), o {@code GRANT UPDATE (ip, user_agent)} e o trigger
 * {@code trg_auditoria_financeira_somente_pii} garantem o mesmo no banco (a aplicação não consegue alterar outra
 * coluna, linha recente ou de outro espaço).</p>
 *
 * <p><b>Escopo por espaço, uma transação por espaço:</b> o job não tem um contexto global (a RLS não permite
 * leitura ampla). Ele lista os usuários (tabela do núcleo, sem RLS, e só o id), define {@code app.usuario_id},
 * lista os espaços do usuário (política de {@code espacos}) e, para cada espaço, abre uma transação própria
 * ({@code TransactionTemplate} com {@code REQUIRES_NEW}) com {@code app.espaco_id} e executa o {@code UPDATE}
 * escopado. Um espaço com problema (banco/lock/política) desfaz só a própria transação e o job continua nos
 * demais — a contagem devolvida é a soma das bem-sucedidas. A operação é idempotente: a segunda execução não
 * encontra mais linhas com PII antiga. Não grava linha de trilha para o próprio expurgo (manutenção de sistema).</p>
 *
 * <p><b>Transação:</b> a fronteira é o {@code TransactionTemplate} (não há {@code @Transactional} nos métodos
 * internos, que são autochamados e ignorariam a anotação); é isso que isola a falha por espaço e aplica o
 * {@code set_config} na conexão da transação corrente. Os métodos internos ({@code expurgarEspaco},
 * {@code espacosDoUsuario}) são <b>package-private</b>: não existe caminho transacional externo para eles — quem
 * está fora do pacote só alcança {@link #expurgar()} / {@link #expurgar(OffsetDateTime)}, que abrem o
 * {@code TransactionTemplate} e definem o contexto de RLS. Um chamador externo sem transação cairia no fail-closed
 * do {@code ContextoEspacoRls} (ADR-0012 §6).</p>
 *
 * <p>O corte é calculado no relógio da aplicação (UTC) para funcionar igual no H2 e no PostgreSQL; a política do
 * banco usa {@code now() - interval '6 months'}. Um pequeno desvio de relógio só adia uma linha (o banco recusa
 * a atualização de linha que considera recente), nunca antecipa — por isso o corte explícito recusa qualquer
 * valor acima de agora − 6 meses: a política continua sendo a autoridade em produção e o serviço não antecipa a
 * anonimização por engano de operação/teste.</p>
 */
@Service
public class ExpurgoPiiAuditoriaService {

    /** Retenção da PII (DD-03). Mudar este valor exige atualizar a política da V011 e o teste. */
    public static final int RETENCAO_MESES = 6;

    private static final Logger log = LoggerFactory.getLogger(ExpurgoPiiAuditoriaService.class);

    private static final String USUARIOS = "select id from usuarios";

    /** Política de `espacos` é dono-only hoje; a Fase 4 amplia para o membro (mesma consulta). */
    private static final String ESPACOS_DO_USUARIO = "select id from espacos where dono_usuario_id = ?";

    private static final String EXPURGAR_PII = """
        update auditoria_financeira
           set ip = null, user_agent = null
         where espaco_id = ?
           and ocorrido_em < ?
           and (ip is not null or user_agent is not null)
        """;

    private final JdbcTemplate jdbc;
    private final ContextoEspacoRls contextoRls;
    private final TransactionTemplate porEspaco;
    private final TransactionTemplate leitura;

    public ExpurgoPiiAuditoriaService(JdbcTemplate jdbc, ContextoEspacoRls contextoRls,
                                      PlatformTransactionManager transacoes) {
        this.jdbc = jdbc;
        this.contextoRls = contextoRls;
        // Cada espaço tem a própria transação: uma falha não aborta o run inteiro.
        this.porEspaco = new TransactionTemplate(transacoes);
        this.porEspaco.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Listar os espaços exige `set_config(..., true)` (transação), sem herdar o contexto de outro espaço.
        this.leitura = new TransactionTemplate(transacoes);
        this.leitura.setReadOnly(true);
    }

    /** Executa o expurgo com o corte atual (agora − 6 meses) e devolve quantas linhas foram anonimizadas. */
    public int expurgar() {
        return expurgar(OffsetDateTime.now(ZoneOffset.UTC).minusMonths(RETENCAO_MESES));
    }

    /**
     * Executa o expurgo com um corte explícito (teste/operator), percorrendo cada espaço no contexto de RLS e em
     * transação própria. Um corte nulo ou posterior a agora − 6 meses é erro de programação e falha fechado antes
     * de qualquer UPDATE.
     */
    public int expurgar(OffsetDateTime corte) {
        validarCorte(corte);
        int anonimizadas = 0;
        List<Long> usuarios = jdbc.queryForList(USUARIOS, Long.class);
        for (Long usuarioId : usuarios) {
            List<Long> espacos = leitura.execute(statuso -> espacosDoUsuario(usuarioId));
            if (espacos == null) {
                continue;
            }
            for (Long espacoId : espacos) {
                try {
                    Integer linhas = porEspaco.execute(statuso -> expurgarEspaco(usuarioId, espacoId, corte));
                    anonimizadas += linhas == null ? 0 : linhas;
                } catch (RuntimeException falha) {
                    // Um espaço com problema não aborta o run: a transação dele é desfeita e o job segue.
                    log.warn("Expurgo de PII não concluiu em um espaço; seguindo para o próximo.", falha);
                }
            }
        }
        return anonimizadas;
    }

    /**
     * Anonimiza a PII de <b>um</b> espaço. Roda dentro do {@code TransactionTemplate} de {@link #expurgar()}
     * (chamada interna: uma anotação {@code @Transactional} aqui seria inerte).
     *
     * <p><b>Package-private de propósito:</b> a fronteira transacional é o {@link TransactionTemplate}; não existe
     * caminho para chamar este método de fora do pacote (e portanto sem transação/contexto de RLS). Um chamador
     * externo cairia no fail-closed do {@code ContextoEspacoRls} ou aplicaria o {@code set_config} fora da conexão
     * da transação — o único caminho público é {@link #expurgar()} / {@link #expurgar(OffsetDateTime)}.</p>
     *
     * @return linhas anonimizadas ({@code 0} quando não havia PII antiga)
     * @throws IllegalArgumentException corte nulo ou posterior a agora − 6 meses
     */
    int expurgarEspaco(long usuarioId, long espacoId, OffsetDateTime corte) {
        validarCorte(corte);
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
        return jdbc.update(EXPURGAR_PII, espacoId, corte);
    }

    /**
     * Espaços do usuário no contexto de RLS (somente leitura). Isolado para o job poder listar antes de abrir a
     * transação de escrita de cada espaço; roda no {@code TransactionTemplate} de leitura (sem anotação, que
     * seria inerte na chamada interna).
     *
     * <p><b>Package-private de propósito:</b> depende de {@code app.usuario_id} definido na transação corrente;
     * só o job (mesmo pacote) pode chamá-lo, sempre dentro do {@link #leitura}.</p>
     */
    List<Long> espacosDoUsuario(long usuarioId) {
        contextoRls.definirUsuario(usuarioId);
        return jdbc.queryForList(ESPACOS_DO_USUARIO, Long.class, usuarioId);
    }

    /** O corte nunca pode ser futuro: a política do banco manda na retenção de 6 meses (ADR-0012). */
    static void validarCorte(OffsetDateTime corte) {
        if (corte == null) {
            throw new IllegalArgumentException("Corte do expurgo de PII obrigatório.");
        }
        OffsetDateTime limite = OffsetDateTime.now(ZoneOffset.UTC).minusMonths(RETENCAO_MESES);
        if (corte.isAfter(limite)) {
            throw new IllegalArgumentException("O corte do expurgo de PII não pode ser posterior a agora - "
                + RETENCAO_MESES + " meses; a retenção só pode ser ampliada por migration/ADR-0012.");
        }
    }
}
