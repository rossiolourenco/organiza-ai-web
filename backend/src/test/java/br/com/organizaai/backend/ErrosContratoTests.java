package br.com.organizaai.backend;

import br.com.organizaai.testes.ErrosTesteController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:erros_contrato;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
@Import(ErrosTesteController.class)
@ExtendWith(OutputCaptureExtension.class)
class ErrosContratoTests {

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcTemplate jdbc;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
        String header(String nome) {
            return response.headers().firstValue(nome).orElse(null);
        }
    }

    record Conta(long id, String email, String token) {
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, Map.of());
    }

    Resultado call(String method, String path, Object body, String token, Map<String, String> headers)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path));
        boolean temContentType = headers.keySet().stream().anyMatch(h -> h.equalsIgnoreCase("Content-Type"));
        if (!temContentType) {
            builder.header("Content-Type", "application/json");
        }
        headers.forEach(builder::header);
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
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Erros", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), email, login.body.get("token").asString());
    }

    void assertProblemDetails(Resultado resultado, int statusEsperado, String codeEsperado) {
        assertEquals(statusEsperado, resultado.status);
        assertNotNull(resultado.body, "corpo do erro");
        String contentType = resultado.header("Content-Type");
        assertNotNull(contentType, "Content-Type");
        assertTrue(contentType.startsWith("application/problem+json"), contentType);
        assertEquals(statusEsperado, resultado.body.get("status").asInt());
        assertEquals(codeEsperado, resultado.body.get("code").asString());
        String message = resultado.body.get("message").asString();
        assertFalse(message.isBlank());
        assertEquals(message, resultado.body.get("detail").asString());
        assertFalse(resultado.body.get("type").asString().isBlank());
        assertFalse(resultado.body.get("title").asString().isBlank());
        assertFalse(resultado.body.get("instance").asString().isBlank());
    }

    @Test
    void validacaoRetornaProblemDetailsComErrorsPorCampo() throws Exception {
        var conta = conta();
        var resultado = call("PUT", "/usuarios/perfil", Map.of("nome", ""), conta.token);
        assertProblemDetails(resultado, 400, "DADOS_INVALIDOS");
        assertEquals("Confira os campos informados.", resultado.body.get("message").asString());

        JsonNode errors = resultado.body.get("errors");
        assertNotNull(errors);
        assertEquals(2, errors.size());
        List<String> mensagens = new ArrayList<>();
        for (JsonNode erro : errors) {
            assertEquals("nome", erro.get("campo").asString());
            mensagens.add(erro.get("mensagem").asString());
        }
        assertTrue(mensagens.contains("Informe seu nome."));
        assertTrue(mensagens.contains("O nome deve ter entre 2 e 100 caracteres."));
        List<String> ordenadas = new ArrayList<>(mensagens);
        ordenadas.sort(String::compareTo);
        assertEquals(ordenadas, mensagens);
    }

    @Test
    void validacaoDeParametroDoMetodoRetornaProblemDetails() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/teste-erros/parametro?valor=0", null, conta.token);
        assertProblemDetails(resultado, 400, "DADOS_INVALIDOS");
        assertEquals("Confira os campos informados.", resultado.body.get("message").asString());

        JsonNode errors = resultado.body.get("errors");
        assertNotNull(errors);
        assertEquals(1, errors.size());
        assertEquals("valor", errors.get(0).get("campo").asString());
        String mensagem = errors.get(0).get("mensagem").asString();
        assertFalse(mensagem.isBlank());
        assertFalse(mensagem.toLowerCase().contains("must"), mensagem);
    }

    @Test
    void loginRetornaProblemDetailsComTextosAtuais() throws Exception {
        var conta = conta();
        var senhaErrada = call("POST", "/usuarios/login",
            Map.of("email", conta.email, "senha", "errada"), null);
        assertProblemDetails(senhaErrada, 401, "CREDENCIAIS_INVALIDAS");
        assertEquals("E-mail ou senha incorretos.", senhaErrada.body.get("message").asString());

        jdbc.update("update usuarios set status = 'BLOQUEADO', bloqueado_ate = null where id = ?", conta.id);
        var bloqueada = call("POST", "/usuarios/login",
            Map.of("email", conta.email, "senha", "Senha-atual-2026"), null);
        assertProblemDetails(bloqueada, 403, "CONTA_INDISPONIVEL");
        assertEquals("Conta indisponível. Procure um administrador.",
            bloqueada.body.get("message").asString());

        String email = UUID.randomUUID() + "@demo.invalid";
        Resultado limite = null;
        for (int i = 0; i < 6; i++) {
            limite = call("POST", "/usuarios/login",
                Map.of("email", email, "senha", "errada"), null);
        }
        assertNotNull(limite);
        assertProblemDetails(limite, 429, "MUITAS_TENTATIVAS");
        assertEquals("Muitas tentativas. Aguarde alguns minutos e tente novamente.",
            limite.body.get("message").asString());
    }

    @Test
    void filtroRetornaProblemDetailsParaAutenticacaoEPermissao() throws Exception {
        var semToken = call("GET", "/tarefas", null, null);
        assertProblemDetails(semToken, 401, "NAO_AUTENTICADO");
        assertEquals("Sessão expirada. Entre novamente.", semToken.body.get("message").asString());

        var a = conta();
        var b = conta();
        var outroUsuario = call("GET", "/tarefas?usuarioId=" + b.id, null, a.token);
        assertProblemDetails(outroUsuario, 403, "SEM_PERMISSAO");
        assertEquals("Acesso não permitido.", outroUsuario.body.get("message").asString());

        var admin = call("GET", "/admin/usuarios", null, a.token);
        assertProblemDetails(admin, 403, "SEM_PERMISSAO");
        assertEquals("Acesso administrativo não permitido.", admin.body.get("message").asString());

        jdbc.update("update usuarios set status = 'BLOQUEADO', bloqueado_ate = null where id = ?", b.id);
        var bloqueado = call("GET", "/tarefas?usuarioId=" + b.id, null, b.token);
        assertProblemDetails(bloqueado, 403, "CONTA_INDISPONIVEL");
        assertEquals("Conta indisponível. Procure um administrador.",
            bloqueado.body.get("message").asString());
    }

    @Test
    void rotaMetodoEMidiaRetornamProblemDetails() throws Exception {
        var conta = conta();
        var naoExiste = call("GET", "/nao-existe", null, conta.token);
        assertProblemDetails(naoExiste, 404, "NAO_ENCONTRADO");
        assertEquals("Recurso não encontrado.", naoExiste.body.get("message").asString());

        var metodo = call("DELETE", "/usuarios/perfil", null, conta.token);
        assertProblemDetails(metodo, 405, "METODO_NAO_PERMITIDO");
        assertEquals("Método não permitido para esta rota.", metodo.body.get("message").asString());
        String allow = metodo.header("Allow");
        assertNotNull(allow, "405 deve trazer Allow");
        assertTrue(allow.contains("PUT"), allow);

        var midia = call("POST", "/tarefas?usuarioId=" + conta.id, "texto", conta.token,
            Map.of("Content-Type", "text/plain"));
        assertProblemDetails(midia, 415, "MIDIA_NAO_SUPORTADA");
        assertEquals("Envie o conteúdo como application/json.", midia.body.get("message").asString());
        assertNotNull(midia.header("Accept"), "415 deve trazer Accept");
    }

    @Test
    void conflitoDeTarefasMantemTextoEStatus() throws Exception {
        var conta = conta();
        var tarefa = call("POST", "/tarefas?usuarioId=" + conta.id,
            Map.of("titulo", "Plano", "prioridade", "MEDIA", "status", "PENDENTE"), conta.token);
        assertEquals(200, tarefa.status);
        long tarefaId = tarefa.body.get("id").asLong();

        var salvar = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 30)),
            "versao", 0), conta.token);
        assertEquals(200, salvar.status);

        var conflito = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 45)),
            "versao", 0), conta.token);
        assertProblemDetails(conflito, 409, "CONFLITO");
        assertEquals("O plano foi alterado em outro dispositivo. Recarregue e tente novamente.",
            conflito.body.get("message").asString());
    }

    @Test
    void erroDominioTemPrecedenciaETituloPropio() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/teste-erros/dominio", null, conta.token);
        assertProblemDetails(resultado, 422, "TRANSFERENCIA_MESMA_CONTA");
        assertEquals("Contas iguais", resultado.body.get("title").asString());
        assertEquals("Escolha contas diferentes para a transferência.",
            resultado.body.get("message").asString());

        JsonNode errors = resultado.body.get("errors");
        assertNotNull(errors);
        assertEquals(1, errors.size());
        assertEquals("contaDestinoId", errors.get(0).get("campo").asString());
        assertEquals("Escolha contas diferentes", errors.get(0).get("mensagem").asString());
    }

    @Test
    void erroDominioComStatusInvalidoFalhaFechado() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/teste-erros/dominio-invalido", null, conta.token);
        assertProblemDetails(resultado, 500, "ERRO_INTERNO");
        assertEquals("Erro interno. Tente novamente mais tarde.",
            resultado.body.get("message").asString());
        assertFalse(resultado.body.toString().contains("não deve vazar"));
        assertDoesNotThrow(() -> UUID.fromString(resultado.body.get("correlationId").asString()));
    }

    @Test
    void instanceNaoEcoaQueryString() throws Exception {
        var conta = conta();
        var resultado = call("PUT", "/usuarios/perfil?usuarioId=" + conta.id,
            Map.of("nome", ""), conta.token);
        assertProblemDetails(resultado, 400, "DADOS_INVALIDOS");
        assertEquals("/api/usuarios/perfil", resultado.body.get("instance").asString());
        assertFalse(resultado.body.get("instance").asString().contains("usuarioId"));
    }

    @Test
    void erroInternoNaoVazaDetalheEIncluiCorrelacao(CapturedOutput output) throws Exception {
        var conta = conta();
        String correlacao = UUID.randomUUID().toString();
        var resultado = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", correlacao));

        assertProblemDetails(resultado, 500, "ERRO_INTERNO");
        assertEquals("Erro interno. Tente novamente mais tarde.", resultado.body.get("message").asString());
        assertEquals(correlacao, resultado.body.get("correlationId").asString());
        String corpo = resultado.body.toString();
        assertFalse(corpo.contains("segredo interno"));
        assertFalse(corpo.contains("RuntimeException"));
        assertTrue(output.getOut().contains(correlacao), "log deve conter a correlação");
    }

    @Test
    void correlationIdInvalidoEhIgnorado() throws Exception {
        var conta = conta();
        var invalido = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", "abc"));
        assertProblemDetails(invalido, 500, "ERRO_INTERNO");
        String gerado = invalido.body.get("correlationId").asString();
        assertNotEquals("abc", gerado);
        assertDoesNotThrow(() -> UUID.fromString(gerado));

        String longo = "a".repeat(37);
        var extenso = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", longo));
        assertProblemDetails(extenso, 500, "ERRO_INTERNO");
        String outro = extenso.body.get("correlationId").asString();
        assertNotEquals(longo, outro);
        assertDoesNotThrow(() -> UUID.fromString(outro));
    }

    @Test
    void limiteDeItensMensagensEmPortuguesEAceitamJson() throws Exception {
        var conta = conta();

        List<Map<String, Object>> cem = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            cem.add(Map.of("tarefaId", 1, "ordem", 0, "minutosEstimados", 30));
        }
        var grande = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id,
            Map.of("data", "2026-11-20", "itens", cem, "versao", 0), conta.token);
        assertProblemDetails(grande, 400, "DADOS_INVALIDOS");
        assertTrue(temCampo(grande.body, "itens"));

        List<Map<String, Object>> dez = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            dez.add(Map.of("tarefaId", 0, "ordem", 0, "minutosEstimados", 30));
        }
        var dezErros = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id,
            Map.of("data", "2026-11-20", "itens", dez, "versao", 0), conta.token);
        assertProblemDetails(dezErros, 400, "DADOS_INVALIDOS");
        assertEquals(10, dezErros.body.get("errors").size());
        for (JsonNode erro : dezErros.body.get("errors")) {
            assertFalse(erro.get("mensagem").asString().toLowerCase().contains("must"));
        }

        var accept = call("GET", "/nao-existe", null, conta.token, Map.of("Accept", "application/json"));
        assertProblemDetails(accept, 404, "NAO_ENCONTRADO");
        var acceptStar = call("GET", "/nao-existe", null, conta.token, Map.of("Accept", "*/*"));
        assertProblemDetails(acceptStar, 404, "NAO_ENCONTRADO");

        String grandeJson = "{\"titulo\":\"" + "x".repeat(1024 * 1024)
            + "\",\"prioridade\":\"MEDIA\",\"status\":\"PENDENTE\"}";
        var corpoGrande = call("POST", "/tarefas?usuarioId=" + conta.id, grandeJson, conta.token);
        assertNotEquals(500, corpoGrande.status);
    }

    private boolean temCampo(JsonNode body, String campo) {
        JsonNode errors = body.get("errors");
        if (errors == null) {
            return false;
        }
        for (JsonNode erro : errors) {
            if (campo.equals(erro.get("campo").asString())) {
                return true;
            }
        }
        return false;
    }
}
