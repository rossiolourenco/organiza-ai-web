package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.ContaFinanceira;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Contas financeiras do espaço (F1-T01). Toda consulta recebe o {@code espacoId} resolvido pelo servidor — nunca
 * há {@code findAll()} sem filtro (ADR-0005); a RLS da V009 é a segunda camada.
 */
public interface ContaFinanceiraRepository extends JpaRepository<ContaFinanceira, Long> {

    /** Contas ativas (não arquivadas) do espaço, ordenadas por nome — a lista padrão. */
    List<ContaFinanceira> findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(Long espacoId);

    /** Todas as contas do espaço (ativas e arquivadas), ordenadas por nome. */
    List<ContaFinanceira> findByEspacoIdOrderByNomeAsc(Long espacoId);

    /** Busca por id **dentro** do espaço: conta de outro espaço é indistinguível de inexistente (404). */
    Optional<ContaFinanceira> findByIdAndEspacoId(Long id, Long espacoId);
}
