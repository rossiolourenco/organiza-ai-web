package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Lançamento na borda ({@code F1-T03}; grupo/direção de transferência na F1-T04). DTO na borda: a entidade nunca é
 * serializada.
 *
 * <p>{@code pagoEm} nulo = pendente; preenchido = pago. {@code moeda} acompanha o valor (ADR-0003) e é a da
 * conta. {@code versao} é a que o cliente deve devolver no {@code PUT}. O espaço/dono não é exposto: é sempre o
 * do usuário autenticado. {@code grupoTransferenciaId}/{@code direcaoTransferencia} são nulos em receita/despesa e
 * permitem ao cliente agrupar as duas pernas como uma linha (RF-03/D124).</p>
 */
public record LancamentoFinanceiroResponse(

    Long id,
    String tipo,
    String descricao,
    long valorCentavos,
    String moeda,
    LocalDate data,
    LocalDate pagoEm,
    Long contaId,
    Long categoriaId,
    String grupoTransferenciaId,
    String direcaoTransferencia,
    String observacao,
    int versao,
    Instant criadoEm,
    Instant atualizadoEm
) {

    public static LancamentoFinanceiroResponse de(LancamentoFinanceiro lancamento) {
        return new LancamentoFinanceiroResponse(
            lancamento.getId(),
            lancamento.getTipo().name(),
            lancamento.getDescricao(),
            lancamento.getValorCentavos(),
            lancamento.getMoeda(),
            lancamento.getData(),
            lancamento.getPagoEm(),
            lancamento.getContaId(),
            lancamento.getCategoriaId(),
            lancamento.getGrupoTransferenciaId() == null ? null
                : lancamento.getGrupoTransferenciaId().toString(),
            lancamento.getDirecaoTransferencia() == null ? null
                : lancamento.getDirecaoTransferencia().name(),
            lancamento.getObservacao(),
            lancamento.getVersao() == null ? 0 : lancamento.getVersao(),
            lancamento.getCriadoEm(),
            lancamento.getAtualizadoEm());
    }
}
