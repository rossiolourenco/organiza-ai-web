package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * F1-T05 — casos determinísticos do cálculo de saldo de uma conta (RN-010, RN-011, RN-014; ADR-0003).
 *
 * <p>Complementa {@code CalculadoraSaldoPropriedadesTests} (aleatório) e o teste HTTP que compara esta função
 * com a consulta agregada do repositório (skill {@code organiza-financas-dominio}).</p>
 */
class CalculadoraSaldoTests {

    private static final Moeda BRL = Moeda.BRL;
    private static final LocalDate INICIO = LocalDate.of(2026, 1, 1);
    private static final LocalDate HOJE = LocalDate.of(2026, 11, 29);

    static Dinheiro reais(long centavos) {
        return Dinheiro.de(centavos, BRL);
    }

    static MovimentoSaldo pago(long centavos, LocalDate data, LocalDate pagoEm) {
        return new MovimentoSaldo(centavos, data, pagoEm);
    }

    static MovimentoSaldo pendente(long centavos, LocalDate data) {
        return new MovimentoSaldo(centavos, data, null);
    }

    static CalculadoraSaldo.Saldo calcular(Dinheiro saldoInicial, LocalDate inicio, List<MovimentoSaldo> movimentos,
                                           LocalDate hoje, LocalDate data) {
        return CalculadoraSaldo.calcular(saldoInicial, inicio, movimentos, hoje, data);
    }

