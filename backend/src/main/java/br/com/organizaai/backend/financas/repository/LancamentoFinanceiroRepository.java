package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lançamentos do espaço (F1-T03). Toda consulta recebe o {@code espacoId} resolvido pelo servidor — nunca há
 * {@code findAll()} sem filtro (ADR-0005); a RLS da V011 é a segunda camada.
 */
public interface LancamentoFinanceiroRepository extends JpaRepository<LancamentoFinanceiro, Long> {

    /** Lançamentos do espaço, mais recentes primeiro (data desc; empate pelo id desc). */
    List<LancamentoFinanceiro> findByEspacoIdOrderByDataDescIdDesc(Long espacoId);

    /** Busca por id **dentro** do espaço: lançamento de outro espaço é indistinguível de inexistente (404). */
    Optional<LancamentoFinanceiro> findByIdAndEspacoId(Long id, Long espacoId);

    /**
     * Pernas de uma transferência do espaço, em ordem de id (determinística para editar/excluir em par). O grupo de
     * outro espaço não retorna linha: a consulta filtra o espaço e a RLS é a segunda camada (F1-T04).
     */
    List<LancamentoFinanceiro> findByEspacoIdAndGrupoTransferenciaIdOrderByIdAsc(
        Long espacoId, UUID grupoTransferenciaId);

    /** Existe lançamento nesta conta? Bloqueia a exclusão da conta com histórico (RC-07). */
    boolean existsByEspacoIdAndContaId(Long espacoId, Long contaId);

    /** Existe lançamento nesta categoria? Bloqueia a exclusão da categoria com histórico (RC-07). */
    boolean existsByEspacoIdAndCategoriaId(Long espacoId, Long categoriaId);

    /**
     * Remove os lançamentos do espaço antes de categorias/contas (exclusão de conta, LGPD). As FKs compostas da
     * V011 são {@code ON DELETE RESTRICT}: a ordem lançamentos → categorias → contas é obrigatória.
     */
    @Modifying
    @Query("delete from LancamentoFinanceiro l where l.espacoId = :espacoId")
    int removerDoEspaco(@Param("espacoId") Long espacoId);
}
