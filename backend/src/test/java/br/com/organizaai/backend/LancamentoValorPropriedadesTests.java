package br.com.organizaai.backend;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/RN-001/ADR-0003 — propriedade da representação monetária do lançamento.
 *
 * <p>A F1-T03 não introduz cálculo financeiro (saldo é F1-T05): a regra de dinheiro desta tarefa é a
 * <b>representação</b> — todo valor é inteiro em centavos, sem truncamento do JSON/validação, e o lançamento
 * exige {@code > 0} até o teto de negócio ({@link LimiteValorLancamento#TETO_CENTAVOS}). O teste gera 1.000
 * {@code long} aleatórios (incluindo 0, 1, −1 e os extremos) e prova, pelo validador real do DTO, que qualquer
 * inteiro cabe em {@code long}, é lido de volta idêntico e que a variante positiva recusa {@code <= 0}; um segundo
 * laço prova o teto nos extremos ({@code teto}, {@code teto + 1}, {@code Long.MAX_VALUE}). O cálculo financeiro
 * continua coberto por {@code DinheiroTests} (3.000 casos) no mesmo gate.</p>
 */
class LancamentoValorPropriedadesTests {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    /** Campo de centavos que aceita qualquer inteiro (equivalente ao saldo inicial de conta). */
    record CentavosLivres(@CentavosInteiros JsonNode valor) {
    }

    /** Campo de centavos do lançamento: inteiro, {@code > 0} e até o teto de negócio. */
    record CentavosPositivos(@CentavosInteiros(positivo = true, maximo = LimiteValorLancamento.TETO_CENTAVOS)
                             JsonNode valor) {
    }

    @Test
    @DisplayName("RN-001/ADR-0003 — 1.000 longs aleatórios são preservados pelo JSON/validação; positivo recusa <= 0")
    void todoLongEhPreservadoESoPositivoPassaNoLancamento() {
        Random aleatorio = new Random(20261129L);
        List<Long> fixos = List.of(0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE - 1,
            Long.MIN_VALUE + 1);

        for (int caso = 0; caso < 1_000; caso++) {
            long valor = caso < fixos.size() ? fixos.get(caso) : aleatorio.nextLong();
            JsonNode no = JSON.valueToTree(valor);

            assertTrue(VALIDATOR.validate(new CentavosLivres(no)).isEmpty(),
                "todo long é um inteiro válido: " + valor);
            assertEquals(valor, no.longValue(), "o valor não pode ser truncado: " + valor);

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
    @DisplayName("RN-001 — o teto de R$ 100 bi é inclusivo e o centavo acima (ou Long.MAX_VALUE) reprova")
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
            assertTrue(VALIDATOR.validate(new CentavosLivres(no)).size() == 1,
                "literal não inteiro precisa reprovar: " + literal);
        }
    }
}
