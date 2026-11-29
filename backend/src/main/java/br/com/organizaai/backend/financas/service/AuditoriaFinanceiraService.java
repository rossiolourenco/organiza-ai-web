package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.DialetoBanco;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.security.RequisicaoInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Escritor da trilha {@code auditoria_financeira} (ADR-0008, V008), primeiro usado pela F1-T01.
 *
 * <p>A tabela é <b>append-only por privilégio</b>: a aplicação só tem {@code SELECT}/{@code INSERT}
 * ({@code REVOKE UPDATE, DELETE, TRUNCATE} na V008). Por isso não há entidade JPA nem {@code save}/{@code delete}:
 * um único {@code INSERT} por operação, com {@code espaco_id} e {@code ator_usuario_id} iguais ao contexto de RLS
 * da transação (a política da V008 recusa ator diferente do usuário do contexto).</p>
 *
 * <p>{@code antes}/{@code depois} são retratos JSON do registro (mapa de campos simples, nunca a entidade inteira)
 * e {@code NULL} quando não existe (criação não tem "antes"; exclusão não tem "depois"). O cast é
 * {@code jsonb} no PostgreSQL e texto no espelho H2 (`DialetoBanco`), como o envelope da idempotência.</p>
 *
 * <p>IP e user-agent vêm do {@link RequisicaoInfo} (já limitados a 45/255, iguais às colunas); fora de uma
 * requisição HTTP (teste de serviço) ficam nulos. A linha é gravada na mesma transação da operação: falha na
 * trilha desfaz a operação (fail closed).</p>
 */
@Service
public class AuditoriaFinanceiraService {

    private static final String INSERIR_POSTGRES = """
        insert into auditoria_financeira
            (espaco_id, ator_usuario_id, ocorrido_em, ip, user_agent, entidade, entidade_id, operacao, antes, depois)
        values (?, ?, now(), ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb))
        """;

    /** No H2 o espelho da V008 guarda JSON como texto: o cast para JSON trataria como string. */
    private static final String INSERIR_H2 = """
        insert into auditoria_financeira
            (espaco_id, ator_usuario_id, ocorrido_em, ip, user_agent, entidade, entidade_id, operacao, antes, depois)
        values (?, ?, now(), ?, ?, ?, ?, ?, ?, ?)
        """;

    private final JdbcTemplate jdbc;
    private final DialetoBanco dialeto;
    private final RequisicaoInfo requisicao;

    public AuditoriaFinanceiraService(JdbcTemplate jdbc, DialetoBanco dialeto, RequisicaoInfo requisicao) {
        this.jdbc = jdbc;
        this.dialeto = dialeto;
        this.requisicao = requisicao;
    }

    /**
     * Grava uma linha da trilha na transação corrente.
     *
     * @param usuarioId  usuário autenticado (ator); obrigatório
     * @param espacoId   espaço ativo; obrigatório
     * @param entidade   entidade auditada ({@code CONTA_FINANCEIRA}, ...)
     * @param entidadeId id do registro afetado
     * @param operacao   operação de negócio ({@code CRIAR}/{@code ALTERAR}/{@code EXCLUIR}/{@code ESTORNAR})
     * @param antes      retrato anterior (nulo na criação)
     * @param depois     retrato posterior (nulo na exclusão)
     * @throws IllegalStateException id nulo/ausente (erro de programação que não pode virar linha anônima)
     */
    public void registrar(Long usuarioId, Long espacoId, EntidadeAuditada entidade, long entidadeId,
                          OperacaoAuditoria operacao, Object antes, Object depois) {
        if (usuarioId == null || espacoId == null) {
            throw new IllegalStateException("A trilha financeira exige usuário e espaço resolvidos no servidor.");
        }
        if (entidade == null || operacao == null) {
            throw new IllegalStateException("A trilha financeira exige entidade e operação.");
        }
        String antesJson = antes == null ? null : JsonFinanceiro.paraJson(antes);
        String depoisJson = depois == null ? null : JsonFinanceiro.paraJson(depois);
        jdbc.update(dialeto.ehPostgres() ? INSERIR_POSTGRES : INSERIR_H2,
            espacoId, usuarioId, requisicao.ip(), requisicao.userAgent(),
            entidade.name(), entidadeId, operacao.name(), antesJson, depoisJson);
    }
}
