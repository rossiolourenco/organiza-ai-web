package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroResponse;
import br.com.organizaai.backend.financas.dto.LancamentosConsultaResponse;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;

import java.util.List;

/**
 * Monta a página de lançamentos na borda (F1-T06).
 *
 * <p>Fica no pacote de serviço (como o {@code SaldosResponseMapper} da F1-T05): o pacote {@code dto} não depende
 * de serviço nem de entidade. O item é o mesmo DTO da F1-T03; a única decisão da página é o cursor opaco, que só
 * existe quando há mais uma linha.</p>
 */
public final class LancamentosConsultaMapper {

    private LancamentosConsultaMapper() {
    }

    /** Resultado interno da consulta: as linhas da página e o indicador de continuação. */
    public record Consulta(List<LancamentoFinanceiro> itens, String proximoCursor, boolean temMais) {
    }

    public static LancamentosConsultaResponse de(Consulta consulta) {
        return new LancamentosConsultaResponse(
            consulta.itens().stream().map(LancamentoFinanceiroResponse::de).toList(),
            consulta.proximoCursor(),
            consulta.temMais());
    }
}
