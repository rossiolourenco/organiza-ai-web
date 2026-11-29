package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.Espaco;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Repositório de espaços financeiros. Toda consulta é filtrada pelo dono; nunca há {@code findAll()} sem filtro. */
public interface EspacoRepository extends JpaRepository<Espaco, Long> {

    Optional<Espaco> findByDonoUsuarioId(Long donoUsuarioId);

    List<Espaco> findAllByDonoUsuarioId(Long donoUsuarioId);
}
