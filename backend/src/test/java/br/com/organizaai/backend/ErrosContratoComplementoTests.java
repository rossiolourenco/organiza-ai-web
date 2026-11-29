package br.com.organizaai.backend;

import br.com.organizaai.testes.ErrosTesteController;
import org.junit.jupiter.api.DisplayName;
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
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Complemento dos testes de contrato da F0-T02 (Problem Details, ADR-0007).
 *
 * <p>Cobre os critérios de aceite e as regras de contrato (RC) que a suíte original
 * {@link ErrosContratoTests} não exercita: títulos e {@code type} exatos, {@code errors[]}
 * aninhado/global, erros de requisição malformada, mensagens legadas de
 * {@code IllegalArgumentException}, {@code ResponseStatusException} 4xx/5xx, correlação no log
 * e isolamento entre usuários.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:erros_contrato;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
@Import(ErrosTesteController.class)
@ExtendWith(OutputCaptureExtension.class)
class ErrosContratoComplementoTests {

    private static final String BASE_TYPE = "https://organizaai.evox.net.br/erros/";
    private static final Pattern CODIGO = Pattern.compile("^[A-Z][A-Z0-9_]*$");

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcTemplate jdbc;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Resultado(int status, JsonNode body, String corpo, HttpResponse<String> response) {
        String header(String nome) {
            return response.headers().firstValue(nome).orElse(null);
        }
    }

    record Conta(long id, String email, String token) {
    }

