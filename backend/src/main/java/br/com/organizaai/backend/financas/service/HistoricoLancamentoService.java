package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LancamentoNaoEncontradoException;
import br.com.organizaai.backend.financas.dominio.LimitesConsulta;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.EventoHistoricoLancamentoResponse;
import br.com.organizaai.backend.financas.dto.HistoricoLancamentoResponse;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Histórico de alterações de um lançamento lido da trilha append-only (F1-T06, RF-033/RN-112).
 *
 * <p>A trilha ({@code auditoria_financeira}, ADR-0008) já guarda criação/edição/exclusão com autor, antes e
 * depois; esta leitura a expõe para o dono do espaço, em {@code id desc}, com limite/cursor. A consulta usa o
 * {@code JdbcTemplate} porque a tabela é append-only por privilégio (não é entidade JPA) e <b>não seleciona</b>
 * {@code ip}/{@code user_agent}: o histórico não amplia a PII (DD-03). O espaço vem do servidor e a RLS é a
 * segunda camada; lançamento de outro espaço/inexistente é 404.</p>
 *
 * <p>A leitura não grava trilha e só é possível enquanto o lançamento existe: depois da exclusão a rota responde
 * 404 (a linha da trilha continua no banco para retenção/auditoria).</p>
 */
@Service
public class HistoricoLancamentoService {

    private static final String SELECT = """
        select id, ocorrido_em, ator_usuario_id, operacao, antes, depois
          from auditoria_financeira
         where espaco_id = ? and entidade = ? and entidade_id = ? and id < ?
         order by id desc
         limit ?
        """;

    private final LancamentoFinanceiroRepository lancamentos;
    private final ContextoEspacoRls contextoRls;
    private final JdbcTemplate jdbc;

    public HistoricoLancamentoService(LancamentoFinanceiroRepository lancamentos,
                                      ContextoEspacoRls contextoRls, JdbcTemplate jdbc) {
        this.lancamentos = lancamentos;
        this.contextoRls = contextoRls;
        this.jdbc = jdbc;
    }

    /**
     * Página do histórico do lançamento.
     *
     * @param limite 1..100 (padrão 50)
     * @param cursor id do último evento da página anterior (nulo = primeira página)
     * @throws LancamentoNaoEncontradoException lançamento inexistente/outro espaço
     * @throws ValorInvalidoException           limite/cursor inválidos
     */
    @Transactional(readOnly = true)
    public HistoricoLancamentoResponse consultar(Long usuarioId, Long espacoId, Long lancamentoId,
                                                  int limite, String cursor) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
        // Entrada inválida é 400 antes de qualquer consulta: não revela se o lançamento existe (como /consulta).
        int tamanho = limiteValido(limite);
        long cursorId = cursorId(cursor);
        if (lancamentoId == null || lancamentos.findByIdAndEspacoId(lancamentoId, espacoId).isEmpty()) {
            throw new LancamentoNaoEncontradoException();
        }
        List<EventoHistoricoLancamentoResponse> eventos = jdbc.query(SELECT,
            (linhas, numero) -> new EventoHistoricoLancamentoResponse(
                linhas.getLong("id"),
                instante(linhas.getObject("ocorrido_em", OffsetDateTime.class)),
                linhas.getObject("ator_usuario_id", Long.class),
                linhas.getString("operacao"),
                json(linhas.getString("antes")),
                json(linhas.getString("depois"))),
            espacoId, EntidadeAuditada.LANCAMENTO_FINANCEIRO.name(), lancamentoId, cursorId, tamanho + 1);

        boolean temMais = eventos.size() > tamanho;
        List<EventoHistoricoLancamentoResponse> pagina = temMais
            ? new ArrayList<>(eventos.subList(0, tamanho)) : eventos;
        String proximoCursor = temMais && !pagina.isEmpty()
            ? Long.toString(pagina.getLast().id()) : null;
        return new HistoricoLancamentoResponse(pagina, proximoCursor, temMais);
    }

    private static int limiteValido(int limite) {
        if (limite < 1 || limite > LimitesConsulta.MAXIMO) {
            String mensagem = "Limite deve estar entre 1 e " + LimitesConsulta.MAXIMO + ".";
            throw new ValorInvalidoException(mensagem, List.of(new ErroCampo("limite", mensagem)));
        }
        return limite;
    }

    /** Cursor opaco do histórico: o id do último evento; nulo/vazio = primeira página. */
    private static long cursorId(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Long.MAX_VALUE;
        }
        try {
            long id = Long.parseLong(cursor.strip());
            if (id <= 0) {
                throw new NumberFormatException("id não positivo");
            }
            return id;
        } catch (NumberFormatException falha) {
            String mensagem = "Cursor inválido. Use o valor devolvido em proximoCursor.";
            throw new ValorInvalidoException(mensagem, List.of(new ErroCampo("cursor", mensagem)));
        }
    }

    private static Instant instante(OffsetDateTime ocorridoEm) {
        if (ocorridoEm == null) {
            throw new IllegalStateException("Evento da trilha sem ocorrido_em.");
        }
        return ocorridoEm.toInstant();
    }

    /** Retrato JSON da trilha; nulo na criação (antes) e na exclusão (depois). */
    private static tools.jackson.databind.JsonNode json(String texto) {
        return texto == null ? null : JsonFinanceiro.ler(texto);
    }
}
