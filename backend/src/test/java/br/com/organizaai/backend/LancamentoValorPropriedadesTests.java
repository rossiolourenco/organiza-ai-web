package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dto.CentavosInteiros;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/RN-001/ADR-0003 e F1-T11/DD-05 — propriedades da representação monetária.
 *
 * <p>Nenhuma das tarefas introduz cálculo financeiro (saldo é F1-T05): a regra de dinheiro é a <b>representação</b>
 * — todo valor é inteiro em centavos, sem truncamento do JSON/validação. O lançamento exige {@code > 0} até o teto
 * de negócio ({@link LimiteValorLancamento#TETO_CENTAVOS}); o saldo inicial de conta aceita negativo/zero, mas só
 * dentro do teto seguro dos clientes {@link LimiteCentavos#TETO_SEGURO} (2^53-1, DD-05). O teste gera 1.000
 * {@code long} (fixos nos extremos, metade aleatória livre e metade aleatória dentro do teto), prova que o
 * validador real do DTO aceita <b>se e somente se</b> o valor está no intervalo; a variante positiva recusa
 * {@code <= 0}; outro laço prova o teto do lançamento nos extremos e um teste garante que a mensagem padrão
 * informa a faixa segura. O cálculo financeiro continua coberto por {@code DinheiroTests} (3.000 casos) no mesmo
 * gate.</p>
 */
class LancamentoValorPropriedadesTests {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    /** Campo de centavos do saldo inicial de conta: aceita negativo/zero dentro do teto seguro dos clientes. */
    record CentavosSaldoInicial(@CentavosInteiros JsonNode valor) {
    }

    /** Campo de centavos do lançamento: inteiro, {@code > 0} e até o teto de negócio. */
    record CentavosPositivos(@CentavosInteiros(positivo = true, maximo = LimiteValorLancamento.TETO_CENTAVOS)
                             JsonNode valor) {
    }

    @Test
    @DisplayName("DD-05/RN-001 — 1.000 longs: aceita se e somente se |valor| <= 2^53-1; positivo recusa <= 0")
    void saldoInicialAceitaSomenteDentroDoTetoSeguro() {
        long teto = LimiteCentavos.TETO_SEGURO;
        Random aleatorio = new Random(20261202L);
        List<Long> fixos = List.of(0L, 1L, -1L, teto, -teto, teto + 1, -teto - 1, Long.MAX_VALUE, Long.MIN_VALUE);

        for (int caso = 0; caso < 1_000; caso++) {
            long valor;
            if (caso < fixos.size()) {
                valor = fixos.get(caso);
            } else if (caso % 2 == 0) {
                valor = aleatorio.nextLong();
            } else {
                // Metade dos casos gerados dentro do teto, para a aceitação não ser provada só nos fixos.
                valor = Math.floorMod(aleatorio.nextLong(), 2 * teto + 1) - teto;
            }
            JsonNode no = JSON.valueToTree(valor);
            boolean dentro = valor >= -teto && valor <= teto;

            assertEquals(dentro, VALIDATOR.validate(new CentavosSaldoInicial(no)).isEmpty(),
                "o saldo inicial aceita se e somente se está no teto seguro: " + valor);

            var positivos = VALIDATOR.validate(new CentavosPositivos(no));
            if (valor > 0 && valor <= LimiteValorLancamento.TETO_CENTAVOS) {
                assertTrue(positivos.isEmpty(), "positivo dentro do teto é aceito: " + valor);
            } else {
                assertEquals(1, positivos.size(), "zero/negativo/acima do teto é recusado: " + valor);
                assertEquals("valor", positivos.iterator().next().getPropertyPath().toString());
            }
        }
    }

    @Test
    @DisplayName("DD-05 — o teto 2^53-1 é inclusivo nos dois sentidos e o valor seguinte reprova no campo")
    void tetoSeguroEhInclusivoNosDoisSentidos() {
        long teto = LimiteCentavos.TETO_SEGURO;
        assertEquals((1L << 53) - 1, teto, "2^53 - 1 é o maior inteiro exato do JavaScript");

        assertTrue(VALIDATOR.validate(new CentavosSaldoInicial(JSON.valueToTree(teto))).isEmpty(),
            "o limite positivo é aceito");
        assertTrue(VALIDATOR.validate(new CentavosSaldoInicial(JSON.valueToTree(-teto))).isEmpty(),
            "o limite negativo é aceito");
        for (long invalido : new long[] {teto + 1, -teto - 1, Long.MAX_VALUE, Long.MIN_VALUE}) {
            var erros = VALIDATOR.validate(new CentavosSaldoInicial(JSON.valueToTree(invalido)));
            assertEquals(1, erros.size(), "fora do teto seguro reprova: " + invalido);
            assertEquals("valor", erros.iterator().next().getPropertyPath().toString(),
                "o erro é do campo de centavos: " + invalido);
        }
    }

    @Test
    @DisplayName("DD-05 — DTO sem `message` próprio recebe a faixa segura na mensagem padrão")
    void mensagemPadraoTrazFaixaSegura() {
        long teto = LimiteCentavos.TETO_SEGURO;
        var erros = VALIDATOR.validate(new CentavosSaldoInicial(JSON.valueToTree(teto + 1)));

        assertEquals(1, erros.size());
        String mensagem = erros.iterator().next().getMessage();
        assertEquals(LimiteCentavos.MENSAGEM_PADRAO, mensagem);
        assertTrue(mensagem.contains("90.071.992.547.409,91"),
            "a mensagem padrão informa a faixa segura: " + mensagem);
        assertFalse(mensagem.contains("sem casas decimais"),
            "um inteiro fora da faixa não pode receber a mensagem de decimal: " + mensagem);
    }

    @Test
    @DisplayName("RN-001 — o teto de R$ 100 bi do lançamento é inclusivo e o centavo acima (ou Long.MAX_VALUE) reprova")
    void tetoDoLancamentoEhInclusivo() {
        long teto = LimiteValorLancamento.TETO_CENTAVOS;
        assertEquals(10_000_000_000_000L, teto, "R$ 100 bi em centavos");
        assertTrue(teto < (1L << 53), "o teto cabe no inteiro seguro do JavaScript");

        assertTrue(VALIDATOR.validate(new CentavosPositivos(JSON.valueToTree(teto))).isEmpty(),
            "o teto exato é aceito");
        assertTrue(VALIDATOR.validate(new CentavosPositivos(JSON.valueToTree(teto - 1))).isEmpty());
        assertEquals(1, VALIDATOR.validate(new CentavosPositivos(JSON.valueToTree(teto + 1))).size(),
            "um centavo acima do teto reprova");
        assertEquals(1, VALIDATOR.validate(new CentavosPositivos(JSON.valueToTree(Long.MAX_VALUE))).size(),
            "Long.MAX_VALUE reprova no lançamento (o teto de negócio é menor que o long)");
    }

    @Test
    @DisplayName("RN-001/ADR-0003 — decimal e string não são centavos inteiros (sem a coerção do Jackson)")
    void decimalEStringNaoSaoCentavos() {
        for (String literal : List.of("1234.56", "1234.0", "\"1234\"", "true", "null", "1e3")) {
            JsonNode no = JSON.readTree("{\"valor\":" + literal + "}").get("valor");
            assertTrue(VALIDATOR.validate(new CentavosSaldoInicial(no)).size() == 1,
                "literal não inteiro precisa reprovar: " + literal);
        }
    }
}
