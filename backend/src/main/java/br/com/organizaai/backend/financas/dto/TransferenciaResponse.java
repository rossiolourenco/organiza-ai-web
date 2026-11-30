package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Transferência na borda ({@code F1-T04}): a visão da <b>unidade</b> de duas pernas, não de uma linha.
 *
 * <p>{@code grupoId} é a chave pública usada no {@code PUT}/{@code DELETE}; as contas vêm das pernas
 * ({@code SAIDA} = origem, {@code ENTRADA} = destino), o valor/moeda/data/descrição são comuns às duas e
 * {@code versao} é a das pernas (atualizadas juntas). {@code pagoEm} nulo = pendente (D75). O espaço e o dono não
 * são expostos: são sempre os da sessão.</p>
 */
public record TransferenciaResponse(

    UUID grupoId,
    Long contaOrigemId,
    Long contaDestinoId,
    long valorCentavos,
    String moeda,
    LocalDate data,
    LocalDate pagoEm,
    String descricao,
    int versao
) {

    /**
     * Monta a visão da unidade a partir das duas pernas.
     *
     * @throws IllegalStateException o par não tem exatamente uma perna de cada direção ou as duas pernas não têm a
     *                               mesma {@code versao} (estado impossível pelo serviço/banco; falha alto em vez
     *                               de devolver dado ambíguo ou esconder um par divergente)
     */
    public static TransferenciaResponse de(List<LancamentoFinanceiro> pernas) {
        if (pernas == null || pernas.size() != 2) {
            throw new IllegalStateException("Transferência exige exatamente duas pernas.");
        }
        LancamentoFinanceiro saida = null;
        LancamentoFinanceiro entrada = null;
        for (LancamentoFinanceiro perna : pernas) {
            if (perna.getDirecaoTransferencia() == DirecaoTransferencia.SAIDA && saida == null) {
                saida = perna;
            } else if (perna.getDirecaoTransferencia() == DirecaoTransferencia.ENTRADA && entrada == null) {
                entrada = perna;
            }
        }
        if (saida == null || entrada == null) {
            throw new IllegalStateException("Transferência exige uma perna SAIDA e uma ENTRADA.");
        }
        // As pernas são atualizadas juntas; versões divergentes são estado impossível. Um Math.max aqui esconderia
        // o par inconsistente e o PUT seguinte ficaria em 409 eterno (fail closed).
        if (saida.getVersao() == null || !Objects.equals(saida.getVersao(), entrada.getVersao())) {
            throw new IllegalStateException(
                "Transferência inconsistente: as duas pernas precisam ter a mesma versão.");
        }
        return new TransferenciaResponse(
            saida.getGrupoTransferenciaId(),
            saida.getContaId(),
            entrada.getContaId(),
            saida.getValorCentavos(),
            saida.getMoeda(),
            saida.getData(),
            saida.getPagoEm(),
            saida.getDescricao(),
            saida.getVersao());
    }
}
