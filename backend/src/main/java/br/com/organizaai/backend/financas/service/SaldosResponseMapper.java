package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dto.ContaSaldoResponse;
import br.com.organizaai.backend.financas.dto.SaldosResponse;
import br.com.organizaai.backend.financas.model.ContaFinanceira;

/**
 * Monta o DTO da borda a partir do resultado interno de saldos (F1-T05).
 *
 * <p>Fica no pacote de serviço de propósito: o {@code dto} só depende de primitivos e da entidade de leitura, e a
 * direção de dependência continua {@code controller → service → dto}. A entidade nunca é serializada; cada campo
 * do contrato (centavos + moeda, datas ISO) é copiado aqui.</p>
 */
public final class SaldosResponseMapper {

    private SaldosResponseMapper() {
    }

    /** Converte o resultado do cálculo para o record exposto por {@code GET /api/financas/saldos}. */
    public static SaldosResponse de(SaldosDoEspaco saldos) {
        if (saldos == null) {
            throw new IllegalStateException("Saldos obrigatórios para montar a resposta.");
        }
        return new SaldosResponse(
            saldos.hoje(),
            saldos.data(),
            saldos.moeda().codigo(),
            saldos.contas().stream().map(SaldosResponseMapper::conta).toList(),
            saldos.totalRealizado().centavos(),
            saldos.totalPrevisto().centavos());
    }

    private static ContaSaldoResponse conta(SaldosDoEspaco.SaldoDeConta saldo) {
        ContaFinanceira conta = saldo.conta();
        return new ContaSaldoResponse(
            conta.getId(),
            conta.getNome(),
            conta.getTipo().name(),
            conta.getMoeda(),
            conta.arquivada(),
            conta.getSaldoInicialCentavos(),
            conta.getDataSaldoInicial(),
            saldo.realizado().centavos(),
            saldo.previsto().centavos());
    }
}
