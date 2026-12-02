package br.com.organizaai.backend.financas.dto;

import java.time.LocalDate;

/**
 * Próxima conta pendente do resumo ({@code proximasContas[]}, RF-060, F1-T08).
 *
 * <p>É um <b>lançamento pendente futuro</b> de receita/despesa ({@code pagoEm} nulo, {@code data >= hoje}),
 * não a entidade de contas a pagar/lembretes da F2-T09. {@code moeda} acompanha o valor (ADR-0003, RN-001) e
 * é a da conta; {@code contaNome}/{@code categoriaNome} poupam uma segunda chamada no dashboard. Datas de
 * negócio em {@code AAAA-MM-DD}, sem fuso (RN-080). Transferência e ajuste não aparecem aqui.</p>
 */
public record ProximaContaResponse(

    Long id,
    String tipo,
    String descricao,
    long valorCentavos,
    String moeda,
    LocalDate data,
    Long contaId,
    String contaNome,
    Long categoriaId,
    String categoriaNome
) {
}
