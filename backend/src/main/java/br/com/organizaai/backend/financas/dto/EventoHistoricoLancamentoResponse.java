package br.com.organizaai.backend.financas.dto;

import tools.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * Evento do histórico de um lançamento (F1-T06, RF-033/RN-112).
 *
 * <p>Lido da trilha append-only ({@code auditoria_financeira}) sem IP/UA: o usuário vê quem alterou, quando,
 * qual operação e os retratos antes/depois que a ADR-0008 já grava. {@code autorUsuarioId} é nulo quando a FK
 * {@code ON DELETE SET NULL} anulou o ator na exclusão de conta. {@code antes} é nulo na criação e {@code depois}
 * é nulo na exclusão.</p>
 */
public record EventoHistoricoLancamentoResponse(

    long id,
    Instant ocorridoEm,
    Long autorUsuarioId,
    String operacao,
    JsonNode antes,
    JsonNode depois
) {
}
