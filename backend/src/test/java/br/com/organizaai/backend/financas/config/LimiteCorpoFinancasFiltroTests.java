package br.com.organizaai.backend.financas.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/R6/D1 — unidade do {@link LimiteCorpoFinancasFiltro} (corpo sem {@code Content-Length}).
 *
 * <p>Cobre a fronteira exata do limite (65 536 bytes aceito, 65 537 recusado) sem depender de o cliente HTTP
 * decidir enviar {@code Transfer-Encoding: chunked}: o pedido é montado com tamanho declarado {@code -1}, que é
 * o mesmo estado que o container entrega num chunked. Também prova que o 413 consome <b>uma</b> escrita da cota
 * (o interceptor não roda depois) e que, com a cota esgotada, a resposta é 429 com {@code Retry-After}.</p>
 */
class LimiteCorpoFinancasFiltroTests {

    private static final int LIMITE = LimiteCorpoFinancasInterceptor.LIMITE_BYTES;

    private static final String ROTA = "/api/financas/lancamentos";

    private final JsonMapper json = JsonMapper.builder().build();

    private final AtomicLong relogio = new AtomicLong();

    @Test
    @DisplayName("R6/D1 — 65 536 bytes sem Content-Length passam e o wrapper entrega o corpo completo")
    void limiteExatoEhAceito() throws Exception {
        byte[] corpo = new byte[LIMITE];
        MockHttpServletResponse response = new MockHttpServletResponse();
        Cadeia cadeia = new Cadeia();

        filtro(2).doFilter(semTamanho(requisicao(ROTA, corpo)), response, cadeia);

        assertTrue(cadeia.chamada, "no limite o MVC recebe a requisição");
        assertEquals(LIMITE, cadeia.bytesLidos, "o corpo é entregue inteiro ao MVC");
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("R6/D1 — 65 537 bytes sem Content-Length é 413 CORPO_MUITO_GRANDE e não chega ao MVC")
    void umByteAcimaEh413() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Cadeia cadeia = new Cadeia();

        filtro(2).doFilter(semTamanho(requisicao(ROTA, new byte[LIMITE + 1])), response, cadeia);

        assertFalse(cadeia.chamada, "o corpo recusado não chega ao controller");
        assertEquals(413, response.getStatus());
        String problema = new String(response.getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(problema.contains("\"code\":\"" + LimiteCorpoFinancasInterceptor.CODIGO + "\""), problema);
        assertTrue(problema.contains("\"title\":\"Corpo muito grande\""), problema);
    }

    @Test
    @DisplayName("R6/D1 — com Content-Length declarado o filtro não age (o interceptor decide)")
    void tamanhoDeclaradoNaoEhFiltrado() throws Exception {
        MockHttpServletRequest request = requisicao(ROTA, new byte[LIMITE + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        Cadeia cadeia = new Cadeia();

        filtro(2).doFilter(request, response, cadeia);

        assertTrue(cadeia.chamada);
        assertEquals(LIMITE + 1, cadeia.bytesLidos, "corpo declarado segue para o interceptor");
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("R6/D1 — fora de rota financeira ou com a flag desligada o filtro não age")
    void foraDoModuloNaoLimita() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Cadeia cadeia = new Cadeia();
        filtro(2).doFilter(semTamanho(requisicao("/api/tarefas", new byte[LIMITE + 1])), response, cadeia);
        assertTrue(cadeia.chamada, "Tarefas não é afetada");

        Cadeia desligadoCadeia = new Cadeia();
        MockHttpServletResponse desligadoResponse = new MockHttpServletResponse();
        filtro(true, 2).doFilter(semTamanho(requisicao(ROTA, new byte[LIMITE + 1])),
            desligadoResponse, desligadoCadeia);
        assertTrue(desligadoCadeia.chamada, "flag desligada mantém o 404 do guard, sem drenar");
    }

    @Test
    @DisplayName("A3 — o 413 consome uma única escrita e, com a cota esgotada, a resposta é 429 com Retry-After")
    void cotaEsgotadaResponde429() throws Exception {
        LimiteEscritasFinancas limite = new LimiteEscritasFinancas(2, relogio::get);
        LimiteCorpoFinancasFiltro filtro = new LimiteCorpoFinancasFiltro(
            new FinancasDesligado(new FeatureFlagFinancas("true"), json),
            new LimiteCorpoFinancasInterceptor(json), limite);

        MockHttpServletResponse primeiro = new MockHttpServletResponse();
        filtro.doFilter(marcado(semTamanho(requisicao(ROTA, new byte[LIMITE + 1]))), primeiro, new Cadeia());
        assertEquals(413, primeiro.getStatus());
        assertTrue(limite.registrar(1L).permitido(),
            "o 413 consumiu exatamente uma escrita (o dono ainda tem a segunda)");

        MockHttpServletResponse segundo = new MockHttpServletResponse();
        Cadeia cadeia = new Cadeia();
        filtro.doFilter(marcado(semTamanho(requisicao(ROTA, new byte[LIMITE + 1]))), segundo, cadeia);
        assertEquals(429, segundo.getStatus(), "cota esgotada não vira 413 de graça");
        String problema = new String(segundo.getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(problema.contains("\"code\":\"MUITAS_REQUISICOES\""), problema);
        assertFalse(segundo.getHeader("Retry-After") == null || segundo.getHeader("Retry-After").isBlank(),
            "429 com Retry-After");
        assertFalse(cadeia.chamada, "o 429 também não chega ao MVC");
    }

    // ---------------------------------------------------------------- apoio

    private LimiteCorpoFinancasFiltro filtro(int escritasPorMinuto) {
        return filtro(false, escritasPorMinuto);
    }

    private LimiteCorpoFinancasFiltro filtro(boolean desligado, int escritasPorMinuto) {
        FinancasDesligado modulo = new FinancasDesligado(
            new FeatureFlagFinancas(desligado ? "false" : "true"), json);
        return new LimiteCorpoFinancasFiltro(modulo, new LimiteCorpoFinancasInterceptor(json),
            new LimiteEscritasFinancas(escritasPorMinuto, relogio::get));
    }

    private static MockHttpServletRequest requisicao(String rota, byte[] corpo) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", rota);
        request.setContentType("application/json");
        request.setContent(corpo);
        return request;
    }

    /** Mesmo estado que o container entrega em {@code Transfer-Encoding: chunked}: tamanho desconhecido. */
    private static HttpServletRequest semTamanho(HttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public int getContentLength() {
                return -1;
            }

            @Override
            public long getContentLengthLong() {
                return -1L;
            }
        };
    }

    /** O filtro só consome cota com identidade na requisição (o {@code AutorizacaoFilter} já autenticou). */
    private static HttpServletRequest marcado(HttpServletRequest request) {
        request.setAttribute("usuarioAutenticado", 1L);
        return request;
    }

    /** Cadeia que registra se foi chamada e quantos bytes o MVC conseguiria ler. */
    private static final class Cadeia implements FilterChain {

        private boolean chamada;
        private int bytesLidos;

        @Override
        public void doFilter(ServletRequest request, ServletResponse response)
            throws IOException, ServletException {
            chamada = true;
            if (request instanceof HttpServletRequest http) {
                byte[] buffer = new byte[8192];
                int total = 0;
                int lido;
                try (InputStream entrada = http.getInputStream()) {
                    while ((lido = entrada.read(buffer)) >= 0) {
                        total += lido;
                    }
                }
                bytesLidos = total;
            }
        }
    }
}
