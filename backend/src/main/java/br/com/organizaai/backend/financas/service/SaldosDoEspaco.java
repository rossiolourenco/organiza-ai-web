package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.model.ContaFinanceira;

import java.time.LocalDate;
import java.util.List;

/**
 * Resultado do cálculo de saldos de um espaço (F1-T05): o dia corrente no fuso do espaço, a data usada, a moeda,
 * o saldo de cada conta e os totais.
 *
 * <p>Interno do backend (service → controller): carrega {@link Dinheiro} e a entidade da conta; o DTO da borda
 * ({@code SaldosResponse}) é quem vira JSON. A ordem das contas é a da consulta (nome), estável para o cliente.</p>
 */
public record SaldosDoEspaco(LocalDate hoje, LocalDate data, Moeda moeda,
                             List<SaldoDeConta> contas, Dinheiro totalRealizado, Dinheiro totalPrevisto) {

    public SaldosDoEspaco {
        if (hoje == null || data == null || moeda == null || contas == null
            || totalRealizado == null || totalPrevisto == null) {
            throw new IllegalStateException("Resultado de saldos incompleto.");
        }
        contas = List.copyOf(contas);
    }

    /** Saldo de uma conta na data pedida (realizado) e a projeção para a mesma data (previsto). */
    public record SaldoDeConta(ContaFinanceira conta, Dinheiro realizado, Dinheiro previsto) {

        public SaldoDeConta {
            if (conta == null || realizado == null || previsto == null) {
                throw new IllegalStateException("Saldo de conta incompleto.");
            }
        }
    }
}
