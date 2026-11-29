package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T07 — contrato do {@link Dinheiro} (ADR-0003, ADR-0009; RN-003/RN-004).
 *
 * <p>Além dos exemplos do ADR, roda os <b>testes baseados em propriedades</b> exigidos pelo ADR-0009 como laço
 * com valores aleatórios (seed fixa): a soma das parcelas e das partes do rateio é sempre igual ao total, para
 * milhares de casos. Em caso de falha, a mensagem mostra o caso que quebrou.</p>
 */
class DinheiroTests {

    private static final Moeda BRL = Moeda.BRL;
    private static final Moeda USD = Moeda.USD;

    private static long total(List<Dinheiro> valores) {
        long soma = 0L;
        for (Dinheiro valor : valores) {
            // addExact: estouro reprova o teste em vez de mascarar a soma.
            soma = Math.addExact(soma, valor.centavos());
        }
        return soma;
    }

    @Test
    @DisplayName("ADR-0009 — R$ 100,00 em 3x = 33,34 + 33,33 + 33,33 (sobra na 1ª parcela)")
    void parcelamentoDoExemploDoAdr() {
        List<Dinheiro> parcelas = Dinheiro.de(10_000L, BRL).dividirEmParcelas(3);

        assertEquals(List.of(3_334L, 3_333L, 3_333L),
            parcelas.stream().map(Dinheiro::centavos).toList());
        assertEquals(10_000L, total(parcelas), "a soma das parcelas é o total");
        assertEquals(Dinheiro.de(10_000L, BRL), parcelas.get(0).somar(parcelas.get(1)).somar(parcelas.get(2)));
    }

    @Test
    @DisplayName("RN-003 — zero e 1 centavo: limites do parcelamento")
    void parcelamentoNosLimites() {
        assertEquals(List.of(0L, 0L, 0L),
            Dinheiro.de(0L, BRL).dividirEmParcelas(3).stream().map(Dinheiro::centavos).toList());
        assertEquals(List.of(1L, 0L, 0L),
            Dinheiro.de(1L, BRL).dividirEmParcelas(3).stream().map(Dinheiro::centavos).toList());
        assertEquals(List.of(7L),
            Dinheiro.de(7L, BRL).dividirEmParcelas(1).stream().map(Dinheiro::centavos).toList());
    }

    @Test
    @DisplayName("RN-003 — parcelamento inválido falha com erro de domínio, nunca com valor errado")
    void parcelamentoInvalido() {
        assertThrows(DivisaoPorZeroException.class,
            () -> Dinheiro.de(100L, BRL).dividirEmParcelas(0));
        assertThrows(ValorInvalidoException.class,
            () -> Dinheiro.de(100L, BRL).dividirEmParcelas(-2));
        assertThrows(ValorInvalidoException.class,
            () -> Dinheiro.de(-100L, BRL).dividirEmParcelas(2));
    }

    @Test
    @DisplayName("ADR-0003 — soma, subtração e multiplicação exatas, inclusive resultado negativo")
    void somaSubtracaoEMultiplicacao() {
        Dinheiro a = Dinheiro.de(10_000L, BRL);
        Dinheiro b = Dinheiro.de(2_500L, BRL);

        assertEquals(Dinheiro.de(12_500L, BRL), a.somar(b));
        assertEquals(Dinheiro.de(7_500L, BRL), a.subtrair(b));
        assertEquals(Dinheiro.de(-7_500L, BRL), b.subtrair(a), "diferença negativa é permitida no tipo");
        assertTrue(b.subtrair(a).negativo());
        assertEquals(Dinheiro.de(30_000L, BRL), a.multiplicar(3));
        assertEquals(Dinheiro.de(-30_000L, BRL), a.multiplicar(-3));
        assertTrue(Dinheiro.de(0L, BRL).zero());
        assertTrue(Dinheiro.de(1L, BRL).positivo());
    }

    @Test
    @DisplayName("ADR-0003 — estouro de long vira ESTOURO_ARITMETICO, nunca valor errado")
    void estouroAritmetico() {
        Dinheiro maximo = Dinheiro.de(Long.MAX_VALUE, BRL);
        Dinheiro minimo = Dinheiro.de(Long.MIN_VALUE, BRL);

        assertThrows(EstouroAritmeticoException.class, () -> maximo.somar(Dinheiro.de(1L, BRL)));
        assertThrows(EstouroAritmeticoException.class, () -> minimo.subtrair(Dinheiro.de(1L, BRL)));
        assertThrows(EstouroAritmeticoException.class, () -> maximo.multiplicar(2L));
        assertThrows(EstouroAritmeticoException.class,
            () -> Dinheiro.arredondar(new BigDecimal("999999999999999999999999999999"), BRL));
    }

