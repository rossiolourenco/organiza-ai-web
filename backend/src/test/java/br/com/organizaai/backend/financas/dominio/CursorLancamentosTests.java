package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T06 — cursor opaco da consulta de lançamentos (RF-032).
 *
 * <p>O cursor é {@code base64url("data:id")}; um texto inválido precisa virar 400 {@code VALOR_INVALIDO} com o
 * campo {@code cursor}, nunca uma consulta ampla. Os limites do calendário (0001/9999) e do {@code long} são
 * cobertos, além do round-trip que a paginação usa.</p>
 */
class CursorLancamentosTests {

    @Test
    @DisplayName("RF-032/CA1 — codificar e decodificar preserva data e id (inclusive os limites)")
    void roundTrip() {
        CursorLancamentos primeiro = CursorLancamentos.decodificar(
            CursorLancamentos.codificar(LocalDate.of(2026, 11, 30), 71));
        assertEquals(LocalDate.of(2026, 11, 30), primeiro.data());
        assertEquals(71, primeiro.id());

        CursorLancamentos minimo = CursorLancamentos.decodificar(
            CursorLancamentos.codificar(LocalDate.of(1, 1, 1), 1));
        assertEquals(LocalDate.of(1, 1, 1), minimo.data());
        assertEquals(1, minimo.id());

        CursorLancamentos maximo = CursorLancamentos.decodificar(
            CursorLancamentos.codificar(LocalDate.of(9999, 12, 31), Long.MAX_VALUE));
        assertEquals(LocalDate.of(9999, 12, 31), maximo.data());
        assertEquals(Long.MAX_VALUE, maximo.id());
    }

    @Test
    @DisplayName("RF-032 — o texto é base64url sem padding e não expõe a data em claro")
    void formatoOpaco() {
        String cursor = CursorLancamentos.codificar(LocalDate.of(2026, 11, 30), 71);

        assertTrue(cursor.matches("^[A-Za-z0-9_-]+$"), cursor);
        assertEquals(-1, cursor.indexOf('='), "sem padding");
        assertTrue(!cursor.contains("2026"), "data não aparece em claro: " + cursor);
    }

    @Test
    @DisplayName("RF-032/CA3 — cursor nulo, vazio, lixo, sem separador, data/id inválidos → VALOR_INVALIDO")
    void cursorInvalido() {
        for (String invalido : new String[] {null, "", "   ", "!!!", "bmFvLXRlbS1kb2lz",
            "MjAyNi0xMS0zMDphYmM=", "MjAyNi0xMS0zMDow", "MTIz", "OTk5OS0xMi0zMTow"}) {
            ValorInvalidoException erro = assertThrows(ValorInvalidoException.class,
                () -> CursorLancamentos.decodificar(invalido), "cursor deveria ser inválido: " + invalido);
            assertEquals("VALOR_INVALIDO", erro.codigo());
            assertEquals(400, erro.status());
            assertEquals("cursor", erro.campos().getFirst().campo());
        }
    }

    @Test
    @DisplayName("RF-032/CA3 — cursor acima do teto é recusado antes do decode")
    void cursorLongoDemais() {
        String enorme = "A".repeat(81);
        ValorInvalidoException erro = assertThrows(ValorInvalidoException.class,
            () -> CursorLancamentos.decodificar(enorme));
        assertEquals("cursor", erro.campos().getFirst().campo());
    }

    @Test
    @DisplayName("RF-032/CA3 — data fora do calendário 0001–9999 é recusada mesmo com o formato correto")
    void dataForaDoCalendario() {
        for (String bruto : List.of("0000-01-01:1", "10000-01-01:1", "2026-13-01:1")) {
            String cursor = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bruto.getBytes(StandardCharsets.UTF_8));
            ValorInvalidoException erro = assertThrows(ValorInvalidoException.class,
                () -> CursorLancamentos.decodificar(cursor), bruto);
            assertEquals("cursor", erro.campos().getFirst().campo());
        }
    }
}
