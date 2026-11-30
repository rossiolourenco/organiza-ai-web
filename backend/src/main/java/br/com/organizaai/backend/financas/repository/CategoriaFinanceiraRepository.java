package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Categorias financeiras do espaço (F1-T02). Toda consulta recebe o {@code espacoId} resolvido pelo servidor —
 * nunca há {@code findAll()} sem filtro (ADR-0005); a RLS da V010 é a segunda camada.
 */
public interface CategoriaFinanceiraRepository extends JpaRepository<CategoriaFinanceira, Long> {

    /** Todas as categorias do espaço (ativas e arquivadas); o serviço ordena por natureza/raiz/nome. */
    List<CategoriaFinanceira> findByEspacoId(Long espacoId);

    /** Categorias ativas do espaço (a lista padrão). */
    List<CategoriaFinanceira> findByEspacoIdAndArquivadoEmIsNull(Long espacoId);

    /** Busca por id **dentro** do espaço: categoria de outro espaço é indistinguível de inexistente (404). */
    Optional<CategoriaFinanceira> findByIdAndEspacoId(Long id, Long espacoId);

    /**
     * Ids das filhas diretas de uma raiz no espaço (máximo dois níveis, RN-070). O filtro de lançamentos por
     * categoria de raiz inclui as filhas; a consulta não filtra arquivadas (o histórico delas existe).
     */
    @Query("select c.id from CategoriaFinanceira c where c.espacoId = :espacoId and c.categoriaPaiId = :paiId")
    List<Long> idsFilhas(@Param("espacoId") Long espacoId, @Param("paiId") Long paiId);

    /**
     * Carrega a categoria com trava pessimista de escrita ({@code SELECT ... FOR UPDATE}) dentro do espaço.
     *
     * <p>Usada pelo arquivamento da raiz: a trava serializa com a criação de filha (que trava o pai com
     * {@link #findByIdAndEspacoIdComTravaDeLeitura}) e impede uma filha ativa nascer sob raiz arquivada.</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CategoriaFinanceira c where c.id = :id and c.espacoId = :espacoId")
    Optional<CategoriaFinanceira> findByIdAndEspacoIdComTravaDeEscrita(
        @Param("id") Long id, @Param("espacoId") Long espacoId);

    /**
     * Carrega a categoria com trava pessimista de leitura ({@code FOR SHARE} no PostgreSQL; no H2 o dialeto usa
     * {@code FOR UPDATE}). Usada antes de criar uma filha ou desarquivá-la: espera o arquivamento concorrente da
     * raiz e enxerga o estado já commitado.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from CategoriaFinanceira c where c.id = :id and c.espacoId = :espacoId")
    Optional<CategoriaFinanceira> findByIdAndEspacoIdComTravaDeLeitura(
        @Param("id") Long id, @Param("espacoId") Long espacoId);

    /** Unicidade de filha: mesmo nome, pai e natureza no espaço. */
    boolean existsByEspacoIdAndCategoriaPaiIdAndNomeAndNatureza(
        Long espacoId, Long categoriaPaiId, String nome, NaturezaCategoria natureza);

    /** Unicidade de raiz: mesmo nome e natureza no espaço (pai nulo). */
    boolean existsByEspacoIdAndCategoriaPaiIdIsNullAndNomeAndNatureza(
        Long espacoId, String nome, NaturezaCategoria natureza);

    /** Unicidade de filha no {@code PUT}, ignorando a própria linha. */
    boolean existsByEspacoIdAndCategoriaPaiIdAndNomeAndNaturezaAndIdNot(
        Long espacoId, Long categoriaPaiId, String nome, NaturezaCategoria natureza, Long id);

    /** Unicidade de raiz no {@code PUT}, ignorando a própria linha. */
    boolean existsByEspacoIdAndCategoriaPaiIdIsNullAndNomeAndNaturezaAndIdNot(
        Long espacoId, String nome, NaturezaCategoria natureza, Long id);

    /** Existe alguma filha (ativa ou arquivada)? Bloqueia a exclusão de uma raiz. */
    boolean existsByEspacoIdAndCategoriaPaiId(Long espacoId, Long categoriaPaiId);

    /** Existe filha ativa? Bloqueia o arquivamento de uma raiz (evita filha ativa órfã na lista). */
    boolean existsByEspacoIdAndCategoriaPaiIdAndArquivadoEmIsNull(Long espacoId, Long categoriaPaiId);

    /** Quantidade de categorias do espaço; a semeadura só roda num espaço vazio (idempotência). */
    long countByEspacoId(Long espacoId);

    /**
     * Remove as filhas do espaço antes das raízes (exclusão de conta, LGPD). A FK autorreferente é
     * {@code ON DELETE RESTRICT}: a ordem filhas → raízes é obrigatória.
     */
    @Modifying
    @Query("delete from CategoriaFinanceira c where c.espacoId = :espacoId and c.categoriaPaiId is not null")
    int removerFilhasDoEspaco(@Param("espacoId") Long espacoId);

    /** Remove as raízes restantes do espaço (chamada depois de {@link #removerFilhasDoEspaco(Long)}). */
    @Modifying
    @Query("delete from CategoriaFinanceira c where c.espacoId = :espacoId")
    int removerDoEspaco(@Param("espacoId") Long espacoId);

    /** Ordem completa da exclusão de conta para a FK autorreferente RESTRICT. */
    default void removerTodasDoEspaco(Long espacoId) {
        removerFilhasDoEspaco(espacoId);
        removerDoEspaco(espacoId);
    }
}
