package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.ContaFinanceiraCriacaoRequest;
import br.com.organizaai.backend.financas.service.ContaFinanceiraService;
import br.com.organizaai.backend.financas.service.JsonFinanceiro;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01 — CRUD de contas financeiras por HTTP no H2 (RF-010/011/013, RN-100/101/103, ADR-0008).
 *
 * <p>A tabela `contas_financeiras` é criada pelo Hibernate (`ddl-auto=create` do perfil local) com os mesmos
 * tipos da V009, conferidos por {@code ContasFinanceirasMapeamentoTests}; a trilha/chaves vêm do espelho H2 da
 * V008 (`@Sql`). A RLS, o cascade da conta na exclusão de conta e o `--postgres` são provados no
 * {@code PostgresIntegrationTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:contas_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ContasFinanceirasApiTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ContaFinanceiraService contas;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    Resultado call(String method, String path, Object body, String token, String chave) throws Exception {
        return chamar(method, path, body == null ? null : json.writeValueAsString(body),
            "application/json", token, chave);
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, null);
    }

    Resultado chamar(String method, String path, String corpo, String tipoConteudo, String token, String chave)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", tipoConteudo);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var publisher = corpo == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(corpo);
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Contas", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    Map<String, Object> dadosConta() {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", "Conta corrente");
        dados.put("tipo", "CORRENTE");
        dados.put("saldoInicialCentavos", 123456);
        dados.put("dataSaldoInicial", "2026-11-01");
        return dados;
    }

    Resultado criar(Conta conta, String nome) throws Exception {
        Map<String, Object> dados = dadosConta();
        dados.put("nome", nome);
        return call("POST", "/financas/contas", dados, conta.token, UUID.randomUUID().toString());
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    /** Contas do usuário mesmo quando ele ainda não tem espaço (nenhuma escrita válida aconteceu). */
    int contasDoUsuario(long usuarioId) {
        return jdbc.queryForObject("select count(*) from contas_financeiras c join espacos e"
            + " on e.id = c.espaco_id where e.dono_usuario_id = ?", Integer.class, usuarioId);
    }

    int contasNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from contas_financeiras where espaco_id = ?",
            Integer.class, espacoId);
    }

    int trilha(long espacoId, String operacao) {
        return jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and entidade = 'CONTA_FINANCEIRA'"
                + " and operacao = ?", Integer.class, espacoId, operacao);
    }

    int chaves(long espacoId, String chave) {
        return jdbc.queryForObject(
            "select count(*) from chaves_idempotencia where espaco_id = ? and chave = ?",
            Integer.class, espacoId, chave);
    }

    /** {@code errors[]} do Problem Details contém o campo? */
    static boolean temErro(JsonNode corpo, String campo) {
        JsonNode erros = corpo == null ? null : corpo.get("errors");
        if (erros == null || !erros.isArray()) {
            return false;
        }
        for (JsonNode erro : erros) {
            if (campo.equals(erro.get("campo").asString())) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("RF-05/RF-09 — criar conta: 201, Location, centavos/moeda do espaço e trilha CRIAR")
    void criacaoDevolve201LocationETrilha() throws Exception {
        Conta conta = conta();

        var criada = criar(conta, "Conta corrente");

        assertEquals(201, criada.status);
        assertTrue(criada.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/json"));
        long id = criada.body.get("id").asLong();
        assertTrue(id > 0);
        assertEquals("/api/financas/contas/" + id,
            criada.response.headers().firstValue("Location").orElse(""), "Location da criação");
        assertEquals("Conta corrente", criada.body.get("nome").asString());
        assertEquals("CORRENTE", criada.body.get("tipo").asString());
        assertEquals(123456, criada.body.get("saldoInicialCentavos").asLong());
        assertEquals("2026-11-01", criada.body.get("dataSaldoInicial").asString());
        assertEquals("BRL", criada.body.get("moeda").asString(), "moeda do espaço");
        assertFalse(criada.body.get("arquivada").asBoolean());
        assertTrue(criada.body.get("arquivadoEm").isNull());
        assertEquals(0, criada.body.get("versao").asInt());
        assertFalse(criada.body.has("espacoId"), "o espaço não é exposto");

        long espacoId = espacoDe(conta.id);
        assertEquals(1, contasNoEspaco(espacoId));
        assertEquals(1, trilha(espacoId, "CRIAR"));
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId);
        assertTrue(depois.contains("\"nome\":\"Conta corrente\""), depois);
        assertTrue(depois.contains("\"saldoInicialCentavos\":123456"), depois);
        assertNull(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId), "criação não tem 'antes'");
        assertEquals(conta.id, jdbc.queryForObject(
            "select ator_usuario_id from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            Long.class, espacoId));
    }

    @Test
    @DisplayName("RN-100/RN-101 — replay da mesma chave devolve o mesmo 201/Location; conteúdo diferente é 422")
    void replayDaMesmaChaveNaoDuplica() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();
        Map<String, Object> dados = dadosConta();

        var primeira = call("POST", "/financas/contas", dados, conta.token, chave);
        var segunda = call("POST", "/financas/contas", dados, conta.token, chave);
        var divergente = call("POST", "/financas/contas", Map.of(
            "nome", "Outra conta", "tipo", "POUPANCA", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01"), conta.token, chave);

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status);
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        assertEquals(primeira.response.headers().firstValue("Location"),
            segunda.response.headers().firstValue("Location"), "o replay devolve o mesmo Location");
        assertEquals(422, divergente.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", divergente.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(1, contasNoEspaco(espacoId), "a criação roda uma única vez");
        assertEquals(1, trilha(espacoId, "CRIAR"));
    }

    @Test
    @DisplayName("RN-100 — sem Idempotency-Key a criação é 400 e não grava nada")
    void semChaveDeIdempotenciaFalha() throws Exception {
        Conta conta = conta();

        var resultado = call("POST", "/financas/contas", dadosConta(), conta.token, null);

        assertEquals(400, resultado.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", resultado.body.get("code").asString());
        assertEquals(0, contasNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RF-10 — moeda diferente da do espaço é 422 e não cria conta")
    void moedaDivergenteFalha() throws Exception {
        Conta conta = conta();
        Map<String, Object> dados = dadosConta();
        dados.put("moeda", "USD");

        var resultado = call("POST", "/financas/contas", dados, conta.token, UUID.randomUUID().toString());

        assertEquals(422, resultado.status);
        assertEquals("MOEDA_INCOMPATIVEL", resultado.body.get("code").asString());
        assertEquals(0, contasNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RC-03/RC-04 — validações de entrada são 400 DADOS_INVALIDOS e não gravam")
    void validacoesDeEntrada() throws Exception {
        Conta conta = conta();
        Map<String, Object> semNome = dadosConta();
        semNome.remove("nome");
        Map<String, Object> nomeLongo = dadosConta();
        nomeLongo.put("nome", "x".repeat(81));
        Map<String, Object> tipoInvalido = dadosConta();
        tipoInvalido.put("tipo", "CRIPTO");
        Map<String, Object> corInvalida = dadosConta();
        corInvalida.put("cor", "azul");
        Map<String, Object> semData = dadosConta();
        semData.remove("dataSaldoInicial");
        Map<String, Object> semSaldo = dadosConta();
        semSaldo.remove("saldoInicialCentavos");

        for (Map<String, Object> invalido : java.util.List.of(semNome, nomeLongo, tipoInvalido, corInvalida,
            semData, semSaldo)) {
            var resultado = call("POST", "/financas/contas", invalido, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "payload inválido: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(), "payload: " + invalido);
        }
        assertEquals(0, contasDoUsuario(conta.id), "nenhuma conta inválida foi gravada");
    }

    @Test
    @DisplayName("CA-limite — saldo inicial negativo e zero são aceitos e devolvidos sem truncar")
    void saldoInicialAceitaNegativoEZero() throws Exception {
        Conta conta = conta();
        Map<String, Object> negativo = dadosConta();
        negativo.put("nome", "Cheque especial");
        negativo.put("saldoInicialCentavos", -5000);
        Map<String, Object> zero = dadosConta();
        zero.put("nome", "Conta zerada");
        zero.put("saldoInicialCentavos", 0);

        var comNegativo = call("POST", "/financas/contas", negativo, conta.token, UUID.randomUUID().toString());
        var comZero = call("POST", "/financas/contas", zero, conta.token, UUID.randomUUID().toString());

        assertEquals(201, comNegativo.status);
        assertEquals(-5000, comNegativo.body.get("saldoInicialCentavos").asLong());
        assertEquals(201, comZero.status);
        assertEquals(0, comZero.body.get("saldoInicialCentavos").asLong());
    }

    @Test
    @DisplayName("RN-001/ADR-0003 — centavos fracionários, string e fora do long são 400 (sem coerção)")
    void saldoNaoInteiroEh400() throws Exception {
        Conta conta = conta();
        List<Object> invalidos = List.of(1234.56, 1234.0, "1234", true);

        for (Object invalido : invalidos) {
            Map<String, Object> dados = dadosConta();
            dados.put("saldoInicialCentavos", invalido);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "saldo inválido: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(), "saldo: " + invalido);
            assertTrue(temErro(resultado.body, "saldoInicialCentavos"),
                "errors[] do campo para " + invalido + ": " + resultado.body);
        }

        // Literais JSON que um Map<String,Object> não representa fielmente: notação científica, objeto, lista e
        // null explícito. Todos são 400 no campo, sem coerção do Jackson.
        for (String literal : List.of("1e3", "1E+3", "{}", "[]", "null")) {
            String corpo = "{\"nome\":\"Saldo inválido\",\"tipo\":\"CORRENTE\","
                + "\"dataSaldoInicial\":\"2026-11-01\",\"saldoInicialCentavos\":" + literal + "}";
            var resultado = chamar("POST", "/financas/contas", corpo, "application/json", conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "saldo inválido: " + literal);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(), "saldo: " + literal);
            assertTrue(temErro(resultado.body, "saldoInicialCentavos"),
                "errors[] do campo para " + literal + ": " + resultado.body);
        }

        // Fora do intervalo de long: o Jackson cria BigIntegerNode, que não cabe em long.
        String foraDoLong = "{\"nome\":\"Fora do long\",\"tipo\":\"CORRENTE\","
            + "\"dataSaldoInicial\":\"2026-11-01\",\"saldoInicialCentavos\":9223372036854775808}";
        var resultado = chamar("POST", "/financas/contas", foraDoLong, "application/json", conta.token,
            UUID.randomUUID().toString());
        assertEquals(400, resultado.status);
        assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "saldoInicialCentavos"), resultado.body.toString());

        // Inteiro de 1001 dígitos: 400 de entrada (limite do parser do Jackson ou do long), nunca 500.
        String gigante = "{\"nome\":\"Fora do long\",\"tipo\":\"CORRENTE\","
            + "\"dataSaldoInicial\":\"2026-11-01\",\"saldoInicialCentavos\":" + "9".repeat(1001) + "}";
        var resultadoGigante = chamar("POST", "/financas/contas", gigante, "application/json", conta.token,
            UUID.randomUUID().toString());
        assertEquals(400, resultadoGigante.status, "inteiro de 1001 dígitos é 400 de entrada");
        assertTrue(List.of("DADOS_INVALIDOS", "REQUISICAO_INVALIDA")
            .contains(resultadoGigante.body.get("code").asString()), resultadoGigante.body.toString());

        assertEquals(0, contasDoUsuario(conta.id), "nenhum centavo inválido foi gravado");
    }

    @Test
    @DisplayName("D23/RC-04 — data fora do ano 0001–9999 é 400 DADOS_INVALIDOS no campo, nunca 409")
    void dataSaldoInicialForaDaFaixaEh400() throws Exception {
        Conta conta = conta();
        Map<String, Object> dados = dadosConta();
        dados.put("dataSaldoInicial", "+999999999-12-31");

        var resultado = call("POST", "/financas/contas", dados, conta.token, UUID.randomUUID().toString());

        assertEquals(400, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "dataSaldoInicial"), resultado.body.toString());
        assertEquals(0, contasDoUsuario(conta.id), "a data fora da faixa não grava nada");
    }

    @Test
    @DisplayName("D23/RC-04 — limites 0001-01-01 e 9999-12-31 são aceitos e devolvidos sem deslocar")
    void dataSaldoInicialNosLimitesIsoEhAceita() throws Exception {
        Conta conta = conta();
        for (String data : List.of("0001-01-01", "9999-12-31")) {
            Map<String, Object> dados = dadosConta();
            dados.put("nome", "Data " + data);
            dados.put("dataSaldoInicial", data);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());
            assertEquals(201, resultado.status, "data limite " + data + ": " + resultado.body);
            assertEquals(data, resultado.body.get("dataSaldoInicial").asString());
        }
    }

    @Test
    @DisplayName("DD-05/CA-limite — ±(2^53-1) é aceito; 2^53, -(2^53), Long.MAX_VALUE e Long.MIN_VALUE são 400")
    void saldoAcimaDoTetoSeguroEh400() throws Exception {
        Conta conta = conta();
        long teto = LimiteCentavos.TETO_SEGURO;

        for (long aceito : new long[] {teto, -teto}) {
            Map<String, Object> dados = dadosConta();
            dados.put("nome", "No teto " + aceito);
            dados.put("saldoInicialCentavos", aceito);
            var criada = call("POST", "/financas/contas", dados, conta.token, UUID.randomUUID().toString());

            assertEquals(201, criada.status, "limite aceito " + aceito + ": " + criada.body);
            JsonNode saldo = criada.body.get("saldoInicialCentavos");
            assertTrue(saldo.isIntegralNumber(),
                "o saldo continua número inteiro JSON (não string): " + saldo);
            assertEquals(aceito, saldo.asLong(), "devolvido sem truncar");
            assertEquals(aceito, jdbc.queryForObject(
                "select saldo_inicial_centavos from contas_financeiras where id = ?", Long.class,
                criada.body.get("id").asLong()), "gravado sem truncar");
        }
        assertEquals(2, contasDoUsuario(conta.id), "os dois limites criaram conta");

        for (long invalido : new long[] {teto + 1, -teto - 1, Long.MAX_VALUE, Long.MIN_VALUE}) {
            Map<String, Object> dados = dadosConta();
            dados.put("nome", "Fora do teto " + invalido);
            dados.put("saldoInicialCentavos", invalido);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());

            assertEquals(400, resultado.status, "valor fora do teto seguro: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(), "valor: " + invalido);
            assertTrue(temErro(resultado.body, "saldoInicialCentavos"), resultado.body.toString());
            assertEquals(LimiteCentavos.MENSAGEM_SALDO_INICIAL,
                resultado.body.get("errors").get(0).get("mensagem").asString(),
                "a mensagem explica a faixa, não apenas 'sem casas decimais'");
        }
        assertEquals(2, contasDoUsuario(conta.id), "nenhum valor fora do teto foi gravado");

        // PUT é substituição completa: valor fora do teto é 400 antes de gravar qualquer campo.
        long id = jdbc.queryForObject(
            "select id from contas_financeiras where espaco_id = ? order by id limit 1",
            Long.class, espacoDe(conta.id));
        Map<String, Object> atualizacao = new HashMap<>(dadosConta());
        atualizacao.put("nome", "Não deve gravar");
        atualizacao.put("saldoInicialCentavos", teto + 1);
        atualizacao.put("versao", 0);

        var recusado = call("PUT", "/financas/contas/" + id, atualizacao, conta.token);

        assertEquals(400, recusado.status);
        assertEquals("DADOS_INVALIDOS", recusado.body.get("code").asString());
        assertTrue(temErro(recusado.body, "saldoInicialCentavos"), recusado.body.toString());
        assertEquals("No teto " + teto, jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id),
            "o PUT recusado não altera o nome");
        assertEquals(teto, jdbc.queryForObject(
            "select saldo_inicial_centavos from contas_financeiras where id = ?", Long.class, id),
            "o PUT recusado não altera o saldo");
        assertEquals(0, jdbc.queryForObject(
            "select versao from contas_financeiras where id = ?", Integer.class, id),
            "o PUT recusado não incrementa a versão");
    }

    @Test
    @DisplayName("DD-05 — defesa em profundidade: o serviço recusa saldo fora do teto com VALOR_INVALIDO no campo")
    void servicoRecusaSaldoForaDoTetoSeguro() throws Exception {
        Conta conta = conta();
        long baseId = criar(conta, "Conta base").body.get("id").asLong();
        long espacoId = espacoDe(conta.id);
        long teto = LimiteCentavos.TETO_SEGURO;

        for (long fora : new long[] {teto + 1, -teto - 1, Long.MAX_VALUE, Long.MIN_VALUE}) {
            ContaFinanceiraCriacaoRequest interna = new ContaFinanceiraCriacaoRequest(
                "Chamada interna", "CORRENTE", json.valueToTree(fora),
                LocalDate.parse("2026-12-02"), null, null, null);

            ValorInvalidoException falha = assertThrows(ValorInvalidoException.class,
                () -> contas.criar(conta.id, espacoId, interna), "serviço direto: " + fora);

            assertEquals("VALOR_INVALIDO", falha.codigo(), "valor: " + fora);
            assertEquals(400, falha.status(), "valor: " + fora);
            assertEquals("saldoInicialCentavos", falha.campos().get(0).campo(), "valor: " + fora);
            assertEquals(LimiteCentavos.MENSAGEM_SALDO_INICIAL, falha.campos().get(0).mensagem(),
                "valor: " + fora);
        }
        assertEquals(1, contasNoEspaco(espacoId), "nada é gravado antes de recusar o saldo fora do teto");
        assertEquals(baseId, jdbc.queryForObject(
            "select id from contas_financeiras where espaco_id = ?", Long.class, espacoId));
    }

    @Test
    @DisplayName("RN-100/DD-05 — 400 de saldo fora da faixa não grava a chave; a mesma chave válida cria")
    void chaveIdempotenciaNaoEhConsumidaPeloSaldoInvalido() throws Exception {
        Conta conta = conta();
        criar(conta, "Conta base");
        long espacoId = espacoDe(conta.id);
        String chave = UUID.randomUUID().toString();
        Map<String, Object> invalido = dadosConta();
        invalido.put("nome", "Fora do teto");
        invalido.put("saldoInicialCentavos", LimiteCentavos.TETO_SEGURO + 1);

        var recusado = call("POST", "/financas/contas", invalido, conta.token, chave);

        assertEquals(400, recusado.status);
        assertEquals("DADOS_INVALIDOS", recusado.body.get("code").asString());
        assertEquals(0, chaves(espacoId, chave), "a entrada recusada não consome a Idempotency-Key");
        assertEquals(1, contasNoEspaco(espacoId), "e não cria conta");

        var criada = call("POST", "/financas/contas", dadosConta(), conta.token, chave);

        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        assertEquals(1, chaves(espacoId, chave), "a chave válida fica guardada para o replay");
        assertEquals(2, contasNoEspaco(espacoId), "o corpo válido cria normalmente com a mesma chave");
    }

    @Test
    @DisplayName("D19/D24 — nome com controle, bidi/NBSP é 400; acentos e NFC continuam válidos")
    void nomeComCaractereInvalidoEh400() throws Exception {
        Conta conta = conta();
        for (String invalido : List.of("Conta <corrente>", "Conta\tcorrente", "Conta\u007Fcorrente",
            "Conta\u202Ecorrente", "\u00A0\u00A0")) {
            Map<String, Object> dados = dadosConta();
            dados.put("nome", invalido);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "nome inválido: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
            assertTrue(temErro(resultado.body, "nome"), resultado.body.toString());
            assertFalse(resultado.body.get("message").asString().contains(invalido),
                "a mensagem não ecoa a entrada");
        }

        var acentuado = criar(conta, "  Conta poupança çã  ");
        assertEquals(201, acentuado.status);
        assertEquals("Conta poupança çã", acentuado.body.get("nome").asString(), "trim e acentos preservados");

        // NFD enviado por um cliente: o serviço normaliza em NFC antes de gravar.
        var decomposto = criar(conta, "Conta poupanc\u0327a");
        assertEquals(201, decomposto.status);
        assertEquals("Conta poupança", decomposto.body.get("nome").asString(), "NFC aplicado no serviço");
        assertEquals("Conta poupança", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class,
            decomposto.body.get("id").asLong()), "o banco recebe NFC");
    }

    @Test
    @DisplayName("D19 — ícone é slug minúsculo; inválido é 400 e vazio equivale a nulo")
    void iconeInvalidoEh400() throws Exception {
        Conta conta = conta();
        for (String invalido : List.of("Bank", "conta_bancaria", "-bank", "bank!", "x".repeat(41))) {
            Map<String, Object> dados = dadosConta();
            dados.put("icone", invalido);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "ícone inválido: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
            assertTrue(temErro(resultado.body, "icone"), resultado.body.toString());
        }

        Map<String, Object> valido = dadosConta();
        valido.put("icone", "bank-2");
        assertEquals(201, call("POST", "/financas/contas", valido, conta.token,
            UUID.randomUUID().toString()).status);
        Map<String, Object> vazio = dadosConta();
        vazio.put("nome", "Sem ícone");
        vazio.put("icone", "");
        var semIcone = call("POST", "/financas/contas", vazio, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, semIcone.status);
        assertTrue(semIcone.body.get("icone").isNull(), "ícone vazio vira nulo");
    }

    @Test
    @DisplayName("ADR-0008/H2 — o snapshot da trilha é JSON válido e parseável pelo JsonFinanceiro")
    void snapshotDaTrilhaEhJsonValido() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta com trilha").body.get("id").asLong();
        long espacoId = espacoDe(conta.id);

        String depoisCriar = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId);
        JsonNode criado = JsonFinanceiro.ler(depoisCriar);
        assertEquals("Conta com trilha", criado.get("nome").asString());
        assertEquals(123456, criado.get("saldoInicialCentavos").asLong());
        assertEquals("2026-11-01", criado.get("dataSaldoInicial").asString());
        assertEquals("BRL", criado.get("moeda").asString());
        assertTrue(criado.get("arquivada").isBoolean());

        assertEquals(200, call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Conta alterada", "tipo", "CORRENTE", "saldoInicialCentavos", 10,
            "dataSaldoInicial", "2026-11-01", "versao", 0), conta.token).status);
        JsonNode antesAlterar = JsonFinanceiro.ler(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId));
        JsonNode depoisAlterar = JsonFinanceiro.ler(jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId));
        assertEquals("Conta com trilha", antesAlterar.get("nome").asString());
        assertEquals("Conta alterada", depoisAlterar.get("nome").asString());
        assertEquals(1, depoisAlterar.get("versao").asInt());
    }

    @Test
    @DisplayName("RN-103 — PUT com a versão atual grava e incrementa; versão vencida é 409 sem gravar")
    void atualizacaoComControleOtimista() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta corrente").body.get("id").asLong();
        Map<String, Object> atualizacao = Map.of(
            "nome", "Conta principal", "tipo", "CORRENTE", "saldoInicialCentavos", 200000,
            "dataSaldoInicial", "2026-11-01", "cor", "#2F6FED", "icone", "bank", "versao", 0);

        var atualizada = call("PUT", "/financas/contas/" + id, atualizacao, conta.token);
        var vencida = call("PUT", "/financas/contas/" + id, atualizacao, conta.token);

        assertEquals(200, atualizada.status);
        assertEquals(1, atualizada.body.get("versao").asInt());
        assertEquals("Conta principal", atualizada.body.get("nome").asString());
        assertEquals(409, vencida.status);
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals("Conta principal", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id),
            "a gravação vencida não sobrescreveu");
        assertEquals(1, trilha(espacoId, "CRIAR"));
        assertEquals(1, trilha(espacoId, "ALTERAR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId);
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId);
        assertTrue(antes.contains("\"nome\":\"Conta corrente\""), antes);
        assertTrue(depois.contains("\"nome\":\"Conta principal\""), depois);
    }

    @Test
    @DisplayName("RF-04 — GET /contas/{id} devolve a conta e 404 para id inexistente")
    void buscaPorIdDevolve200() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta da busca").body.get("id").asLong();

        var encontrada = call("GET", "/financas/contas/" + id, null, conta.token);
        var inexistente = call("GET", "/financas/contas/999999", null, conta.token);

        assertEquals(200, encontrada.status);
        assertEquals(id, encontrada.body.get("id").asLong());
        assertEquals("Conta da busca", encontrada.body.get("nome").asString());
        assertEquals("BRL", encontrada.body.get("moeda").asString());
        assertEquals(0, encontrada.body.get("versao").asInt());
        assertEquals(404, inexistente.status);
        assertEquals("NAO_ENCONTRADO", inexistente.body.get("code").asString());
    }

    @Test
    @DisplayName("RN-103/RC-04 — PUT sem versao é 400 DADOS_INVALIDOS (não atualiza)")
    void versaoAusenteEh400() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Sem versão").body.get("id").asLong();

        var resultado = call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Tentativa", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01"), conta.token);

        assertEquals(400, resultado.status);
        assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "versao"), resultado.body.toString());
        assertEquals("Sem versão", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id));
    }

    @Test
    @DisplayName("D20 — PUT aceita moeda igual à da conta e rejeita divergente com 422")
    void putMoedaIgualAceitaEDivergenteRejeita() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta com moeda").body.get("id").asLong();
        Map<String, Object> igual = new HashMap<>();
        igual.put("nome", "Conta com moeda editada");
        igual.put("tipo", "CORRENTE");
        igual.put("saldoInicialCentavos", 2000);
        igual.put("dataSaldoInicial", "2026-11-01");
        igual.put("moeda", "BRL");
        igual.put("versao", 0);
        Map<String, Object> divergente = new HashMap<>(igual);
        divergente.put("moeda", "USD");
        divergente.put("versao", 1);

        var aceita = call("PUT", "/financas/contas/" + id, igual, conta.token);
        var recusada = call("PUT", "/financas/contas/" + id, divergente, conta.token);

        assertEquals(200, aceita.status, aceita.body == null ? "" : aceita.body.toString());
        assertEquals("BRL", aceita.body.get("moeda").asString());
        assertEquals(1, aceita.body.get("versao").asInt());
        assertEquals(422, recusada.status);
        assertEquals("MOEDA_INCOMPATIVEL", recusada.body.get("code").asString());
        assertEquals("Conta com moeda editada", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id),
            "a moeda divergente não altera a conta");
        assertEquals(1, jdbc.queryForObject(
            "select versao from contas_financeiras where id = ?", Integer.class, id));
    }

    @Test
    @DisplayName("CA6/D20 — PUT com id de outro espaço e moeda divergente é 404, nunca 422")
    void putDeOutroEspacoComMoedaDivergenteEh404() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long id = criar(a, "Conta de A").body.get("id").asLong();

        var resultado = call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Invasão", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "moeda", "USD", "versao", 0), b.token);

        assertEquals(404, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("NAO_ENCONTRADO", resultado.body.get("code").asString());
        assertEquals("Conta de A", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id), "nada foi alterado");
        assertEquals(0, call("GET", "/financas/contas", null, b.token).body.size(),
            "o id de outro espaço não aparece na lista de B");
    }

    @Test
    @DisplayName("RC-03 — moeda fora do formato é 400 no POST e no PUT")
    void moedaForaDoFormatoEh400() throws Exception {
        Conta conta = conta();
        for (String invalida : List.of("brl", "BR", "BRLL", "R$")) {
            Map<String, Object> criacao = dadosConta();
            criacao.put("moeda", invalida);
            var resultado = call("POST", "/financas/contas", criacao, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "moeda no POST: " + invalida);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
            assertTrue(temErro(resultado.body, "moeda"), resultado.body.toString());
        }

        long id = criar(conta, "Conta com moeda inválida").body.get("id").asLong();
        Map<String, Object> atualizacao = new HashMap<>();
        atualizacao.put("nome", "Conta com moeda inválida");
        atualizacao.put("tipo", "CORRENTE");
        atualizacao.put("saldoInicialCentavos", 1);
        atualizacao.put("dataSaldoInicial", "2026-11-01");
        atualizacao.put("versao", 0);
        atualizacao.put("moeda", "brl");
        var resultado = call("PUT", "/financas/contas/" + id, atualizacao, conta.token);
        assertEquals(400, resultado.status, "moeda no PUT");
        assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "moeda"), resultado.body.toString());
    }

    @Test
    @DisplayName("RC-04 — data do saldo inicial inválida (impossível ou fora do ISO) é 400")
    void dataSaldoInicialInvalidaEh400() throws Exception {
        Conta conta = conta();
        for (String invalida : List.of("2026-02-30", "31/12/2026", "")) {
            Map<String, Object> dados = dadosConta();
            dados.put("dataSaldoInicial", invalida);
            var resultado = call("POST", "/financas/contas", dados, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "data inválida: " + invalida);
            assertTrue(List.of("REQUISICAO_INVALIDA", "DADOS_INVALIDOS")
                    .contains(resultado.body.get("code").asString()),
                "data não parseável é 400 de entrada: " + invalida + " -> " + resultado.body);
        }
        assertEquals(0, contasDoUsuario(conta.id));
    }

    @Test
    @DisplayName("RF-08/CA4 — arquivar some da lista padrão, bloqueia edição e desarquivar libera")
    void arquivamentoEscondeEBloqueiaEdicao() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta antiga").body.get("id").asLong();
        Map<String, Object> edicao = Map.of(
            "nome", "Conta antiga", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "versao", 0);

        assertEquals(200, call("POST", "/financas/contas/" + id + "/arquivar", null, conta.token).status);
        var listaPadrao = call("GET", "/financas/contas", null, conta.token);
        var comArquivadas = call("GET", "/financas/contas?incluirArquivadas=true", null, conta.token);
        var edicaoBloqueada = call("PUT", "/financas/contas/" + id, edicao, conta.token);

        assertEquals(200, listaPadrao.status);
        assertEquals(0, listaPadrao.body.size(), "arquivada some da lista padrão");
        assertEquals(1, comArquivadas.body.size(), "com incluirArquivadas=true aparece");
        assertTrue(comArquivadas.body.get(0).get("arquivada").asBoolean());
        assertEquals(409, edicaoBloqueada.status);
        assertEquals("CONTA_ARQUIVADA", edicaoBloqueada.body.get("code").asString());

        // Arquivar de novo é idempotente e não duplica trilha.
        int alteracoesAntes = trilha(espacoDe(conta.id), "ALTERAR");
        assertEquals(200, call("POST", "/financas/contas/" + id + "/arquivar", null, conta.token).status);
        assertEquals(alteracoesAntes, trilha(espacoDe(conta.id), "ALTERAR"));

        assertEquals(200, call("POST", "/financas/contas/" + id + "/desarquivar", null, conta.token).status);
        var edicaoLiberada = call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Conta velha renomeada", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "versao", 2), conta.token);
        assertEquals(200, edicaoLiberada.status);
        assertEquals(1, call("GET", "/financas/contas", null, conta.token).body.size());
    }

    @Test
    @DisplayName("RF-07/CA5 — excluir é 204 com trilha EXCLUIR; a segunda exclusão é 404")
    void exclusaoRemoveERegistraTrilha() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Conta a excluir").body.get("id").asLong();
        long espacoId = espacoDe(conta.id);

        var exclusao = call("DELETE", "/financas/contas/" + id, null, conta.token);
        var segunda = call("DELETE", "/financas/contas/" + id, null, conta.token);

        assertEquals(204, exclusao.status);
        assertNull(exclusao.body);
        assertEquals(404, segunda.status);
        assertEquals("NAO_ENCONTRADO", segunda.body.get("code").asString());
        assertEquals(0, contasNoEspaco(espacoId));
        assertEquals(1, trilha(espacoId, "EXCLUIR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'EXCLUIR'",
            String.class, espacoId);
        assertTrue(antes.contains("\"nome\":\"Conta a excluir\""), antes);
    }

    @Test
    @DisplayName("CA6/CA-isolamento — conta de outro usuário é 404 em todas as rotas e não muda nada")
    void isolamentoEntreUsuarios() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long id = criar(a, "Conta de A").body.get("id").asLong();

        assertEquals(404, call("GET", "/financas/contas/" + id, null, b.token).status);
        assertEquals(404, call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Invasão", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "versao", 0), b.token).status);
        assertEquals(404, call("POST", "/financas/contas/" + id + "/arquivar", null, b.token).status);
        assertEquals(404, call("DELETE", "/financas/contas/" + id, null, b.token).status);
        assertEquals(0, call("GET", "/financas/contas", null, b.token).body.size(), "cada um só vê o próprio");
        assertEquals(1, call("GET", "/financas/contas", null, a.token).body.size());
        assertEquals("Conta de A", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and operacao <> 'CRIAR'",
            Integer.class, espacoDe(a.id)), "nenhuma tentativa de B gerou efeito no espaço de A");
    }

    @Test
    @DisplayName("RF-12 — com a flag ligada, método e mídia errados continuam 405/415 normais")
    void flagLigadaMantemContratoDeMetodoEMidia() throws Exception {
        Conta conta = conta();

        var metodo = call("POST", "/financas/espaco", Map.of(), conta.token);
        var midia = chamar("POST", "/financas/contas", "{}", "text/plain", conta.token,
            UUID.randomUUID().toString());

        assertEquals(405, metodo.status);
        assertEquals("METODO_NAO_PERMITIDO", metodo.body.get("code").asString());
        assertEquals("GET", metodo.response.headers().firstValue("Allow").orElse(""), "Allow preservado");
        assertEquals(415, midia.status);
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals("application/json", midia.response.headers().firstValue("Accept").orElse("").trim(),
            "Accept preservado");
    }

    @Test
    @DisplayName("CA11/ADR-0008 — excluir a conta do usuário apaga a trilha do espaço (cascade)")
    void exclusaoDeContaRemoveTrilhaDoEspaco() throws Exception {
        Conta conta = conta();
        criar(conta, "Conta da cascata");
        long espacoId = espacoDe(conta.id);
        assertTrue(trilha(espacoId, "CRIAR") > 0);

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), conta.token);

        assertEquals(204, exclusao.status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoId),
            "a trilha do espaço sai em cascata (DD-03)");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where id = ?", Integer.class, espacoId));
    }

    @Test
    @DisplayName("RC-02 — lista vem ordenada por nome e não expõe espaço/dono")
    void listaOrdenadaPorNome() throws Exception {
        Conta conta = conta();
        criar(conta, "Zebra");
        criar(conta, "Alfa");

        var lista = call("GET", "/financas/contas", null, conta.token);

        assertEquals(200, lista.status);
        assertEquals(2, lista.body.size());
        assertEquals("Alfa", lista.body.get(0).get("nome").asString());
        assertEquals("Zebra", lista.body.get(1).get("nome").asString());
        assertNotEquals(lista.body.get(0).get("id").asLong(), lista.body.get(1).get("id").asLong());
        assertFalse(lista.body.get(0).has("espacoId"));
    }
}
