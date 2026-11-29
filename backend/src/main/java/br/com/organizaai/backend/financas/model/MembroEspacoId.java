package br.com.organizaai.backend.financas.model;

import java.io.Serializable;
import java.util.Objects;

/** Chave composta de {@link MembroEspaco}: PK {@code (espaco_id, usuario_id)} do MODELO-DE-DADOS. */
public class MembroEspacoId implements Serializable {

    private Long espacoId;
    private Long usuarioId;

    public MembroEspacoId() {
    }

    public MembroEspacoId(Long espacoId, Long usuarioId) {
        this.espacoId = espacoId;
        this.usuarioId = usuarioId;
    }

    public Long getEspacoId() { return espacoId; }
    public void setEspacoId(Long espacoId) { this.espacoId = espacoId; }
    public Long getUsuarioId() { return usuarioId; }
    public void setUsuarioId(Long usuarioId) { this.usuarioId = usuarioId; }

    @Override
    public boolean equals(Object outro) {
        if (this == outro) return true;
        if (!(outro instanceof MembroEspacoId outroId)) return false;
        return Objects.equals(espacoId, outroId.espacoId) && Objects.equals(usuarioId, outroId.usuarioId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(espacoId, usuarioId);
    }
}