    private Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, Map.of());
    }

    private Resultado call(String method, String path, Object body, String token,
                           Map<String, String> headers) throws Exception {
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
            response.body(), response);
    }

    private Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Complemento", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), email, login.body.get("token").asString());
    }

    private static String kebab(String codigo) {
        return codigo.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** Invariantes das RC-01, RC-02, RC-03, RC-04 e RC-08 para uma resposta de erro. */
    private void assertContrato(Resultado resultado, int status, String codigo, String titulo,
                                String instance) {
        assertEquals(status, resultado.status);
        assertNotNull(resultado.body, "corpo do erro");
        String contentType = resultado.header("Content-Type");
        assertNotNull(contentType, "Content-Type ausente");
        assertTrue(contentType.startsWith("application/problem+json"), contentType);

        assertEquals(status, resultado.body.get("status").asInt());
        assertTrue(CODIGO.matcher(codigo).matches(), "RC-02 code fora de UPPER_SNAKE_CASE: " + codigo);
        assertEquals(codigo, resultado.body.get("code").asString());
        assertFalse(resultado.body.get("code").asString().matches(".*[ÁÉÍÓÚÂÊÔÃÕÇáéíóúâêôãõç].*"));
        assertEquals(titulo, resultado.body.get("title").asString(), "RC-03 título");
        assertEquals(BASE_TYPE + kebab(codigo), resultado.body.get("type").asString(), "RC-04 type");

        JsonNode message = resultado.body.get("message");
        assertNotNull(message, "RC-01 message ausente");
        assertTrue(message.isString(), "RC-01 message deve ser string");
        assertFalse(message.asString().isBlank(), "RC-01 message vazia");
        assertEquals(message.asString(), resultado.body.get("detail").asString(), "RC-01 message=detail");

        assertNotNull(resultado.body.get("instance"), "RC-08 instance ausente");
        assertEquals(instance, resultado.body.get("instance").asString(), "RC-08 instance");
        assertFalse(resultado.body.get("instance").asString().contains("?"), "RC-08 instance com query");
    }

    /** BUG-01: 404 de recurso do núcleo também segue o Problem Details. */
    private void assert404(Resultado resultado, String instance) {
        assertContrato(resultado, 404, "NAO_ENCONTRADO", "Não encontrado", instance);
        assertEquals("Registro não encontrado. Atualize a lista.",
            resultado.body.get("message").asString());
        assertSemErrors(resultado);
    }

    private static List<JsonNode> errors(Resultado resultado) {
        JsonNode errors = resultado.body.get("errors");
        assertNotNull(errors, "errors[] ausente");
        List<JsonNode> lista = new ArrayList<>();
        errors.forEach(lista::add);
        return lista;
    }

    private static List<String> campos(Resultado resultado) {
        return errors(resultado).stream().map(e -> e.get("campo").asString()).toList();
    }

    private static void assertOrdenado(List<String> valores, String contexto) {
        List<String> ordenados = new ArrayList<>(valores);
        ordenados.sort(String::compareTo);
        assertEquals(ordenados, valores, contexto);
    }

    private void assertSemErrors(Resultado resultado) {
        assertFalse(resultado.body.has("errors"),
            "RC-06: errors[] só existe em validação e ErroDominio com campos");
    }

    private Resultado conflitoDePlanejamento(Conta conta) throws Exception {
        var tarefa = call("POST", "/tarefas?usuarioId=" + conta.id,
            Map.of("titulo", "Plano contratual", "prioridade", "MEDIA", "status", "PENDENTE"),
            conta.token);
        assertEquals(200, tarefa.status);
        long tarefaId = tarefa.body.get("id").asLong();
        var salvar = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 30)),
            "versao", 0), conta.token);
        assertEquals(200, salvar.status);
        return call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 45)),
            "versao", 0), conta.token);
    }

    private Resultado estourarLimiteDeLogin() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        Resultado resultado = null;
        for (int i = 0; i < 6; i++) {
            resultado = call("POST", "/usuarios/login",
                Map.of("email", email, "senha", "errada"), null);
        }
        return resultado;
    }

    @Test
    @DisplayName("RC-01/RC-02/RC-03/RC-04/RC-08 — 400/401/403/404/405/409/415/422/429/500 têm formato completo")
    void rc01Rc02Rc03Rc04ErrosLegadosTemFormatoCompleto() throws Exception {
        var a = conta();
        var b = conta();

        var validacao = call("PUT", "/usuarios/perfil", Map.of("nome", ""), a.token);
        assertContrato(validacao, 400, "DADOS_INVALIDOS", "Dados inválidos", "/api/usuarios/perfil");

        var semToken = call("GET", "/tarefas", null, null);
        assertContrato(semToken, 401, "NAO_AUTENTICADO", "Não autenticado", "/api/tarefas");

        var outroDono = call("GET", "/tarefas?usuarioId=" + b.id, null, a.token);
        assertContrato(outroDono, 403, "SEM_PERMISSAO", "Acesso negado", "/api/tarefas");

        jdbc.update("update usuarios set status = 'BLOQUEADO', bloqueado_ate = null where id = ?", b.id);
        var bloqueado = call("GET", "/tarefas", null, b.token);
        assertContrato(bloqueado, 403, "CONTA_INDISPONIVEL", "Conta indisponível", "/api/tarefas");

        var rota = call("GET", "/nao-existe", null, a.token);
        assertContrato(rota, 404, "NAO_ENCONTRADO", "Não encontrado", "/api/nao-existe");

        var metodo = call("DELETE", "/usuarios/perfil", null, a.token);
        assertContrato(metodo, 405, "METODO_NAO_PERMITIDO", "Método não permitido", "/api/usuarios/perfil");

        var midia = call("POST", "/tarefas?usuarioId=" + a.id, "texto", a.token,
            Map.of("Content-Type", "text/plain"));
        assertContrato(midia, 415, "MIDIA_NAO_SUPORTADA", "Mídia não suportada", "/api/tarefas");
        assertEquals("Envie o conteúdo como application/json.", midia.body.get("message").asString());

        var conflito = conflitoDePlanejamento(a);
        assertContrato(conflito, 409, "CONFLITO", "Conflito", "/api/produtividade/planejamento");
        assertEquals("O plano foi alterado em outro dispositivo. Recarregue e tente novamente.",
            conflito.body.get("message").asString());

        var dominio = call("GET", "/teste-erros/dominio", null, a.token);
        assertContrato(dominio, 422, "TRANSFERENCIA_MESMA_CONTA", "Contas iguais",
            "/api/teste-erros/dominio");

        var limite = estourarLimiteDeLogin();
        assertContrato(limite, 429, "MUITAS_TENTATIVAS", "Muitas tentativas", "/api/usuarios/login");
        assertEquals("Muitas tentativas. Aguarde alguns minutos e tente novamente.",
            limite.body.get("message").asString());

        var inesperado = call("GET", "/teste-erros/inesperado", null, a.token);
        assertContrato(inesperado, 500, "ERRO_INTERNO", "Erro interno", "/api/teste-erros/inesperado");
        assertEquals("Erro interno. Tente novamente mais tarde.",
            inesperado.body.get("message").asString());
        assertDoesNotThrow(() -> UUID.fromString(inesperado.body.get("correlationId").asString()));
    }

    @Test
    @DisplayName("RC-06 — errors[] só em 400 de validação e em ErroDominio com campos")
    void rc06ErrorsSoApareceEmValidacaoEDominioComCampos() throws Exception {
        var a = conta();
        var b = conta();

        assertSemErrors(call("GET", "/tarefas", null, null));
        assertSemErrors(call("GET", "/tarefas?usuarioId=" + b.id, null, a.token));
        assertSemErrors(call("GET", "/nao-existe", null, a.token));
        assertSemErrors(call("DELETE", "/usuarios/perfil", null, a.token));
        assertSemErrors(call("POST", "/tarefas?usuarioId=" + a.id, "texto", a.token,
            Map.of("Content-Type", "text/plain")));
        assertSemErrors(conflitoDePlanejamento(a));
        assertSemErrors(estourarLimiteDeLogin());
        assertSemErrors(call("GET", "/teste-erros/inesperado", null, a.token));

        var validacao = call("PUT", "/usuarios/perfil", Map.of("nome", ""), a.token);
        assertEquals(2, errors(validacao).size());

        var dominio = call("GET", "/teste-erros/dominio", null, a.token);
        assertEquals(1, errors(dominio).size());
        for (JsonNode erro : errors(dominio)) {
            assertEquals(2, erro.size(), "cada item é {campo, mensagem}");
            assertTrue(erro.has("campo"));
            assertTrue(erro.has("mensagem"));
        }
    }

    @Test
    @DisplayName("RC-06/RF-04 — campo aninhado, ordenação por campo e dois erros no mesmo campo")
    void rc06CamposAninhadosOrdenadosEDuplicadosNaoSeSobrescrevem() throws Exception {
        var conta = conta();

        var perfil = call("PUT", "/usuarios/perfil", Map.of("nome", ""), conta.token);
        List<JsonNode> doisNoMesmoCampo = errors(perfil);
        assertEquals(2, doisNoMesmoCampo.size(), "dois erros no mesmo campo não se sobrescrevem");
        assertEquals("nome", doisNoMesmoCampo.get(0).get("campo").asString());
        assertEquals("nome", doisNoMesmoCampo.get(1).get("campo").asString());
        List<String> mensagens = doisNoMesmoCampo.stream()
            .map(e -> e.get("mensagem").asString()).toList();
        assertTrue(mensagens.contains("Informe seu nome."));
        assertTrue(mensagens.contains("O nome deve ter entre 2 e 100 caracteres."));
        assertOrdenado(mensagens, "erros do mesmo campo ordenados por mensagem");

        var doisItens = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(
                Map.of("tarefaId", 0, "ordem", 0, "minutosEstimados", 30),
                Map.of("tarefaId", 1, "ordem", 0, "minutosEstimados", 0)),
            "versao", 0), conta.token);
        assertContrato(doisItens, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/produtividade/planejamento");
        assertEquals(List.of("itens[0].tarefaId", "itens[1].minutosEstimados"), campos(doisItens));

        List<Map<String, Object>> dez = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            dez.add(Map.of("tarefaId", 0, "ordem", 0, "minutosEstimados", 30));
        }
        var dezErros = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id,
            Map.of("data", "2026-11-20", "itens", dez, "versao", 0), conta.token);
        assertContrato(dezErros, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/produtividade/planejamento");
        assertEquals(10, errors(dezErros).size());
        assertOrdenado(campos(dezErros), "10 erros ordenados por campo");
        assertEquals("itens[0].tarefaId", campos(dezErros).get(0));
        assertEquals("itens[9].tarefaId", campos(dezErros).get(9));

        List<Map<String, Object>> centoEUm = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            centoEUm.add(Map.of("tarefaId", 1, "ordem", 0, "minutosEstimados", 30));
        }
        var grande = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id,
            Map.of("data", "2026-11-20", "itens", centoEUm, "versao", 0), conta.token);
        assertContrato(grande, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/produtividade/planejamento");
        assertEquals(List.of("itens"), campos(grande));
    }

    @Test
    @DisplayName("RC-06 — erro global de validação usa o campo _global e ordena antes dos campos")
    void rc06ErroGlobalDeValidacaoUsaGlobal() throws Exception {
        var conta = conta();

        var global = call("POST", "/teste-erros/validacao-global",
            Map.of("nome", "Fulano"), conta.token);
        assertContrato(global, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/teste-erros/validacao-global");
        assertEquals(List.of("_global"), campos(global));
        assertEquals("Combinação de dados inválida.",
            errors(global).get(0).get("mensagem").asString());

        var globalECampo = call("POST", "/teste-erros/validacao-global",
            Map.of("nome", ""), conta.token);
        List<String> camposDoErro = campos(globalECampo);
        assertEquals(List.of("_global", "nome"), camposDoErro, "ordenado por campo");
    }

    @Test
    @DisplayName("RC-08/CA8 — instance contém só o path, sem query, em 400/401/403/404/500")
    void rc08InstanceNaoEcoaQueryStringEmNenhumCaminho() throws Exception {
        var a = conta();
        var b = conta();

        var validacao = call("PUT", "/usuarios/perfil?usuarioId=" + a.id,
            Map.of("nome", ""), a.token);
        assertContrato(validacao, 400, "DADOS_INVALIDOS", "Dados inválidos", "/api/usuarios/perfil");

        var semToken = call("GET", "/tarefas?usuarioId=999", null, null);
        assertContrato(semToken, 401, "NAO_AUTENTICADO", "Não autenticado", "/api/tarefas");

        var outroDono = call("GET", "/tarefas?usuarioId=" + b.id, null, a.token);
        assertContrato(outroDono, 403, "SEM_PERMISSAO", "Acesso negado", "/api/tarefas");

        var rota = call("GET", "/nao-existe?foo=bar", null, a.token);
        assertContrato(rota, 404, "NAO_ENCONTRADO", "Não encontrado", "/api/nao-existe");

        var interno = call("GET", "/teste-erros/inesperado?usuarioId=" + a.id, null, a.token);
        assertContrato(interno, 500, "ERRO_INTERNO", "Erro interno",
            "/api/teste-erros/inesperado");
    }

    @Test
    @DisplayName("RC-09 — Accept json, problem+json e */* não viram 406")
    void rc09AceitaVariacoesDeAcceptSem406() throws Exception {
        var conta = conta();
        for (String accept : List.of("application/json", "application/problem+json", "*/*")) {
            var resultado = call("GET", "/nao-existe", null, conta.token,
                Map.of("Accept", accept));
            assertContrato(resultado, 404, "NAO_ENCONTRADO", "Não encontrado", "/api/nao-existe");
            assertNotEquals(406, resultado.status, "Accept " + accept);
        }
    }

    @Test
    @DisplayName("RC-10 — ErroDominio tem precedência e status fora de 4xx/5xx falha fechado")
    void rc10ErroDominioTemPrecedenciaEFalhaFechado() throws Exception {
        var conta = conta();

        var dominio = call("GET", "/teste-erros/dominio", null, conta.token);
        assertContrato(dominio, 422, "TRANSFERENCIA_MESMA_CONTA", "Contas iguais",
            "/api/teste-erros/dominio");
        assertEquals(1, errors(dominio).size());
        assertEquals("contaDestinoId", errors(dominio).get(0).get("campo").asString());

        var desordenado = call("GET", "/teste-erros/dominio-campos-desordenados", null, conta.token);
        assertContrato(desordenado, 422, "DADOS_DO_DOMINIO_INVALIDOS", "Dados do domínio",
            "/api/teste-erros/dominio-campos-desordenados");
        assertEquals(List.of("aCampo", "zCampo"), campos(desordenado),
            "RC-06: campos do ErroDominio ordenados");

        var semCampos = call("GET", "/teste-erros/dominio-sem-campos", null, conta.token);
        assertContrato(semCampos, 422, "TRANSFERENCIA_MESMA_CONTA", "Regra de negócio",
            "/api/teste-erros/dominio-sem-campos");
        assertSemErrors(semCampos);

        for (String caminho : List.of("/teste-erros/dominio-invalido",
            "/teste-erros/dominio-status-204")) {
            var invalido = call("GET", caminho, null, conta.token);
            assertContrato(invalido, 500, "ERRO_INTERNO", "Erro interno", "/api" + caminho);
            String corpo = invalido.corpo;
            assertFalse(corpo.contains("não deve vazar"), "mensagem do ErroDominio vazou");
            assertDoesNotThrow(() -> UUID.fromString(
                invalido.body.get("correlationId").asString()));
        }
    }

    @Test
    @DisplayName("RC-11 — textos atuais preservados em ResponseStatusException, integridade e login")
    void rc11TextosAtuaisPreservados() throws Exception {
        var conta = conta();

        var recurso = call("GET", "/teste-erros/status-404", null, conta.token);
        assertContrato(recurso, 404, "NAO_ENCONTRADO", "Não encontrado",
            "/api/teste-erros/status-404");
        assertEquals("Registro não encontrado.", recurso.body.get("message").asString());

        var semMotivo = call("GET", "/teste-erros/status-400-sem-motivo", null, conta.token);
        assertContrato(semMotivo, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/teste-erros/status-400-sem-motivo");
        assertEquals("Operação não permitida.", semMotivo.body.get("message").asString());

        var regra = call("GET", "/teste-erros/status-422", null, conta.token);
        assertContrato(regra, 422, "REGRA_DE_NEGOCIO", "Regra de negócio",
            "/api/teste-erros/status-422");
        assertEquals("Escolha contas diferentes para a transferência.",
            regra.body.get("message").asString());

        var httpGenerico = call("GET", "/teste-erros/status-418", null, conta.token);
        assertContrato(httpGenerico, 418, "ERRO_HTTP", "Erro", "/api/teste-erros/status-418");
        assertEquals("Sou um bule.", httpGenerico.body.get("message").asString());

        var duplicado = call("POST", "/usuarios",
            Map.of("nome", "DEMO Duplicado", "email", conta.email, "senha", "Senha-atual-2026"), null);
        assertContrato(duplicado, 409, "CONFLITO", "Conflito", "/api/usuarios");
        assertEquals("Registro duplicado ou associação inválida.",
            duplicado.body.get("message").asString());
        assertFalse(duplicado.corpo.contains("unique"), "nome de constraint vazou");
        assertFalse(duplicado.corpo.contains(conta.email), "e-mail vazou no 409");

        var alvo = conta();
        Resultado bloqueioTemporario = null;
        for (int i = 0; i < 5; i++) {
            bloqueioTemporario = call("POST", "/usuarios/login",
                Map.of("email", alvo.email, "senha", "errada"), null);
        }
        assertContrato(bloqueioTemporario, 429, "MUITAS_TENTATIVAS", "Muitas tentativas",
            "/api/usuarios/login");
        assertEquals("Muitas tentativas. Conta bloqueada temporariamente.",
            bloqueioTemporario.body.get("message").asString());
    }

    @Test
    @DisplayName("RC-11/RC-12 — requisições malformadas e argumentos inválidos usam REQUISICAO_INVALIDA")
    void rc11Rc12RequisicoesMalformadasEArgumentosInvalidos() throws Exception {
        var conta = conta();

        var jsonQuebrado = call("POST", "/usuarios/login", "{nao-e-json", null);
        assertContrato(jsonQuebrado, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/usuarios/login");
        assertEquals("Requisição inválida.", jsonQuebrado.body.get("message").asString());

        var semCorpo = call("PUT", "/usuarios/perfil", null, conta.token);
        assertContrato(semCorpo, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/usuarios/perfil");
        assertEquals("Requisição inválida.", semCorpo.body.get("message").asString());

        var semParametro = call("GET", "/tarefas", null, conta.token);
        assertContrato(semParametro, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/tarefas");
        assertEquals("Requisição inválida.", semParametro.body.get("message").asString());

        var numeroInvalido = call("GET", "/teste-erros/numero-invalido", null, conta.token);
        assertContrato(numeroInvalido, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/teste-erros/numero-invalido");
        assertEquals("Dados inválidos.", numeroInvalido.body.get("message").asString());

        for (String caminho : List.of("/teste-erros/argumento-sem-mensagem",
            "/teste-erros/argumento-vazio")) {
            var semMensagem = call("GET", caminho, null, conta.token);
            assertContrato(semMensagem, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
                "/api" + caminho);
            assertEquals("Dados inválidos.", semMensagem.body.get("message").asString());
        }

        var comMensagem = call("GET", "/teste-erros/argumento-com-mensagem", null, conta.token);
        assertEquals("Mensagem legada mantida.", comMensagem.body.get("message").asString());

        var tarefaInexistente = call("POST", "/produtividade/foco",
            Map.of("minutos", 25, "tarefaId", 999999, "data", "2026-11-20"), conta.token);
        assertContrato(tarefaInexistente, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/produtividade/foco");
        assertEquals("Tarefa não encontrada para este usuário.",
            tarefaInexistente.body.get("message").asString());
    }

    @Test
    @DisplayName("RC-07/CA7 — 500 não vaza detalhe interno e leva correlationId ao corpo e ao log")
    void rc07ErroInternoNaoVazaDetalheEIncluiCorrelacao(CapturedOutput output) throws Exception {
        var conta = conta();
        String correlacao = UUID.randomUUID().toString();
        var inesperado = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", correlacao));

        assertContrato(inesperado, 500, "ERRO_INTERNO", "Erro interno",
            "/api/teste-erros/inesperado");
        assertEquals(correlacao, inesperado.body.get("correlationId").asString());
        String corpo = inesperado.corpo;
        assertFalse(corpo.contains("segredo interno"));
        assertFalse(corpo.contains("RuntimeException"));
        assertFalse(corpo.contains("ErrosTesteController"));
        assertFalse(corpo.contains("at br.com"));
        assertTrue(output.getOut().contains(correlacao), "correlationId deve ir para o log");

        var comSql = call("GET", "/teste-erros/status-500", null, conta.token);
        assertContrato(comSql, 500, "ERRO_INTERNO", "Erro interno", "/api/teste-erros/status-500");
        assertEquals("Erro interno. Tente novamente mais tarde.", comSql.body.get("message").asString());
        assertFalse(comSql.corpo.contains("select"));
        assertFalse(comSql.corpo.contains("pessoa@exemplo.com"));
        assertFalse(comSql.corpo.contains("usuarios"));
        assertDoesNotThrow(() -> UUID.fromString(comSql.body.get("correlationId").asString()));
    }

    @Test
    @DisplayName("RC-15/CA-correlacao — X-Correlation-Id inválido é ignorado e não aparece no corpo nem no log")
    void rc15CorrelacaoInvalidaNaoEhRefletida(CapturedOutput output) throws Exception {
        var conta = conta();
        String invalido = "nao-e-uuid-4f3c2b7a";
        var resultado = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", invalido));

        assertContrato(resultado, 500, "ERRO_INTERNO", "Erro interno",
            "/api/teste-erros/inesperado");
        String gerado = resultado.body.get("correlationId").asString();
        assertNotEquals(invalido, gerado);
        assertDoesNotThrow(() -> UUID.fromString(gerado));
        assertFalse(resultado.corpo.contains(invalido), "valor inválido não pode ir ao corpo");
        assertFalse(output.getOut().contains(invalido), "valor inválido não pode ir ao log");

        String malformado = "12345678-1234-1234-1234-12345678901z";
        var outro = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", malformado));
        String novo = outro.body.get("correlationId").asString();
        assertNotEquals(malformado, novo);
        assertDoesNotThrow(() -> UUID.fromString(novo));
        assertFalse(output.getOut().contains(malformado));

        String valido = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        var reutilizado = call("GET", "/teste-erros/inesperado", null, conta.token,
            Map.of("X-Correlation-Id", valido));
        assertEquals(valido.toLowerCase(Locale.ROOT),
            reutilizado.body.get("correlationId").asString(), "UUID válido deve ser reutilizado");
        assertTrue(output.getOut().contains(valido.toLowerCase(Locale.ROOT)));
    }

    @Test
    @DisplayName("CA-isolamento — 404 de recurso alheio não vira 403 nem revela e-mail, token ou conteúdo")
    void caIsolamento404DeRecursoAlheioNaoRevelaDados() throws Exception {
        var a = conta();
        var b = conta();
        var tarefa = call("POST", "/tarefas?usuarioId=" + a.id,
            Map.of("titulo", "Segredo de A", "prioridade", "ALTA", "status", "PENDENTE"), a.token);
        assertEquals(200, tarefa.status);
        long tarefaId = tarefa.body.get("id").asLong();

        for (String metodo : List.of("GET", "PUT", "DELETE")) {
            var alheio = call(metodo, "/tarefas/" + tarefaId + "?usuarioId=" + b.id,
                metodo.equals("PUT") ? Map.of("titulo", "Invasor", "prioridade", "BAIXA",
                    "status", "PENDENTE") : null, b.token);
            assert404(alheio, "/api/tarefas/" + tarefaId);
            assertEquals(404, alheio.status, metodo + " de recurso alheio não pode ser 403");
            assertFalse(alheio.corpo.contains(a.email), "404 vazou e-mail do dono");
            assertFalse(alheio.corpo.contains(a.token), "404 vazou token do dono");
            assertFalse(alheio.corpo.contains("Segredo de A"), "404 vazou conteúdo do dono");
        }

        var negado = call("GET", "/tarefas?usuarioId=" + a.id, null, b.token);
        assertContrato(negado, 403, "SEM_PERMISSAO", "Acesso negado", "/api/tarefas");
        assertFalse(negado.corpo.contains(a.email));
        assertFalse(negado.corpo.contains(a.token));
        assertFalse(negado.corpo.contains(b.token));
        assertFalse(negado.corpo.contains("usuarioId"));

        var semToken = call("GET", "/tarefas?usuarioId=" + a.id, null, null);
        assertContrato(semToken, 401, "NAO_AUTENTICADO", "Não autenticado", "/api/tarefas");
        assertFalse(semToken.corpo.contains(a.email));
        assertFalse(semToken.corpo.contains("Bearer"));

        var interno = call("GET", "/teste-erros/inesperado", null, a.token);
        assertFalse(interno.corpo.contains(a.email), "500 não pode incluir dado pessoal");
    }

    @Test
    @DisplayName("BUG-01/CA-isolamento — 404 de recurso em Tarefas, Categorias e Hábitos é Problem Details")
    void bug01RecursosNaoEncontradosSaoProblemDetails() throws Exception {
        var a = conta();
        var b = conta();

        assert404(call("POST", "/tarefas/999999/restaurar?usuarioId=" + a.id, null, a.token),
            "/api/tarefas/999999/restaurar");
        assert404(call("DELETE", "/tarefas/999999/definitivo?usuarioId=" + a.id, null, a.token),
            "/api/tarefas/999999/definitivo");
        assert404(call("PATCH", "/tarefas/999999/concluir?usuarioId=" + a.id, null, a.token),
            "/api/tarefas/999999/concluir");

        var categoria = call("POST", "/categorias?usuarioId=" + a.id,
            Map.of("nome", "Categoria A", "cor", "#4F46E5"), a.token);
        assertEquals(200, categoria.status);
        long categoriaId = categoria.body.get("id").asLong();
        assert404(call("PUT", "/categorias/" + categoriaId + "?usuarioId=" + b.id,
            Map.of("nome", "Invasor", "cor", "#111111"), b.token), "/api/categorias/" + categoriaId);
        assert404(call("DELETE", "/categorias/" + categoriaId + "?usuarioId=" + b.id, null, b.token),
            "/api/categorias/" + categoriaId);

        var habito = call("POST", "/habitos?usuarioId=" + a.id,
            Map.of("nome", "Hábito A", "frequencia", "DIARIA", "metaSemanal", 7), a.token);
        assertEquals(200, habito.status);
        long habitoId = habito.body.get("id").asLong();
        assert404(call("PUT", "/habitos/" + habitoId + "?usuarioId=" + b.id,
            Map.of("nome", "Invasor", "frequencia", "DIARIA", "metaSemanal", 7), b.token),
            "/api/habitos/" + habitoId);
        assert404(call("DELETE", "/habitos/" + habitoId + "?usuarioId=" + b.id, null, b.token),
            "/api/habitos/" + habitoId);
        assert404(call("POST", "/habitos/" + habitoId + "/registros?usuarioId=" + b.id,
            Map.of("data", "2026-11-20"), b.token), "/api/habitos/" + habitoId + "/registros");
        assert404(call("DELETE", "/habitos/" + habitoId + "/registros?data=2026-11-20&usuarioId=" + b.id,
            null, b.token), "/api/habitos/" + habitoId + "/registros");
    }

    @Test
    @DisplayName("RC-07/RC-10 — ErroDominio 5xx falha fechado em ERRO_INTERNO com correlationId")
    void rc07ErroDominio5xxFalhaFechado() throws Exception {
        var conta = conta();
        for (String path : List.of("/teste-erros/dominio-500", "/teste-erros/dominio-503")) {
            var resultado = call("GET", path, null, conta.token);
            assertContrato(resultado, 500, "ERRO_INTERNO", "Erro interno", "/api" + path);
            assertEquals("Erro interno. Tente novamente mais tarde.",
                resultado.body.get("message").asString());
            assertNotNull(resultado.body.get("correlationId"), "500 deve ter correlationId");
            assertSemErrors(resultado);
            assertFalse(resultado.corpo.contains("select"), "500 não pode vazar SQL");
            assertFalse(resultado.corpo.contains("detalhe interno"), "500 não pode vazar mensagem interna");
        }
    }

    @Test
    @DisplayName("CORS — X-Correlation-Id e Idempotency-Key são permitidos no preflight")
    void corsPermiteCorrelationIdEIdempotencyKey() throws Exception {
        var response = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/tarefas"))
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .header("Origin", "http://localhost:4200")
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "x-correlation-id,idempotency-key")
            .build(), HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() == 200 || response.statusCode() == 204,
            "preflight status " + response.statusCode());
        String permitidos = response.headers().firstValue("Access-Control-Allow-Headers").orElse("")
            .toLowerCase(Locale.ROOT);
        assertTrue(permitidos.contains("x-correlation-id"), permitidos);
        assertTrue(permitidos.contains("idempotency-key"),
            "a escrita financeira envia Idempotency-Key (RN-100): " + permitidos);

        // O `Access-Control-Expose-Headers` vai na resposta real (não no preflight): o JS do web precisa ler
        // Location (criação idempotente) e Retry-After (429 do rate limit, DD-02).
        var real = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/tarefas"))
            .header("Origin", "http://localhost:4200")
            .GET().build(), HttpResponse.BodyHandlers.ofString());
        String expostos = real.headers().firstValue("Access-Control-Expose-Headers").orElse("")
            .toLowerCase(Locale.ROOT);
        assertTrue(expostos.contains("location"),
            "o web lê o Location da criação idempotente: " + expostos);
        assertTrue(expostos.contains("retry-after"),
            "o web lê o Retry-After do 429 do rate limit (DD-02): " + expostos);
    }

    @Test
    @DisplayName("CA-isolamento — login não revela se a conta existe")
    void caIsolamentoLoginNaoRevelaExistenciaDeConta() throws Exception {
        var conta = conta();
        var senhaErrada = call("POST", "/usuarios/login",
            Map.of("email", conta.email, "senha", "errada"), null);
        var inexistente = call("POST", "/usuarios/login",
            Map.of("email", UUID.randomUUID() + "@demo.invalid", "senha", "errada"), null);

        assertContrato(senhaErrada, 401, "CREDENCIAIS_INVALIDAS", "Credenciais inválidas",
            "/api/usuarios/login");
        assertContrato(inexistente, 401, "CREDENCIAIS_INVALIDAS", "Credenciais inválidas",
            "/api/usuarios/login");
        assertEquals(senhaErrada.body.get("message").asString(),
            inexistente.body.get("message").asString());
        assertEquals(senhaErrada.corpo.replace(conta.email, ""),
            inexistente.corpo.replace(conta.email, ""));
        assertFalse(senhaErrada.corpo.contains(conta.email), "401 não pode ecoar o e-mail");
    }

    @Test
    @DisplayName("CA-limite — limites de itens, de minutos, de ordem e de datas (fim de mês)")
    void caLimiteDeValoresEDatas() throws Exception {
        var conta = conta();

        var minutosZero = planejamentoComItem(conta, 1, 0, 0);
        assertContrato(minutosZero, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/produtividade/planejamento");
        assertEquals(List.of("itens[0].minutosEstimados"), campos(minutosZero));

        var minutosAcima = planejamentoComItem(conta, 1, 1441, 0);
        assertEquals(List.of("itens[0].minutosEstimados"), campos(minutosAcima));

        var tarefaZero = planejamentoComItem(conta, 0, 30, 0);
        assertEquals(List.of("itens[0].tarefaId"), campos(tarefaZero));

        var ordemNegativa = planejamentoComItem(conta, 1, 30, -1);
        assertEquals(List.of("itens[0].ordem"), campos(ordemNegativa));

        var dataInvalida = call("GET", "/produtividade/planejamento?data=2027-02-29", null,
            conta.token);
        assertContrato(dataInvalida, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
            "/api/produtividade/planejamento");
        assertEquals("Requisição inválida.", dataInvalida.body.get("message").asString());

        var abrilCurto = call("GET", "/produtividade/planejamento?data=2026-04-31", null,
            conta.token);
        assertEquals(400, abrilCurto.status);

        var fimDeAno = call("GET", "/produtividade/planejamento?data=2026-12-31", null,
            conta.token);
        assertEquals(200, fimDeAno.status);

        var bissexto = call("GET", "/produtividade/planejamento?data=2028-02-29", null,
            conta.token);
        assertEquals(200, bissexto.status, "2028 é bissexto");
        assertEquals("2028-02-29", bissexto.body.get("data").asString());
    }

    private Resultado planejamentoComItem(Conta conta, long tarefaId, int minutos, int ordem)
        throws Exception {
        var resultado = call("PUT", "/produtividade/planejamento?usuarioId=" + conta.id, Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", ordem,
                "minutosEstimados", minutos)),
            "versao", 0), conta.token);
        assertContrato(resultado, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/produtividade/planejamento");
        return resultado;
    }

    @Test
    @DisplayName("RF-10/RNF-09 — mensagens padrão de Bean Validation saem em pt-BR")
    void rf10MensagensPadraoEmPortugues() throws Exception {
        var resultado = call("POST", "/usuarios",
            Map.of("nome", "", "email", "sem-arroba", "senha", ""), null);
        assertContrato(resultado, 400, "DADOS_INVALIDOS", "Dados inválidos", "/api/usuarios");

        List<String> mensagens = errors(resultado).stream()
            .map(e -> e.get("mensagem").asString()).toList();
        assertFalse(mensagens.isEmpty());
        for (String mensagem : mensagens) {
            String minuscula = mensagem.toLowerCase(Locale.ROOT);
            assertFalse(minuscula.contains("must"), "texto em inglês: " + mensagem);
            assertFalse(minuscula.contains("size"), "texto em inglês: " + mensagem);
            assertFalse(minuscula.contains("blank"), "texto em inglês: " + mensagem);
            assertFalse(minuscula.contains("email"), "texto em inglês: " + mensagem);
        }
        assertTrue(mensagens.stream().anyMatch(m -> m.contains("não deve estar em branco")));
        assertTrue(mensagens.stream().anyMatch(m -> m.contains("endereço de e-mail")));

        // Decisão D8: locale fixo, Accept-Language não muda as mensagens.
        var comIngles = call("POST", "/usuarios", Map.of("nome", "", "email", "x", "senha", ""),
            null, Map.of("Accept-Language", "en-US"));
        assertEquals(400, comIngles.status);
        assertTrue(errors(comIngles).stream()
                .map(e -> e.get("mensagem").asString())
                .anyMatch(m -> m.contains("não deve estar em branco")),
            "locale fixo pt_BR mesmo com Accept-Language: en-US");
    }

    @Test
    @DisplayName("RC-06/RNF-05 — errors[] não ecoa o valor rejeitado")
    void rc06ErrorsNaoEcoaValorRejeitado() throws Exception {
        String marcador = "valor-unico-9f3c2b7a";
        var resultado = call("POST", "/usuarios",
            Map.of("nome", "", "email", marcador, "senha", ""), null);
        assertContrato(resultado, 400, "DADOS_INVALIDOS", "Dados inválidos", "/api/usuarios");
        assertFalse(resultado.corpo.contains(marcador), "errors[] não pode conter o valor rejeitado");
        for (JsonNode erro : errors(resultado)) {
            assertEquals(2, erro.size());
            assertTrue(erro.has("campo"));
            assertTrue(erro.has("mensagem"));
        }
    }

    @Test
    @DisplayName("CA1 — PUT perfil com nome vazio devolve os dois erros do campo, ordenados")
    void ca1ValidacaoDePerfilCompleta() throws Exception {
        var conta = conta();
        var resultado = call("PUT", "/usuarios/perfil", Map.of("nome", ""), conta.token);
        assertContrato(resultado, 400, "DADOS_INVALIDOS", "Dados inválidos",
            "/api/usuarios/perfil");
        assertEquals("Confira os campos informados.", resultado.body.get("message").asString());
        List<String> mensagens = errors(resultado).stream()
            .map(e -> e.get("mensagem").asString()).toList();
        assertEquals(List.of("Informe seu nome.", "O nome deve ter entre 2 e 100 caracteres."),
            mensagens, "erros do mesmo campo ordenados por mensagem");
    }

    @Test
    @DisplayName("CA4 — planejamento com versão antiga devolve 409 CONFLITO sem regressão")
    void ca4ConflitoDePlanejamentoPreservado() throws Exception {
        var conta = conta();
        var conflito = conflitoDePlanejamento(conta);
        assertContrato(conflito, 409, "CONFLITO", "Conflito",
            "/api/produtividade/planejamento");
        assertEquals("O plano foi alterado em outro dispositivo. Recarregue e tente novamente.",
            conflito.body.get("message").asString());
        assertSemErrors(conflito);
    }

    @Test
    @DisplayName("CA5 — 404 de rota, 405 e 415 mantêm message e code (sem handler padrão do Boot)")
    void ca5RotaMetodoEMidia() throws Exception {
        var conta = conta();

        var rota = call("GET", "/nao-existe", null, conta.token);
        assertContrato(rota, 404, "NAO_ENCONTRADO", "Não encontrado", "/api/nao-existe");

        var metodo = call("DELETE", "/usuarios/perfil", null, conta.token);
        assertContrato(metodo, 405, "METODO_NAO_PERMITIDO", "Método não permitido",
            "/api/usuarios/perfil");

        var midia = call("POST", "/tarefas?usuarioId=" + conta.id, "texto", conta.token,
            Map.of("Content-Type", "text/plain"));
        assertContrato(midia, 415, "MIDIA_NAO_SUPORTADA", "Mídia não suportada", "/api/tarefas");
        assertEquals("Envie o conteúdo como application/json.", midia.body.get("message").asString());
    }
}