    @Test
    @DisplayName("ADR-0003 — moeda incompatível falha em somar, subtrair e comparar")
    void moedaIncompativel() {
        Dinheiro reais = Dinheiro.de(100L, BRL);
        Dinheiro dolares = Dinheiro.de(100L, USD);

        assertThrows(MoedaIncompativelException.class, () -> reais.somar(dolares));
        assertThrows(MoedaIncompativelException.class, () -> reais.subtrair(dolares));
        assertThrows(MoedaIncompativelException.class, () -> reais.compareTo(dolares));
        assertThrows(ValorInvalidoException.class, () -> reais.somar(null));
        assertFalse(reais.equals(dolares), "mesmo centavos em moeda diferente não é o mesmo valor");
        assertEquals(reais, Dinheiro.de(100L, BRL));
        assertEquals(reais.hashCode(), Dinheiro.de(100L, BRL).hashCode());
    }

    @Test
    @DisplayName("ADR-0009 — rateio por maior resto, empate pela ordem dos itens")
    void rateioPorMaiorResto() {
        assertEquals(List.of(34L, 33L, 33L),
            Dinheiro.de(100L, BRL).ratear(List.of(1L, 1L, 1L)).stream().map(Dinheiro::centavos).toList());
        assertEquals(List.of(67L, 33L),
            Dinheiro.de(100L, BRL).ratear(List.of(2L, 1L)).stream().map(Dinheiro::centavos).toList());
        assertEquals(List.of(0L, 100L),
            Dinheiro.de(100L, BRL).ratear(List.of(0L, 5L)).stream().map(Dinheiro::centavos).toList(),
            "peso zero não recebe sobra");
        assertEquals(List.of(0L, 0L, 0L),
            Dinheiro.de(0L, BRL).ratear(List.of(1L, 1L, 1L)).stream().map(Dinheiro::centavos).toList());
    }

    @Test
    @DisplayName("ADR-0009 — rateio inválido falha com erro de domínio")
    void rateioInvalido() {
        Dinheiro valor = Dinheiro.de(100L, BRL);

        assertThrows(ValorInvalidoException.class, () -> valor.ratear(null));
        assertThrows(ValorInvalidoException.class, () -> valor.ratear(List.of()));
        assertThrows(ValorInvalidoException.class, () -> valor.ratear(List.of(0L, 0L)));
        assertThrows(ValorInvalidoException.class, () -> valor.ratear(List.of(1L, -1L)));
        assertThrows(ValorInvalidoException.class, () -> valor.ratear(java.util.Arrays.asList(1L, null)));
        assertThrows(ValorInvalidoException.class, () -> Dinheiro.de(-100L, BRL).ratear(List.of(1L)));
    }

    @Test
    @DisplayName("ADR-0009 — arredondar é o único ponto HALF_UP")
    void arredondamentoMeioParaCima() {
        assertEquals(Dinheiro.de(10_001L, BRL), Dinheiro.arredondar(new BigDecimal("100.005"), BRL));
        assertEquals(Dinheiro.de(10_000L, BRL), Dinheiro.arredondar(new BigDecimal("100.004"), BRL));
        assertEquals(Dinheiro.de(1_001L, BRL), Dinheiro.arredondar(new BigDecimal("10.005"), BRL));
        assertEquals(Dinheiro.de(-1L, BRL), Dinheiro.arredondar(new BigDecimal("-0.005"), BRL),
            "HALF_UP afasta do zero: -0,005 vira -0,01");
        assertEquals(Dinheiro.de(0L, BRL), Dinheiro.arredondar(BigDecimal.ZERO, BRL));
        assertThrows(ValorInvalidoException.class, () -> Dinheiro.arredondar(null, BRL));
        assertThrows(MoedaInvalidaException.class, () -> Dinheiro.arredondar(BigDecimal.ONE, null));
    }

    @Test
    @DisplayName("ADR-0003 — formatar em pt-BR: R$ 1.234,56 e sinal antes do símbolo")
    void formatacaoPtBr() {
        assertEquals("R$ 0,00", Dinheiro.de(0L, BRL).formatar());
        assertEquals("R$ 0,01", Dinheiro.de(1L, BRL).formatar());
        assertEquals("R$ 1.234,56", Dinheiro.de(123_456L, BRL).formatar());
        assertEquals("-R$ 1.234,56", Dinheiro.de(-123_456L, BRL).formatar());
        assertEquals("R$ 1.000.000,00", Dinheiro.de(100_000_000L, BRL).formatar());
        assertEquals(Dinheiro.de(123_456L, BRL).formatar(), Dinheiro.de(123_456L, BRL).toString());
    }

    @Test
    @DisplayName("ADR-0003 — valores grandes continuam exatos (sem double)")
    void valoresGrandes() {
        long centavos = 9_007_199_254_740_993L; // 2^53 + 1: perdido por qualquer double
        Dinheiro valor = Dinheiro.de(centavos, BRL);

        assertEquals(centavos, valor.centavos());
        assertEquals(centavos + 1L, valor.somar(Dinheiro.de(1L, BRL)).centavos());
        assertEquals("R$ 90.071.992.547.409,93", valor.formatar());
    }

