package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dto.TransferenciaCriacaoRequest;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.service.TransferenciaService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

/**
 * F1-T04/RN-020/CA-limite — a falha na segunda perna não deixa a primeira órfã.
 *
 * <p>O serviço grava as duas pernas com um único {@code saveAllAndFlush}; o teste substitui essa chamada por um
 * {@code doAnswer} que persiste <b>a primeira</b> perna pelo caminho real ({@code saveAndFlush}) e lança na
 * sequência, simulando a falha da segunda inserção. Como o método é {@code @Transactional}, o rollback desfaz a
 * primeira e nenhuma linha de lançamento/trilha sobra. A falha real do PostgreSQL (constraint/rollback) é a mesma
 * garantia transacional provada no {@code PostgresIntegrationTests}; aqui o alvo é o caminho do serviço.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_rollback;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class TransferenciasRollbackTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransferenciaService transferencias;

    @MockitoSpyBean
    LancamentoFinanceiroRepository lancamentos;

    record Resultado(int status, JsonNode body) {
    }

    record Conta(long id, String token) {
    }

    Resultado call(String method, String path, Object body, String token, String chave) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var response = client.send(builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()));
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Rollback", "email", email, "senha", "Senha-atual-2026"), null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, String.valueOf(criada.body));
        return criada.body.get("id").asLong();
    }

    @Test
    @DisplayName("RN-020/CA-limite — falha na 2ª inserção desfaz a 1ª; nenhuma perna nem trilha fica")
    void falhaNaSegundaInsercaoNaoDeixaPernaOrfa() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem");
        long destino = criarConta(conta, "Destino");
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, conta.id);

        doAnswer(invocacao -> {
            List<LancamentoFinanceiro> pernas = invocacao.getArgument(0);
            // Persiste de verdade a primeira perna (flush no banco), como se a segunda inserção falhasse.
            lancamentos.saveAndFlush(pernas.get(0));
            throw new DataIntegrityViolationException("falha simulada na 2ª inserção");
        }).when(lancamentos).saveAllAndFlush(anyList());

        TransferenciaCriacaoRequest request = new TransferenciaCriacaoRequest(
            origem, destino, json.valueToTree(500L), null, LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 12, 5), "Falha no par");

        assertThrows(DataIntegrityViolationException.class,
            () -> transferencias.criar(conta.id, espacoId, request));

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoId),
            "o rollback desfaz a primeira perna");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO'", Integer.class, espacoId),
            "nenhuma trilha parcial");
    }
}
