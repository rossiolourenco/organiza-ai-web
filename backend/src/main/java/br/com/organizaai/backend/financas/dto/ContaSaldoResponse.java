package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.service.SaldosDoEspaco;

import java.time.LocalDate;

/**
 * Saldo de uma conta na borda ({@code F1-T05}). DTO na borda: a entidade nunca é serializada.
 *
 * <p>Dinheiro no contrato do projeto: centavos (inteiro) + {@code moeda} em cada valor (ADR-0003, RN-001). Datas
 * de negócio em {@code AAAA-MM-DD} (DATE, sem fuso — RN-080). {@code saldoRealizadoCentavos} é o realizado na
 * data pedida (RN-010); {@code saldoPrevistoCentavos}, o previsto na mesma data, ancorado no realizado de hoje
 * (RN-011). {@code arquivada} permite ao cliente separar a conta quando pediu {@code incluirArquivadas=true}
 * (RN-015). O espaço/dono não é exposto: é sempre o do usuário autenticado.</p>
 */
public record ContaSaldoResponse(

    Long contaId,
    String nome,
    String tipo,
    String moeda,
    boolean arquivada,
    long saldoInicialCentavos,
    LocalDate dataSaldoInicial,
    long saldoRealizadoCentavos,
    long saldoPrevistoCentavos
) {

    public static ContaSaldoResponse de(SaldosDoEspaco.SaldoDeConta saldo) {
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
