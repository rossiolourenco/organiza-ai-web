package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * F0-T07 — formato do {@code Idempotency-Key} (RN-100).
 */
class ChaveIdempotenciaTests {

    @Test
    @DisplayName("RN-100 — UUID do cliente e chaves de 8 a 80 caracteres são aceitas sem normalização")
    void aceitaFormatoValido() {
        String uuid = UUID.randomUUID().toString();
        assertEquals(uuid, ChaveIdempotencia.de(uuid).valor());
        assertEquals("abcdefgh", ChaveIdempotencia.de("abcdefgh").valor());
        assertEquals("a".repeat(80), ChaveIdempotencia.de("a".repeat(80)).valor());
        assertEquals("a.b_c:d-9", ChaveIdempotencia.de("a.b_c:d-9").valor());
        assertEquals(ChaveIdempotencia.de(uuid), ChaveIdempotencia.de(uuid));
        assertNotEquals(ChaveIdempotencia.de(uuid), ChaveIdempotencia.de(UUID.randomUUID().toString()));
    }

    @Test
    @DisplayName("RN-100 — ausente, vazia, curta, longa ou com caractere proibido é erro de domínio")
    void recusaFormatoInvalido() {
        for (String invalida : new String[] {null, "", "   ", "a".repeat(7), "a".repeat(81),
            "chave com espaço", "chave/com/barra", "chave#hash", "chave%20", "chave\nquebra",
            "ação-acentuada", "chave+mais"}) {
            String caso = invalida == null ? "null" : "'" + invalida + "'";
            ChaveIdempotenciaInvalidaException erro = assertThrows(
                ChaveIdempotenciaInvalidaException.class, () -> ChaveIdempotencia.de(invalida), caso);
            assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", erro.codigo(), caso);
            assertEquals(400, erro.status(), caso);
        }
    }
}
