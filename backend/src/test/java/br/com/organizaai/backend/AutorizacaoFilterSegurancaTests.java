package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.filter.FormContentFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regressão do bypass de path no {@code AutorizacaoFilter} (F0-T02 / hotfix 3.3.1).
 *
 * <p>O filtro precisa enxergar o mesmo path que o Spring MVC. Paths com %-encoding,
 * {@code ;matrix}, {@code //}, {@code /./} ou {@code /../} devem falhar fechado
 * (400/401) antes de qualquer controller; as rotas públicas normais continuam funcionando.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:filtro_seguranca;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class AutorizacaoFilterSegurancaTests {

    @Value("${local.server.port}")
    int port;

    @Autowired
    ApplicationContext contexto;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Conta(long id, String token) {
    }

    record Resultado(int status, JsonNode body, String corpo, java.net.http.HttpHeaders headers) {
        String header(String nome) {
            return headers.firstValue(nome).orElse(null);
        }
    }

    private Resultado call(String method, String path, Object body, String token) throws Exception {
        return raw(method, "/api" + path, body, token);
    }

    private Resultado raw(String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body instanceof String texto ? texto
                : json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response.body(), response.headers());
    }

    /** Escrita com {@code application/x-www-form-urlencoded} (o vetor do IDOR por `usuarioId` no corpo). */
    private Resultado form(String method, String path, String corpo, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/x-www-form-urlencoded");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var response = client.send(builder.method(method, HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response.body(), response.headers());
    }

    private Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Segurança", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status, "cadastro público deve continuar funcionando");
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status, "login público deve continuar funcionando");
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    private void assertBloqueado(Resultado resultado, String contexto) {
        assertTrue(resultado.status == 400 || resultado.status == 401,
            contexto + " deveria falhar fechado (400/401), veio " + resultado.status);
    }

    @Test
    @DisplayName("Segurança — %-encoding no path não burla o filtro")
    void percentEncodingNaoBurla() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "/ap%69/tarefas?usuarioId=" + conta.id, null, null),
            "/ap%69/tarefas sem token");
    }

    @Test
    @DisplayName("Segurança — ;matrix no path não burla o filtro")
    void matrixNaoBurla() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "/api;x/tarefas?usuarioId=" + conta.id, null, null),
            "/api;x/tarefas sem token");
    }

    @Test
    @DisplayName("Segurança — // e segmentos . não burlam o filtro")
    void barrasEPontosNaoBurlam() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "//api/tarefas?usuarioId=" + conta.id, null, null),
            "//api/tarefas");
        assertBloqueado(raw("GET", "/api/./tarefas?usuarioId=" + conta.id, null, null),
            "/api/./tarefas");
        assertBloqueado(raw("GET", "/api/../api/tarefas?usuarioId=" + conta.id, null, null),
            "/api/../api/tarefas");
    }

    @Test
    @DisplayName("Segurança — admin codificado e admin normal com USER → 400/403")
    void adminNaoEscala() throws Exception {
        var conta = conta();
        var codificado = raw("GET", "/api/%61dmin/usuarios", null, conta.token);
        assertTrue(codificado.status == 400 || codificado.status == 403,
            "admin com %-encoding veio " + codificado.status);
        var normal = raw("GET", "/api/admin/usuarios", null, conta.token);
        assertEquals(403, normal.status, "USER não pode acessar o admin");
    }

    @Test
    @DisplayName("A2 — o FormContentFilter do Spring está desligado (a API não usa formulários)")
    void formContentFilterDesligado() {
        assertTrue(contexto.getBeansOfType(FormContentFilter.class).isEmpty(),
            "spring.mvc.formcontent.filter.enabled=false precisa remover o filtro que lê o corpo de formulário");
    }

    @Test
    @DisplayName("A2 — PUT/PATCH de formulário sem token responde 401 sem drenar o corpo declarado")
    void formSemTokenNaoDrenaOCorpo() throws Exception {
        for (String metodo : List.of("PUT", "PATCH")) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("localhost", port), 5_000);
                // Se o servidor ler o corpo (FormContentFilter/getParameter), a leitura do status estoura o
                // timeout: o corpo declarado abaixo nunca é enviado. A resposta imediata prova que não leu.
                socket.setSoTimeout(5_000);
                OutputStream saida = socket.getOutputStream();
                String cabecalho = metodo + " /api/tarefas?usuarioId=1 HTTP/1.1\r\n"
                    + "Host: localhost:" + port + "\r\n"
                    + "Content-Type: application/x-www-form-urlencoded\r\n"
                    + "Content-Length: 70000\r\n"
                    + "Connection: close\r\n\r\n";
                saida.write(cabecalho.getBytes(StandardCharsets.ISO_8859_1));
                saida.flush();
                String status = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.ISO_8859_1)).readLine();
                assertNotNull(status, metodo + " de formulário sem token ficou sem resposta (corpo drenado?)");
                assertTrue(status.contains(" 401 "),
                    metodo + " de formulário sem token deveria ser 401 antes do corpo: " + status);
            }
        }
    }

    @Test
    @DisplayName("A2/IDOR — mídia não JSON em escrita é 415 depois do 401 e antes de qualquer rota")
    void escritaComFormularioEh415() throws Exception {
        var conta = conta();
        String corpo = "usuarioId=" + conta.id;

        var semToken = form("POST", "/api/tarefas?usuarioId=" + conta.id, corpo, null);
        assertEquals(401, semToken.status, "sem token o 401 continua primeiro, sem ler o corpo");

        for (String path : List.of("/api/tarefas?usuarioId=" + conta.id, "/api/nao-existe")) {
            var resultado = form("POST", path, corpo, conta.token);
            assertEquals(415, resultado.status, path + ": formulário em escrita é 415");
            assertEquals("MIDIA_NAO_SUPORTADA", resultado.body.get("code").asString(), path);
            assertEquals("Envie o conteúdo como application/json.", resultado.body.get("message").asString(), path);
            assertEquals("application/json", resultado.header("Accept"), path);
            assertEquals(path.contains("?") ? path.substring(0, path.indexOf('?')) : path,
                resultado.body.get("instance").asString(), path);
        }
        // A regra é do método/mídia, não da rota: não há enumeração nem efeito colateral.
        assertEquals(0, call("GET", "/tarefas?usuarioId=" + conta.id, null, conta.token).body.size(),
            "a escrita recusada não criou tarefa");
    }

    @Test
    @DisplayName("A2 — usuarioId %-codificado continua recusando impersonação")
    void impersonacaoCodificadaContinuaRecusada() throws Exception {
        var a = conta();
        var b = conta();
        var resultado = raw("GET", "/api/tarefas?%75suarioId=" + a.id, null, b.token);
        assertEquals(403, resultado.status, "a query decodificada não pode burlar a checagem de usuário");
    }
}
