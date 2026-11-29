package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.Espaco;

/**
 * Espaço ativo na borda (ADR-0005). DTO na borda: a entidade nunca é serializada.
 *
 * <p>Contrato aditivo de {@code GET /api/financas/espaco}: novos campos (ex.: {@code papel}) entram sem quebrar
 * clientes. Não expõe {@code donoUsuarioId} — o dono é sempre o usuário autenticado.</p>
 */
public record EspacoResponse(Long id, String nome, String moedaPadrao, String fuso, int diaInicioMes) {

    public static EspacoResponse de(Espaco espaco) {
        int diaInicioMes = espaco.getDiaInicioMes() == null ? 1 : espaco.getDiaInicioMes().intValue();
        return new EspacoResponse(espaco.getId(), espaco.getNome(), espaco.getMoedaPadrao(),
            espaco.getFuso(), diaInicioMes);
    }
}
