package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.CalculadoraSaldo;
import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.dominio.MovimentoSaldo;
import br.com.organizaai.backend.financas.model.DirecaoAjuste;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * F1-T07 — propriedades do sinal do ajuste de saldo (RN-012/RN-010): 200 magnitudes/direções aleatórias.
 *
 * <p>O "cálculo" novo desta tarefa é o mapa de sinal do ajuste ({@link SinalLancamento}, RN-012): direção
 * {@code POSITIVO} soma e {@code NEGATIVO} subtrai, com a magnitude sempre positiva no banco (ADR-0003). A
 * propriedade prova, para magnitudes aleatórias, que o valor assinado produzido pelo mapa é exatamente
 * {@code +magnitude}/{@code -magnitude} e que esse valor assinado flui para o saldo realizado sem erro de sinal
 * nem de magnitude (round-trip com a {@link CalculadoraSaldo}).</p>
 */
class AjusteSaldoPropriedadesTests {

    private static final Moeda BRL = Moeda.BRL;
    private static final LocalDate BASE = LocalDate.of(2026, 1, 1);
    private static final LocalDate HOJE = LocalDate.of(2026, 11, 29);
    private static final int CASOS = 200;

    @Test
    @DisplayName("RN-012/RN-010 — em 200 magnitudes aleatórias, o sinal do ajuste é exato e flui para o saldo")
    void sinalDoAjusteFluiParaOSaldo() {
        Random sorteio = new Random(20261130L);
        for (int caso = 0; caso < CASOS; caso++) {
            long magnitude = sorteio.nextLong(1L, 1_000_000_000L);
            DirecaoAjuste direcao = sorteio.nextBoolean() ? DirecaoAjuste.POSITIVO : DirecaoAjuste.NEGATIVO;

            long sinal = SinalLancamento.sinal(TipoLancamento.AJUSTE, null, direcao);
            long esperado = direcao == DirecaoAjuste.POSITIVO ? 1L : -1L;
            assertEquals(esperado, sinal, "caso " + caso + ": sinal de " + direcao);

            long assinado = Math.multiplyExact(magnitude, sinal);
            MovimentoSaldo ajuste = new MovimentoSaldo(assinado, BASE.plusDays(sorteio.nextInt(1, 300)), HOJE);
            CalculadoraSaldo.Saldo saldo = CalculadoraSaldo.calcular(Dinheiro.zero(BRL), BASE,
                List.of(ajuste), HOJE, HOJE.plusDays(sorteio.nextInt(1, 30)));

            assertEquals(Dinheiro.de(assinado, BRL), saldo.realizado(),
                "caso " + caso + ": ajuste " + direcao + " de " + magnitude + " no realizado");
            assertEquals(Dinheiro.de(assinado, BRL), saldo.previsto(),
                "caso " + caso + ": sem pendentes, o previsto acompanha o realizado");
        }
    }

    @Test
    @DisplayName("RN-012 — em 200 magnitudes aleatórias, positivo soma e negativo subtrai a magnitude exata")
    void positivoSomaENegativoSubtrai() {
        Random sorteio = new Random(987654321L);
        for (int caso = 0; caso < CASOS; caso++) {
            long magnitude = sorteio.nextLong(1L, 100_000_000L);
            LocalDate data = BASE.plusDays(sorteio.nextInt(1, 300));

            CalculadoraSaldo.Saldo positivo = CalculadoraSaldo.calcular(Dinheiro.zero(BRL), BASE,
                List.of(new MovimentoSaldo(magnitude, data, data)), HOJE, HOJE.plusDays(1));
            assertEquals(Dinheiro.de(magnitude, BRL), positivo.realizado(), "caso " + caso);

            CalculadoraSaldo.Saldo negativo = CalculadoraSaldo.calcular(Dinheiro.zero(BRL), BASE,
                List.of(new MovimentoSaldo(-magnitude, data, data)), HOJE, HOJE.plusDays(1));
            assertEquals(Dinheiro.de(-magnitude, BRL), negativo.realizado(), "caso " + caso);

            assertEquals(Dinheiro.zero(BRL), positivo.realizado().somar(negativo.realizado()),
                "caso " + caso + ": a soma do par +/− é zero");
        }
    }
}
