package br.com.organizaai.backend.financas.dto;

import java.util.List;

/**
 * Página do histórico de alterações de um lançamento (F1-T06, RF-033/RN-112).
 *
 * <p>Os eventos vêm em {@code id desc} (mais recente primeiro). {@code proximoCursor} é o id do último evento
 * devolvido e só existe com {@code temMais=true}; o cliente o devolve como veio. A leitura não expõe
 * {@code ip}/{@code user_agent}/{@code espacoId}.</p>
 */
public record HistoricoLancamentoResponse(

    List<EventoHistoricoLancamentoResponse> itens,
    String proximoCursor,
    boolean temMais
) {
}
