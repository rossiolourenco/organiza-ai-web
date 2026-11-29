package br.com.organizaai.backend.financas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Vínculo entre usuário e espaço financeiro (ADR-0005). PK composta {@code (espaco_id, usuario_id)}.
 *
 * <p>Nesta fase só nascem vínculos {@code DONO} (o do espaço pessoal); {@code EDITOR} e {@code LEITOR} são
 * da Fase 4. A remoção em massa é feita pelo fluxo de exclusão de conta.</p>
 */
@Entity
@Table(name = "espaco_membros")
@IdClass(MembroEspacoId.class)
public class MembroEspaco {

    @Id
    @Column(name = "espaco_id", nullable = false)
    private Long espacoId;

    @Id
    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PapelEspaco papel;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm = Instant.now();

    public MembroEspaco() {
    }

    public MembroEspaco(Long espacoId, Long usuarioId, PapelEspaco papel) {
        this.espacoId = espacoId;
        this.usuarioId = usuarioId;
        this.papel = papel;
    }

    public Long getEspacoId() { return espacoId; }
    public void setEspacoId(Long espacoId) { this.espacoId = espacoId; }
    public Long getUsuarioId() { return usuarioId; }
    public void setUsuarioId(Long usuarioId) { this.usuarioId = usuarioId; }
    public PapelEspaco getPapel() { return papel; }
    public void setPapel(PapelEspaco papel) { this.papel = papel; }
    public Instant getCriadoEm() { return criadoEm; }
    public void setCriadoEm(Instant criadoEm) { this.criadoEm = criadoEm; }
}
