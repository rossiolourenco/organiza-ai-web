package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Expurgo da PII da trilha ({@code ip}/{@code user_agent}) após 6 meses — DD-03, ADR-0012, F1-T03.
 *
 * <p>A trilha {@code auditoria_financeira} é append-only por privilégio; a única exceção é anular IP e user-agent
 * antigos. O {@code UPDATE} toca <b>somente</b> essas duas colunas e linhas com {@code ocorrido_em} anterior ao
 * corte; no PostgreSQL a política {@code auditoria_financeira_expurgo_pii} (por {@code app.espaco_id}, idade e
 * {@code WITH CHECK} nulo) e o {@code GRANT UPDATE (ip, user_agent)} garantem o mesmo no banco (a aplicação não
 * consegue alterar outra coluna, linha recente ou de outro espaço).</p>
 *
 * <p><b>Escopo por espaço:</b> o job não tem um contexto global (a RLS não permite leitura ampla). Ele lista os
 * usuários (tabela do núcleo, sem RLS, e só o id), define {@code app.usuario_id}, lista os espaços do usuário
 * (política de {@code espacos}) e, para cada espaço, define {@code app.espaco_id} e executa o {@code UPDATE}
 * escopado. A operação é idempotente: a segunda execução não encontra mais linhas com PII antiga. Não grava
 * linha de trilha para o próprio expurgo (manutenção de sistema).</p>
 *
 * <p>O corte é calculado no relógio da aplicação (UTC) para funcionar igual no H2 e no PostgreSQL; a política do
 * banco usa {@code now() - interval '6 months'}. Um pequeno desvio de relógio só adia uma linha (o banco recusa
 * a atualização de linha que considera recente), nunca antecipa.</p>
 */
@Service
public class ExpurgoPiiAuditoriaService {

    /** Retenção da PII (DD-03). Mudar este valor exige atualizar a política da V011 e o teste. */
    public static final int RETENCAO_MESES = 6;

    private static final String USUARIOS = "select id from usuarios";

    /** Política de `espacos` é dona-only hoje; a Fase 4 amplia para o membro (mesma consulta). */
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

    public ExpurgoPiiAuditoriaService(JdbcTemplate jdbc, ContextoEspacoRls contextoRls) {
        this.jdbc = jdbc;
        this.contextoRls = contextoRls;
    }

    /** Executa o expurgo com o corte atual (agora − 6 meses) e devolve quantas linhas foram anonimizadas. */
    @Transactional
    public int expurgar() {
        return expurgar(OffsetDateTime.now(ZoneOffset.UTC).minusMonths(RETENCAO_MESES));
    }

    /**
     * Executa o expurgo com um corte explícito (teste/operator), percorrendo cada espaço no contexto de RLS. Um
     * corte nulo é erro de programação e falha fechado antes de qualquer UPDATE.
     */
    @Transactional
    public int expurgar(OffsetDateTime corte) {
        if (corte == null) {
            throw new IllegalArgumentException("Corte do expurgo de PII obrigatório.");
        }
        int anonimizadas = 0;
        List<Long> usuarios = jdbc.queryForList(USUARIOS, Long.class);
        for (Long usuarioId : usuarios) {
            contextoRls.definirUsuario(usuarioId);
            List<Long> espacos = jdbc.queryForList(ESPACOS_DO_USUARIO, Long.class, usuarioId);
            for (Long espacoId : espacos) {
                contextoRls.definirEspaco(espacoId);
                anonimizadas += jdbc.update(EXPURGAR_PII, espacoId, corte);
            }
        }
        return anonimizadas;
    }
}
