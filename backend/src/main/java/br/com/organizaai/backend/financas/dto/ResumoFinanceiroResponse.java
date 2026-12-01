package br.com.organizaai.backend.financas.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Resumo financeiro do dashboard ({@code GET /api/financas/resumo}, RF-060, F1-T08).
 *
 * <p>Somente leitura e sem parâmetros: {@code hoje} é o dia no fuso do espaço (RN-080), {@code mesInicio}
 * e {@code mesFim} delimitam o mês civil usado nos fluxos por competência, e {@code moeda} é a do espaço
 * (RN-005) — vale para todos os valores da resposta, que estão em centavos (RN-001).</p>
 *
 * <p>{@code saldoTotalCentavos} é o realizado de hoje das contas <b>ativas</b> (RN-010/RN-015);
 * {@code saldoArquivadasCentavos} é o realizado das <b>arquivadas</b>, em bloco separado e fora do total
 * (RN-015); {@code saldoPrevistoFimMesCentavos} é o previsto no fim do mês das ativas (RN-011).
 * {@code receitasMesCentavos}/{@code despesasMesCentavos} são a competência do mês, pagas e pendentes;
 * {@code resultadoMesCentavos} = receitas − despesas, calculado no backend (RN-001). As listas trazem as
 * despesas pela raiz (RN-060/RN-070) e até 10 próximas contas pendentes — nada é somado no cliente.</p>
 *
 * <p>O DTO não conhece o serviço: a montagem fica em {@code ResumoFinanceiroResponseMapper}, no pacote de
 * serviço, e aqui só entram primitivos e os DTOs da borda.</p>
 */
public record ResumoFinanceiroResponse(

    LocalDate hoje,
    LocalDate mesInicio,
    LocalDate mesFim,
    String moeda,
    long saldoTotalCentavos,
    long saldoArquivadasCentavos,
    long saldoPrevistoFimMesCentavos,
    long receitasMesCentavos,
    long despesasMesCentavos,
    long resultadoMesCentavos,
    List<DespesaCategoriaResponse> despesasPorCategoria,
    List<ProximaContaResponse> proximasContas
) {
}
