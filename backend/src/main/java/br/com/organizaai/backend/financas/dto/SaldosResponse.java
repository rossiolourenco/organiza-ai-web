package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.service.SaldosDoEspaco;

import java.time.LocalDate;
import java.util.List;

/**
 * Saldos do espaço na borda ({@code GET /api/financas/saldos}, F1-T05).
 *
 * <p>{@code hoje} é o dia no fuso do espaço (RN-080) e {@code data} é a referência efetivamente usada (pedida ou
 * o próprio hoje): o cliente não recalcula fuso. {@code moeda} é a do espaço (RN-005) e vale para os totais;
 * cada conta repete a moeda junto dos valores (RN-001). Os totais somam <b>exatamente</b> as contas devolvidas:
 * por padrão as arquivadas ficam fora (RN-015) e com {@code incluirArquivadas=true} entram na lista e no total.</p>
 */
public record SaldosResponse(

    LocalDate hoje,
    LocalDate data,
    String moeda,
    List<ContaSaldoResponse> contas,
    long totalRealizadoCentavos,
    long totalPrevistoCentavos
) {

    public static SaldosResponse de(SaldosDoEspaco saldos) {
        return new SaldosResponse(
            saldos.hoje(),
            saldos.data(),
            saldos.moeda().codigo(),
            saldos.contas().stream().map(ContaSaldoResponse::de).toList(),
            saldos.totalRealizado().centavos(),
            saldos.totalPrevisto().centavos());
    }
}
