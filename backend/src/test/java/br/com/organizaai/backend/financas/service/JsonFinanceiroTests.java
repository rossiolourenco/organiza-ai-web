package br.com.organizaai.backend.financas.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T07 — hash canônico do corpo (RN-100/101) e envelope da resposta gravada.
 */
class JsonFinanceiroTests {

    private static final String OPERACAO = "lancamentos.criar";

    @Test
    @DisplayName("RN-101 — a ordem dos campos no JSON não muda o hash (mesmo conteúdo)")
    void ordemDosCamposNaoMudaOHash() {
        Map<String, Object> primeiro = new LinkedHashMap<>();
        primeiro.put("valorCentavos", 12_345);
        primeiro.put("descricao", "Mercado");
        primeiro.put("contaId", 7);
        primeiro.put("observacao", null);

        Map<String, Object> segundo = new LinkedHashMap<>();
        segundo.put("observacao", null);
        segundo.put("contaId", 7);
        segundo.put("descricao", "Mercado");
        segundo.put("valorCentavos", 12_345);

        assertEquals(JsonFinanceiro.hashCanonico(OPERACAO, primeiro),
            JsonFinanceiro.hashCanonico(OPERACAO, segundo));
        assertEquals("{\"contaId\":7,\"descricao\":\"Mercado\",\"observacao\":null,\"valorCentavos\":12345}",
            JsonFinanceiro.canonico(primeiro));
    }

    @Test
    @DisplayName("RN-101 — conteúdo diferente muda o hash (inclusive ordem de lista e tipo do número)")
    void conteudoDiferenteMudaOHash() {
        String base = JsonFinanceiro.hashCanonico(OPERACAO,
            Map.of("valorCentavos", 100, "tags", List.of("a", "b")));

        assertNotEquals(base, JsonFinanceiro.hashCanonico(OPERACAO,
            Map.of("valorCentavos", 101, "tags", List.of("a", "b"))));
        assertNotEquals(base, JsonFinanceiro.hashCanonico(OPERACAO,
            Map.of("valorCentavos", 100, "tags", List.of("b", "a"))));
        assertNotEquals(base, JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valorCentavos", 100)));
        assertEquals(JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valorCentavos", 100)),
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valorCentavos", 100L)),
            "100 e 100L são o mesmo conteúdo");
        assertEquals(JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", new BigDecimal("10.50"))),
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", new BigDecimal("10.5"))),
            "escala supérflua não muda o número");
    }

    @Test
    @DisplayName("RN-101 — a operação faz parte do hash: mesma chave em outra rota não é replay")
    void operacaoFazParteDoHash() {
        Map<String, Object> corpo = Map.of("valorCentavos", 100);

        assertNotEquals(JsonFinanceiro.hashCanonico("lancamentos.criar", corpo),
            JsonFinanceiro.hashCanonico("transferencias.criar", corpo),
            "mesmo corpo em operações diferentes precisa de hash diferente");
        assertEquals(JsonFinanceiro.hashCanonico("lancamentos.criar", corpo),
            JsonFinanceiro.hashCanonico("lancamentos.criar", corpo));
        assertThrows(IllegalStateException.class,
            () -> JsonFinanceiro.hashCanonico(null, corpo));
        assertThrows(IllegalStateException.class,
            () -> JsonFinanceiro.hashCanonico("  ", corpo));
    }

    @Test
    @DisplayName("RN-100 — o hash é SHA-256 hexadecimal (64 caracteres), estável")
    void hashSha256Estavel() {
        String hash = JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valorCentavos", 1));

        assertEquals(64, hash.length());
        assertTrue(hash.matches("^[0-9a-f]{64}$"), hash);
        assertEquals(hash, JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valorCentavos", 1)));
        assertEquals(JsonFinanceiro.sha256("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "vetor conhecido do SHA-256");
    }

    @Test
    @DisplayName("RN-101 — decimais grandes não colidem no hash (BigDecimal, não double)")
    void decimaisGrandesNaoColidem() {
        BigDecimal primeiro = new BigDecimal("12345678901234567.88");
        BigDecimal segundo = new BigDecimal("12345678901234567.89");

        assertNotEquals(
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", primeiro)),
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", segundo)),
            "dois decimais que um double arredondaria para o mesmo valor precisam de hashes diferentes");
        assertEquals(
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", new BigDecimal("12345678901234567.880"))),
            JsonFinanceiro.hashCanonico(OPERACAO, Map.of("valor", primeiro)),
            "escala extra não muda o conteúdo");
    }

    @Test
    @DisplayName("RN-100 — envelope guarda status, corpo, headers e datas como texto ISO (replay idêntico)")
    void envelopeDaResposta() {
        String envelope = JsonFinanceiro.envelope(201, Map.of("id", 10));
        JsonNode lido = JsonFinanceiro.ler(envelope);

        assertEquals(201, lido.get("status").asInt());
        assertEquals(10, lido.get("corpo").get("id").asInt());
        assertTrue(lido.get("headers").isObject());
        assertEquals(0, lido.get("headers").size());
        assertFalse(JsonFinanceiro.ler(JsonFinanceiro.envelope(204, null)).get("corpo").isObject());
        assertTrue(JsonFinanceiro.ler(JsonFinanceiro.envelope(204, null)).get("corpo").isNull());
        assertEquals("null", JsonFinanceiro.canonico(null));

        String comHeaders = JsonFinanceiro.envelope(201,
            Map.of("data", java.time.LocalDate.of(2026, 11, 1),
                "criadoEm", java.time.Instant.parse("2026-11-29T15:04:05Z")),
            Map.of("Location", "/api/financas/contas/42"));
        JsonNode comHeadersLido = JsonFinanceiro.ler(comHeaders);
        assertEquals("2026-11-01", comHeadersLido.get("corpo").get("data").asString(),
            "LocalDate no envelope precisa sair como AAAA-MM-DD");
        assertEquals("2026-11-29T15:04:05Z", comHeadersLido.get("corpo").get("criadoEm").asString(),
            "Instant no envelope precisa sair como ISO-8601");
        assertEquals("/api/financas/contas/42", comHeadersLido.get("headers").get("Location").asString());
    }

    @Test
    @DisplayName("RN-100 — headers do envelope são restritos a token HTTP e sem CR/LF")
    void headersDoEnvelopeSaoValidados() {
        assertEquals(Map.of("Location", "/api/financas/contas/1"),
            JsonFinanceiro.cabecalhosValidos(Map.of("Location", "/api/financas/contas/1")));
        assertTrue(JsonFinanceiro.cabecalhosValidos(null).isEmpty());
        assertThrows(IllegalStateException.class,
            () -> JsonFinanceiro.cabecalhosValidos(Map.of("Location", "/x\r\nSet-Cookie: a=b")));
        assertThrows(IllegalStateException.class,
            () -> JsonFinanceiro.cabecalhosValidos(Map.of("Nome Inválido", "/x")));
        assertThrows(IllegalStateException.class,
            () -> JsonFinanceiro.cabecalhosValidos(Map.of("Location", "x".repeat(1025))));
    }
}
