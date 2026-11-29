package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.MembroEspaco;
import br.com.organizaai.backend.financas.model.MembroEspacoId;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Vínculos usuário×espaço. Os métodos de exclusão em massa são usados no fluxo de exclusão de conta. */
public interface MembroEspacoRepository extends JpaRepository<MembroEspaco, MembroEspacoId> {

    /** Outros membros com o papel informado, do mais antigo para o mais novo (desempate pelo id). */
    @Query("select m.usuarioId from MembroEspaco m where m.espacoId = :espacoId "
        + "and m.papel = :papel and m.usuarioId <> :usuarioId order by m.criadoEm, m.usuarioId")
    List<Long> buscarOutrosComPapel(@Param("espacoId") Long espacoId,
                                    @Param("papel") PapelEspaco papel,
                                    @Param("usuarioId") Long usuarioId);

    @Modifying
    @Query("delete from MembroEspaco m where m.usuarioId = :usuarioId")
    int removerVinculosDoUsuario(@Param("usuarioId") Long usuarioId);

    @Modifying
    @Query("delete from MembroEspaco m where m.espacoId = :espacoId")
    int removerVinculosDoEspaco(@Param("espacoId") Long espacoId);
}