    @Test
    @DisplayName("RN-010 — realizado soma entradas e subtrai saídas pagas até a data; pendente não entra")
    void realizadoSomaPagamentosAteAData() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(30000, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 10)),
            pago(-10000, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 1)),
            pago(5000, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1)),
            pendente(999999, LocalDate.of(2026, 1, 20)));

        assertEquals(reais(120000),
            calcular(reais(100000), INICIO, movimentos, HOJE, LocalDate.of(2026, 2, 15)).realizado());
        assertEquals(reais(125000),
            calcular(reais(100000), INICIO, movimentos, HOJE, LocalDate.of(2026, 3, 31)).realizado(),
            "as três parcelas pagas entram; a pendente não");
    }

    @Test
    @DisplayName("RN-010 — pagoEm na própria data conta; um dia depois não; pago no futuro fica fora do realizado")
    void limiteDoPagamentoEhInclusivo() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(1000, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31)),
            pago(2000, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 1)),
            pago(4000, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 1)));

        assertEquals(reais(1000),
            calcular(reais(0), INICIO, movimentos, HOJE, LocalDate.of(2026, 3, 31)).realizado());
        assertEquals(reais(3000),
            calcular(reais(0), INICIO, movimentos, HOJE, LocalDate.of(2026, 4, 1)).realizado());
    }

    @Test
    @DisplayName("RN-011 — previsto = realizado de hoje + pendentes com data <= D (atrasada entra; futura não)")
    void previstoAncoraNoRealizadoDeHoje() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(30000, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 10)),
            pendente(-2000, LocalDate.of(2026, 2, 1)),
            pendente(5000, LocalDate.of(2026, 12, 20)));

        CalculadoraSaldo.Saldo curto = calcular(reais(100000), INICIO, movimentos, HOJE,
            LocalDate.of(2026, 3, 31));
        assertEquals(reais(130000), curto.realizado(), "só o pago entra no realizado");
        assertEquals(reais(128000), curto.previsto(),
            "realizado de hoje (130000) + despesa pendente já vencida (-2000); a de 20/12 não entra");

        assertEquals(reais(133000),
            calcular(reais(100000), INICIO, movimentos, HOJE, LocalDate.of(2026, 12, 31)).previsto(),
            "com D depois das duas pendentes, as duas entram");
    }

    @Test
    @DisplayName("RN-011 — lançamento pago com pagoEm > hoje não entra no previsto (o previsto só projeta pendentes)")
    void pagoNoFuturoNaoEntraNoPrevisto() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(20000, LocalDate.of(2026, 6, 1), LocalDate.of(2027, 1, 10)));

        CalculadoraSaldo.Saldo saldo = calcular(reais(10000), INICIO, movimentos, HOJE,
            LocalDate.of(2026, 12, 31));

        assertEquals(reais(10000), saldo.realizado(), "pago em 2027-01-10 ainda não entrou no realizado");
        assertEquals(reais(10000), saldo.previsto(), "não é pendente: RN-011 não o projeta");
    }

    @Test
    @DisplayName("RN-011 — D antes de hoje: realizado de hoje é a âncora; só pendentes vencidas até D entram")
    void dataAntesDeHojeUsaRealizadoDeHojeComoAncora() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(30000, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 10)),
            pago(-2000, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 15)),
            pendente(5000, LocalDate.of(2026, 3, 1)),
            pendente(-7000, LocalDate.of(2026, 9, 1)));

        CalculadoraSaldo.Saldo saldo = calcular(reais(100000), INICIO, movimentos, HOJE,
            LocalDate.of(2026, 4, 30));

        assertEquals(reais(130000), saldo.realizado(), "realizado em 30/04: só o pago até a data");
        assertEquals(reais(133000), saldo.previsto(),
            "realizado de hoje (128000) + entrada pendente de 01/03 (5000); a de 01/09 fica fora");
    }

    @Test
    @DisplayName("RN-014 — lançamento antes do saldo inicial não entra (pago e pendente); na data inicial entra")
    void ancoraDoSaldoInicial() {
        LocalDate inicio = LocalDate.of(2026, 2, 1);
        List<MovimentoSaldo> movimentos = List.of(
            pago(-99999, LocalDate.of(2026, 1, 31), LocalDate.of(2026, 1, 31)),
            pendente(-88888, LocalDate.of(2026, 1, 15)),
            pago(1000, inicio, inicio),
            pendente(2000, inicio));

        CalculadoraSaldo.Saldo saldo = calcular(reais(50000), inicio, movimentos, HOJE,
            LocalDate.of(2026, 12, 31));

        assertEquals(reais(51000), saldo.realizado(), "só o movimento na data inicial conta");
        assertEquals(reais(53000), saldo.previsto(), "inicial + pago na âncora + pendente na âncora");
    }

    @Test
    @DisplayName("RN-014 — pagamento anterior à data do saldo inicial não entra: o saldo inicial já o reflete")
    void pagamentoAntesDoSaldoInicialNaoEntra() {
        LocalDate inicio = LocalDate.of(2026, 2, 1);
        List<MovimentoSaldo> movimentos = List.of(
            pago(-3000, LocalDate.of(2026, 2, 10), LocalDate.of(2026, 1, 20)),
            pago(-1000, LocalDate.of(2026, 2, 10), inicio));

        CalculadoraSaldo.Saldo saldo = calcular(reais(10000), inicio, movimentos, HOJE,
            LocalDate.of(2026, 12, 31));

        assertEquals(reais(9000), saldo.realizado(), "só o pagamento na data inicial conta");
        assertEquals(reais(9000), saldo.previsto());
    }

    @Test
    @DisplayName("RN-014 — data de referência antes do saldo inicial: realizado = saldo inicial; previsto = hoje")
    void dataAntesDoSaldoInicial() {        LocalDate inicio = LocalDate.of(2026, 2, 1);
        List<MovimentoSaldo> movimentos = List.of(
            pago(1000, inicio, inicio),
            pendente(2000, inicio));

        CalculadoraSaldo.Saldo saldo = calcular(reais(50000), inicio, movimentos, HOJE,
            LocalDate.of(2026, 1, 15));

        assertEquals(reais(50000), saldo.realizado(), "nada aconteceu antes da conta existir");
        assertEquals(reais(51000), saldo.previsto(),
            "âncora é o realizado de hoje (51000); nenhuma pendente com data <= 15/01 é elegível");
    }

    @Test
    @DisplayName("RN-001 — saldo inicial negativo (cheque especial) e centavos ímpares somam exatamente")
    void saldoInicialNegativoECentavos() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(5000, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2)),
            pago(12345, LocalDate.of(2026, 1, 3), LocalDate.of(2026, 1, 3)),
            pago(-6789, LocalDate.of(2026, 1, 4), LocalDate.of(2026, 1, 4)),
            pendente(-1, LocalDate.of(2026, 1, 5)));

        CalculadoraSaldo.Saldo saldo = calcular(reais(-5000), INICIO, movimentos, HOJE,
            LocalDate.of(2026, 12, 31));

        assertEquals(reais(-5000 + 5000 + 12345 - 6789), saldo.realizado());
        assertEquals(reais(-5000 + 5000 + 12345 - 6789 - 1), saldo.previsto());
    }

    @Test
    @DisplayName("RN-010/RN-011 — sem movimento, os dois saldos são o saldo inicial em qualquer data")
    void semMovimentos() {
        CalculadoraSaldo.Saldo saldo = calcular(reais(0), INICIO, List.of(), HOJE,
            LocalDate.of(2026, 12, 31));

        assertEquals(reais(0), saldo.realizado());
        assertEquals(reais(0), saldo.previsto());
    }

    @Test
    @DisplayName("RN-010 — 29/02 de ano bissexto e 31/12/9999 são limites inclusivos válidos")
    void bissextoEViradaDeAno() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(1000, LocalDate.of(2028, 2, 29), LocalDate.of(2028, 2, 29)),
            pago(2000, LocalDate.of(9999, 12, 31), LocalDate.of(9999, 12, 31)));

        assertEquals(reais(0),
            calcular(reais(0), INICIO, movimentos, HOJE, LocalDate.of(2028, 2, 28)).realizado());
        assertEquals(reais(1000),
            calcular(reais(0), INICIO, movimentos, HOJE, LocalDate.of(2028, 2, 29)).realizado());
        assertEquals(reais(3000),
            calcular(reais(0), INICIO, movimentos, HOJE, LocalDate.of(9999, 12, 31)).realizado());
    }

    @Test
    @DisplayName("RN-001 — soma que estoura o long falha alto (ESTOURO_ARITMETICO), nunca dá a volta")
    void estouroFalhaAlto() {
        List<MovimentoSaldo> movimentos = List.of(
            pago(1, LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 2)));

        assertThrows(EstouroAritmeticoException.class, () -> calcular(
            reais(Long.MAX_VALUE), INICIO, movimentos, HOJE, LocalDate.of(2026, 12, 31)));
    }

    @Test
    @DisplayName("RN-010/RN-014 — argumento obrigatório nulo é erro de programação (falha alto)")
    void argumentosObrigatorios() {
        List<MovimentoSaldo> movimentos = List.of();

        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.calcular(null, INICIO, movimentos, HOJE, HOJE));
        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.calcular(reais(0), null, movimentos, HOJE, HOJE));
        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.calcular(reais(0), INICIO, null, HOJE, HOJE));
        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.calcular(reais(0), INICIO, movimentos, null, HOJE));
        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.calcular(reais(0), INICIO, movimentos, HOJE, null));
        assertThrows(IllegalStateException.class, () -> new MovimentoSaldo(1, null, null));
    }

    @Test
    @DisplayName("RN-010/RN-011 — compor aplica as fórmulas sobre as somas já filtradas, na mesma moeda")
    void comporAplicaAsFormulas() {
        CalculadoraSaldo.Saldo saldo = CalculadoraSaldo.compor(
            reais(1000), reais(300), reais(200), reais(-100));

        assertEquals(reais(1300), saldo.realizado(), "saldo inicial + pagos até a referência");
        assertEquals(reais(1100), saldo.previsto(), "saldo inicial + pagos até hoje + pendentes até a referência");

        assertThrows(IllegalStateException.class,
            () -> CalculadoraSaldo.compor(null, reais(0), reais(0), reais(0)));
        assertThrows(MoedaIncompativelException.class, () -> CalculadoraSaldo.compor(
            reais(0), Dinheiro.de(1, Moeda.USD), reais(0), reais(0)));
    }
}