    @Test
    @DisplayName("ADR-0009 — valores próximos de Long.MAX_VALUE continuam exatos no parcelamento e no rateio")
    void valoresProximosDoLimite() {
        Dinheiro maximo = Dinheiro.de(Long.MAX_VALUE, BRL);
        long base = 3_074_457_345_618_258_602L;

        // Casos válidos pelas regras (total não negativo, quantidade ≥ 1): o resultado cabe em long e a soma
        // fecha exatamente no máximo, sem estouro intermediário.
        assertEquals(List.of(base + 1, base, base),
            maximo.dividirEmParcelas(3).stream().map(Dinheiro::centavos).toList());
        assertEquals(Long.MAX_VALUE, total(maximo.dividirEmParcelas(3)));

        assertEquals(List.of(base + 1, base, base),
            maximo.ratear(List.of(1L, 1L, 1L)).stream().map(Dinheiro::centavos).toList());
        assertEquals(Long.MAX_VALUE, total(maximo.ratear(List.of(1L, 1L, 1L))));

        // 2 * Long.MAX_VALUE estoura long no produto: o BigInteger intermediário mantém o rateio exato.
        List<Dinheiro> proporcional = maximo.ratear(List.of(1L, 2L));
        assertEquals(Long.MAX_VALUE, total(proporcional));
        assertEquals(base, proporcional.get(0).centavos());
        assertEquals(base * 2 + 1, proporcional.get(1).centavos());
    }

    @Test
    @DisplayName("ADR-0009 — propriedade: em milhares de casos, a soma das parcelas é o total")
    void propriedadeParcelamentoPreservaOTotal() {
        Random aleatorio = new Random(20261129L);
        for (int caso = 0; caso < 3_000; caso++) {
            long centavos = aleatorio.nextLong(0L, 100_000_000_000L);
            int quantidade = 1 + aleatorio.nextInt(24);
            Dinheiro valor = Dinheiro.de(centavos, BRL);

            List<Dinheiro> parcelas = valor.dividirEmParcelas(quantidade);

            String contexto = "caso " + caso + ": " + centavos + " em " + quantidade + "x";
            assertEquals(quantidade, parcelas.size(), contexto);
            assertEquals(centavos, total(parcelas), contexto + " — soma das parcelas != total");
            long base = centavos / quantidade;
            long primeira = parcelas.get(0).centavos();
            for (int parcela = 1; parcela < quantidade; parcela++) {
                assertEquals(base, parcelas.get(parcela).centavos(), contexto + " — parcela fora da base");
            }
            assertTrue(primeira >= base, contexto);
            assertTrue(primeira - base <= quantidade - 1, contexto + " — sobra excedeu N-1 centavos");
            assertEquals(centavos - base * quantidade, primeira - base, contexto + " — sobra fora da 1ª");
        }
    }

    @Test
    @DisplayName("ADR-0009 — propriedade: em milhares de casos, o rateio preserva o total e difere em ≤ 1 centavo")
    void propriedadeRateioPreservaOTotal() {
        Random aleatorio = new Random(20261129L);
        for (int caso = 0; caso < 3_000; caso++) {
            long centavos = aleatorio.nextLong(0L, 50_000_000_000L);
            int itens = 1 + aleatorio.nextInt(8);
            List<Long> pesos = new ArrayList<>(itens);
            long somaPesos = 0L;
            for (int item = 0; item < itens; item++) {
                long peso = aleatorio.nextInt(51);
                pesos.add(peso);
                somaPesos += peso;
            }
            if (somaPesos == 0L) {
                pesos.set(0, 1L);
                somaPesos = 1L;
            }
            Dinheiro valor = Dinheiro.de(centavos, BRL);

            List<Dinheiro> partes = valor.ratear(pesos);

            String contexto = "caso " + caso + ": " + centavos + " com pesos " + pesos;
            assertEquals(itens, partes.size(), contexto);
            assertEquals(centavos, total(partes), contexto + " — soma das partes != total");
            for (int item = 0; item < itens; item++) {
                long exato = java.math.BigInteger.valueOf(centavos)
                    .multiply(java.math.BigInteger.valueOf(pesos.get(item)))
                    .divide(java.math.BigInteger.valueOf(somaPesos))
                    .longValueExact();
                long parte = partes.get(item).centavos();
                assertTrue(parte == exato || parte == exato + 1,
                    contexto + " — item " + item + ": parte " + parte + " não é " + exato
                        + " nem " + (exato + 1));
                assertTrue(parte >= 0L, contexto + " — parte negativa");
                if (pesos.get(item) == 0L) {
                    assertEquals(0L, parte, contexto + " — peso zero não pode receber centavos");
                }
            }
        }
    }

    @Test
    @DisplayName("Moeda — código ISO estrito, padrão BRL e código desconhecido recusado")
    void moedaIsoEstrita() {
        assertEquals(Moeda.BRL, Moeda.padrao());
        assertEquals(Moeda.BRL, Moeda.de("BRL"));
        assertEquals("BRL", Moeda.BRL.codigo());
        assertThrows(MoedaInvalidaException.class, () -> Moeda.de(null));
        assertThrows(MoedaInvalidaException.class, () -> Moeda.de(""));
        assertThrows(MoedaInvalidaException.class, () -> Moeda.de("brl"));
        assertThrows(MoedaInvalidaException.class, () -> Moeda.de(" BRL"));
        assertThrows(MoedaInvalidaException.class, () -> Moeda.de("XYZ"));
    }
}
