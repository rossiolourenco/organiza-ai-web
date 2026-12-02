package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.dominio.LimitesConsulta;
import br.com.organizaai.backend.financas.dominio.StatusLancamento;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Consulta filtrada e paginada dos lançamentos (F1-T06, RF-032).
 *
 * <p>JPQL montado por <b>fragmentos fixos</b> — nenhum valor de entrada é concatenado; todos os filtros são
 * parâmetros vinculados. O espaço é sempre obrigatório (ADR-0005) e a RLS é a segunda camada. A ordenação é
 * {@code data desc, id desc} (o índice da V011) e o limite é {@code limite + 1} para o serviço saber se há mais
 * uma página sem {@code COUNT}.</p>
 *
 * <p>O cursor é a chave keyset {@code (data, id)}: a próxima página pede estritamente o que vem depois da última
 * linha devolvida. Sem cursor, o chamador passa o teto do calendário ({@code 9999-12-31}) e {@code Long.MAX_VALUE},
 * que incluem todas as linhas sem precisar de parâmetro nulo.</p>
 */
@Repository
public class LancamentoFinanceiroConsultaRepository {

    @PersistenceContext
    private EntityManager em;

    /**
     * Linhas da página (no máximo {@code limite + 1}).
     *
     * @param filtro espaço obrigatório, filtros já validados e cursor (ou o sentinela do calendário)
     */
    public List<LancamentoFinanceiro> buscar(Filtro filtro) {
        if (filtro == null || filtro.espacoId() == null) {
            throw new IllegalStateException("A consulta de lançamentos exige o espaço resolvido no servidor.");
        }
        if (filtro.limite() < 1 || filtro.limite() > LimitesConsulta.MAXIMO) {
            throw new IllegalStateException("Limite da consulta fora de 1.." + LimitesConsulta.MAXIMO + ": "
                + filtro.limite());
        }
        if (filtro.cursorData() == null || filtro.cursorId() == null || filtro.cursorId() <= 0) {
            throw new IllegalStateException("Cursor da consulta ausente; use o sentinela do calendário.");
        }

        StringBuilder jpql = new StringBuilder("select l from LancamentoFinanceiro l where l.espacoId = :espacoId");
        if (filtro.de() != null) {
            jpql.append(" and l.data >= :de");
        }
        if (filtro.ate() != null) {
            jpql.append(" and l.data <= :ate");
        }
        if (filtro.contaId() != null) {
            jpql.append(" and l.contaId = :contaId");
        }
        if (filtro.categoriaIds() != null && !filtro.categoriaIds().isEmpty()) {
            jpql.append(" and l.categoriaId in :categoriaIds");
        }
        if (filtro.status() == StatusLancamento.PAGO) {
            jpql.append(" and l.pagoEm is not null");
        } else if (filtro.status() == StatusLancamento.PENDENTE) {
            jpql.append(" and l.pagoEm is null");
        }
        if (filtro.tipo() != null) {
            jpql.append(" and l.tipo = :tipo");
        }
        if (filtro.texto() != null && !filtro.texto().isBlank()) {
            // locate em minúsculas: curingas de LIKE (% e _) são literais e não há concatenação de SQL.
            jpql.append(" and (locate(:texto, lower(l.descricao)) > 0"
                + " or locate(:texto, lower(l.observacao)) > 0)");
        }
        // Keyset: estritamente depois da última linha da página anterior (data, id).
        jpql.append(" and (l.data < :cursorData or (l.data = :cursorData and l.id < :cursorId))");
        jpql.append(" order by l.data desc, l.id desc");

        var query = em.createQuery(jpql.toString(), LancamentoFinanceiro.class)
            .setParameter("espacoId", filtro.espacoId())
            .setParameter("cursorData", filtro.cursorData())
            .setParameter("cursorId", filtro.cursorId());
        if (filtro.de() != null) {
            query.setParameter("de", filtro.de());
        }
        if (filtro.ate() != null) {
            query.setParameter("ate", filtro.ate());
        }
        if (filtro.contaId() != null) {
            query.setParameter("contaId", filtro.contaId());
        }
        if (filtro.categoriaIds() != null && !filtro.categoriaIds().isEmpty()) {
            query.setParameter("categoriaIds", filtro.categoriaIds());
        }
        if (filtro.tipo() != null) {
            query.setParameter("tipo", filtro.tipo());
        }
        if (filtro.texto() != null && !filtro.texto().isBlank()) {
            query.setParameter("texto", filtro.texto().toLowerCase(Locale.ROOT));
        }
        query.setMaxResults(filtro.limite() + 1);
        return query.getResultList();
    }

    /**
     * Filtros da consulta, já resolvidos no espaço. {@code categoriaIds} inclui a categoria escolhida e, quando
     * ela é raiz, as filhas diretas. {@code texto} é NFC/trim; o repositório faz o {@code lower}.
     */
    public record Filtro(
        Long espacoId,
        LocalDate de,
        LocalDate ate,
        Long contaId,
        List<Long> categoriaIds,
        StatusLancamento status,
        TipoLancamento tipo,
        String texto,
        LocalDate cursorData,
        Long cursorId,
        int limite
    ) {
    }
}
