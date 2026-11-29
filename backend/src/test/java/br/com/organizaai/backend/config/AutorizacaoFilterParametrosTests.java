package br.com.organizaai.backend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A2/RF-13 — leitura do parâmetro legado {@code usuarioId} sem {@code getParameter}.
 *
 * <p>O {@code AutorizacaoFilter} não pode tocar em {@code getParameter}: em PUT/PATCH de formulário o container
 * leria/copiaria o corpo antes do 401. A leitura manual da query string precisa continuar barrando a
 * impersonação, inclusive com %-encoding, {@code +} e parâmetros repetidos (o container devolve o primeiro).</p>
 */
class AutorizacaoFilterParametrosTests {

    @Test
    @DisplayName("A2 — lê o primeiro usuarioId da query string")
    void leOPrimeiroUsuarioId() {
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=7"));
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("a=1&usuarioId=7&b=2"));
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=7&usuarioId=8"),
            "getParameter também devolve a primeira ocorrência");
        assertEquals("", AutorizacaoFilter.usuarioIdDaQuery("usuarioId="));
        assertEquals("", AutorizacaoFilter.usuarioIdDaQuery("usuarioId"));
    }

    @Test
    @DisplayName("A2 — %-encoding e '+' são decodificados como no container (não burlam a comparação)")
    void decodificaComoOContainer() {
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("%75suarioId=%37"));
        assertEquals("1 2", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=1+2"));
        assertEquals("1&x=2", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=1%26x%3D2"));
    }

    @Test
    @DisplayName("A2 — ausência de usuarioId não é impersonação")
    void semUsuarioId() {
        assertNull(AutorizacaoFilter.usuarioIdDaQuery(null));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery(""));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("outro=7"));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("usuarioIdOutro=7"));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("xusuarioId=7"));
    }

    @Test
    @DisplayName("A2 — %-encoding inválido devolve o texto bruto (fail closed: não casa com o id)")
    void encodingInvalidoFalhaFechado() {
        assertEquals("%zz", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=%zz"));
    }
}
