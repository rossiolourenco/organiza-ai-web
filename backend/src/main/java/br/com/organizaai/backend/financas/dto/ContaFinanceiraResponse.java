package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.ContaFinanceira;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Conta financeira na borda ({@code F1-T01}). DTO na borda: a entidade nunca é serializada.
 *
 * <p>Dinheiro no contrato do projeto: {@code saldoInicialCentavos} (inteiro) + {@code moeda} (ADR-0003, F0-T08).
 * {@code dataSaldoInicial} é {@code AAAA-MM-DD} (DATE, sem fuso) e os instantes são ISO-8601. {@code versao} é a
 * que o cliente deve devolver no {@code PUT}. O espaço/dono não é exposto: é sempre o do usuário autenticado.</p>
 */
public record ContaFinanceiraResponse(

    Long id,
    String nome,
    String tipo,
    long saldoInicialCentavos,
    LocalDate dataSaldoInicial,
    String moeda,
    String cor,
    String icone,
    boolean arquivada,
    Instant arquivadoEm,
    int versao,
    Instant criadoEm,
    Instant atualizadoEm
) {

    public static ContaFinanceiraResponse de(ContaFinanceira conta) {
        return new ContaFinanceiraResponse(
            conta.getId(),
            conta.getNome(),
            conta.getTipo().name(),
            conta.getSaldoInicialCentavos(),
            conta.getDataSaldoInicial(),
            conta.getMoeda(),
            conta.getCor(),
            conta.getIcone(),
            conta.arquivada(),
            conta.getArquivadoEm(),
            conta.getVersao() == null ? 0 : conta.getVersao(),
            conta.getCriadoEm(),
            conta.getAtualizadoEm());
    }
}
