package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * F1-T05 — testes baseados em propriedades do cálculo de saldo (RN-010, RN-011, RN-014; 200 casos por
 * propriedade, semente fixa). Exigência de cálculo financeiro do {@code AGENTS.md}/skill {@code ds-testing}.
 *
 * <p>As propriedades comparam a saída da calculadora com uma soma independente no teste (mesma ideia da
 * comparação função pura × consulta SQL no teste HTTP) e verificam invariâncias que não dependem da implementação:
 * ordem, âncora do saldo inicial, delta entre datas e ausência de pendentes.</p>
 */
class CalculadoraSaldoPropriedadesTests {

    private static final Moeda BRL = Moeda.BRL;
    private static final LocalDate BASE = LocalDate.of(2026, 6, 1);
    private static final int CASOS = 200;

    /** Cenário aleatório dos testes. */
    private record Caso(Dinheiro saldoInicial, LocalDate inicio, List<MovimentoSaldo> movimentos,
                        LocalDate hoje, LocalDate data) {
    }

    private static Caso caso(Random sorteio) {
        long centavos = sorteio.nextLong(-1_000_000L, 1_000_000L);
        LocalDate inicio = BASE.plusDays(sorteio.nextInt(-400, 400));
        LocalDate hoje = BASE.plusDays(sorteio.nextInt(-30, 30));
        LocalDate data = BASE.plusDays(sorteio.nextInt(-800, 800));
        int quantidade = sorteio.nextInt(0, 60);
        List<MovimentoSaldo> movimentos = new ArrayList<>(quantidade);
        for (int i = 0; i < quantidade; i++) {
            long valor = sorteio.nextLong(1L, 1_000_000L) * (sorteio.nextBoolean() ? 1 : -1);
            LocalDate competencia = BASE.plusDays(sorteio.nextInt(-800, 800));
            LocalDate pagoEm = sorteio.nextBoolean()
                ? competencia.plusDays(sorteio.nextInt(-60, 60))
                : null;
            movimentos.add(new MovimentoSaldo(valor, competencia, pagoEm));
        }
        return new Caso(Dinheiro.de(centavos, BRL), inicio, List.copyOf(movimentos), hoje, data);
    }

    /** Soma independente do realizado esperado (RN-010 + RN-014). */
    private static long realizadoEsperado(Caso caso) {
        long total = caso.saldoInicial().centavos();
        for (MovimentoSaldo movimento : caso.movimentos()) {
            boolean depoisDaAncora = movimento.data().compareTo(caso.inicio()) >= 0;
            boolean pagoDepoisDaAncora = movimento.pagoEm() != null
                && movimento.pagoEm().compareTo(caso.inicio()) >= 0;
            boolean pagoAteAData = movimento.pagoEm() != null
                && movimento.pagoEm().compareTo(caso.data()) <= 0;
            if (depoisDaAncora && pagoDepoisDaAncora && pagoAteAData) {
                total += movimento.valorCentavos();
            }
        }
        return total;
    }

    /** Soma independente do previsto esperado (RN-011 + RN-014). */
    private static long previstoEsperado(Caso caso) {
        long total = caso.saldoInicial().centavos();
        for (MovimentoSaldo movimento : caso.movimentos()) {
            if (movimento.data().compareTo(caso.inicio()) < 0) {
                continue;
            }
            if (movimento.pagoEm() != null && movimento.pagoEm().compareTo(caso.inicio()) >= 0
                && movimento.pagoEm().compareTo(caso.hoje()) <= 0) {
                total += movimento.valorCentavos();
            }
            if (movimento.pagoEm() == null && movimento.data().compareTo(caso.data()) <= 0) {
                total += movimento.valorCentavos();
            }
        }
        return total;
    }

    private static CalculadoraSaldo.Saldo calcular(Caso caso) {
        return CalculadoraSaldo.calcular(caso.saldoInicial(), caso.inicio(), caso.movimentos(),
            caso.hoje(), caso.data());
    }

    @Test
    @DisplayName("RN-010 — realizado aleatório é igual à soma independente em 200 casos")
    void realizadoIgualASomaIndependente() {
        Random sorteio = new Random(20261129L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            assertEquals(Dinheiro.de(realizadoEsperado(cenario), BRL), calcular(cenario).realizado(),
                "caso " + caso + ": " + cenario);
        }
    }

    @Test
    @DisplayName("RN-011 — previsto aleatório é igual à soma independente em 200 casos")
    void previstoIgualASomaIndependente() {
        Random sorteio = new Random(19850410L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            assertEquals(Dinheiro.de(previstoEsperado(cenario), BRL), calcular(cenario).previsto(),
                "caso " + caso + ": " + cenario);
        }
    }

    @Test
    @DisplayName("RN-010/RN-011 — a ordem dos movimentos não muda os saldos em 200 casos")
    void ordemNaoImporta() {
        Random sorteio = new Random(777L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            List<MovimentoSaldo> embaralhados = new ArrayList<>(cenario.movimentos());
            Collections.shuffle(embaralhados, new Random(sorteio.nextLong()));

            CalculadoraSaldo.Saldo original = calcular(cenario);
            CalculadoraSaldo.Saldo outraOrdem = CalculadoraSaldo.calcular(cenario.saldoInicial(),
                cenario.inicio(), embaralhados, cenario.hoje(), cenario.data());

            assertEquals(original, outraOrdem, "caso " + caso);
        }
    }

    @Test
    @DisplayName("RN-010 — realizar até D2 menos até D1 é a soma assinada dos pagos no intervalo, em 200 casos")
    void deltaEntreDatas() {
        Random sorteio = new Random(424242L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            LocalDate d1 = cenario.hoje().minusDays(sorteio.nextInt(1, 120));
            LocalDate d2 = d1.plusDays(sorteio.nextInt(1, 240));

            long esperado = 0L;
            for (MovimentoSaldo movimento : cenario.movimentos()) {
                if (movimento.pagoEm() != null && movimento.data().compareTo(cenario.inicio()) >= 0
                    && movimento.pagoEm().compareTo(cenario.inicio()) >= 0
                    && movimento.pagoEm().isAfter(d1) && !movimento.pagoEm().isAfter(d2)) {
                    esperado += movimento.valorCentavos();
                }
            }
            Dinheiro antes = CalculadoraSaldo.calcular(cenario.saldoInicial(), cenario.inicio(),
                cenario.movimentos(), cenario.hoje(), d1).realizado();
            Dinheiro depois = CalculadoraSaldo.calcular(cenario.saldoInicial(), cenario.inicio(),
                cenario.movimentos(), cenario.hoje(), d2).realizado();

            assertEquals(Dinheiro.de(esperado, BRL), depois.subtrair(antes), "caso " + caso);
        }
    }

    @Test
    @DisplayName("RN-014 — movimentos anteriores ao saldo inicial não mudam nenhum saldo, em 200 casos")
    void antesDaAncoraNaoMudaNada() {
        Random sorteio = new Random(987654L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            List<MovimentoSaldo> comAntigos = new ArrayList<>(cenario.movimentos());
            int antigos = sorteio.nextInt(1, 10);
            for (int i = 0; i < antigos; i++) {
                LocalDate competencia = cenario.inicio().minusDays(sorteio.nextInt(1, 300));
                LocalDate pagoEm = sorteio.nextBoolean()
                    ? competencia.plusDays(sorteio.nextInt(0, 30)) : null;
                comAntigos.add(new MovimentoSaldo(sorteio.nextLong(1L, 500_000L), competencia, pagoEm));
            }

            CalculadoraSaldo.Saldo semAntigos = calcular(cenario);
            CalculadoraSaldo.Saldo resultado = CalculadoraSaldo.calcular(cenario.saldoInicial(),
                cenario.inicio(), comAntigos, cenario.hoje(), cenario.data());

            assertEquals(semAntigos, resultado, "caso " + caso);
        }
    }

    @Test
    @DisplayName("RN-011 — sem pendentes, o previsto em qualquer data é o realizado de hoje, em 200 casos")
    void semPendentesPrevistoIgualRealizadoDeHoje() {
        Random sorteio = new Random(5150L);
        for (int caso = 0; caso < CASOS; caso++) {
            Caso cenario = caso(sorteio);
            List<MovimentoSaldo> somentePagos = cenario.movimentos().stream()
                .filter(MovimentoSaldo::pago)
                .toList();

            CalculadoraSaldo.Saldo saldo = CalculadoraSaldo.calcular(cenario.saldoInicial(), cenario.inicio(),
                somentePagos, cenario.hoje(), cenario.data());
            Dinheiro realizadoHoje = CalculadoraSaldo.calcular(cenario.saldoInicial(), cenario.inicio(),
                somentePagos, cenario.hoje(), cenario.hoje()).realizado();

            assertEquals(realizadoHoje, saldo.previsto(), "caso " + caso);
        }
    }
}
