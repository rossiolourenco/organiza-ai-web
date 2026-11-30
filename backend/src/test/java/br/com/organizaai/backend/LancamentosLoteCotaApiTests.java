package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T06/DD-02 — a ação em lote consome uma escrita da cota por item (RF-014/CA10).
 *
 * <p>Contexto com limite 3/min. O setup é criado por JDBC (usuário/espaço via leitura), então a janela começa
 * zerada; um lote de 3 itens gasta os 3 créditos (1 do interceptor + 2 extras). Se o lote contasse só a
 * requisição, a escrita seguinte ainda caberia — ela precisa virar 429 com {@code Retry-After} e não alterar o
 * estado.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_lote_cota;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true",
    "app.financas.limite-escritas-por-minuto=3"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosLoteCotaApiTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    record Sessao(long usuarioId, String token) {
    }

    Sessao login() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Cota Lote", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Sessao(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    @Test
    @DisplayName("RF-014/DD-02/CA10 — lote de 3 itens com cota 3 esgota a janela e a escrita seguinte é 429")
    void loteConsomeACotaPorItem() throws Exception {
        Sessao sessao = login();
        String token = sessao.token();
        assertEquals(200, call("GET", "/financas/espaco", null, token).status,
            "a criação do espaço é leitura e não consome cota");
        long usuarioId = sessao.usuarioId();
        long espaco = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, usuarioId);
        OffsetDateTime agora = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("""
            insert into contas_financeiras
                (espaco_id, nome, tipo, saldo_inicial_centavos, data_saldo_inicial, moeda, criado_em,
                 atualizado_em, versao)
            values (?, 'Conta cota lote', 'CORRENTE', 0, ?, 'BRL', ?, ?, 0)
            """, espaco, LocalDate.of(2026, 1, 1), agora, agora);
        long contaId = jdbc.queryForObject("select id from contas_financeiras where espaco_id = ?"
            + " and nome = 'Conta cota lote'", Long.class, espaco);
        long categoria = jdbc.queryForObject("select id from categorias_financeiras where espaco_id = ?"
            + " and natureza = 'DESPESA' and categoria_pai_id is null order by id limit 1",
            Long.class, espaco);
        List<Object[]> linhas = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            linhas.add(new Object[] {espaco, "Cota " + i, LocalDate.of(2026, 11, 29), contaId, categoria,
                usuarioId, usuarioId, agora, agora});
        }
        jdbc.batchUpdate("""
            insert into lancamentos
                (espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id, categoria_id,
                 criado_por, atualizado_por, criado_em, atualizado_em, versao)
            values (?, 'DESPESA', ?, 100, 'BRL', ?, ?, ?, ?, ?, ?, ?, 0)
            """, linhas);
        List<Long> ids = jdbc.queryForList("select id from lancamentos where espaco_id = ? order by id",
            Long.class, espaco);
        assertEquals(3, ids.size());

        var lote = call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "MARCAR_PAGO", "pagoEm", "2026-11-30",
            "itens", List.of(Map.of("id", ids.get(0), "versao", 0),
                Map.of("id", ids.get(1), "versao", 0), Map.of("id", ids.get(2), "versao", 0))), token);
        assertEquals(200, lote.status, String.valueOf(lote.body));
        assertEquals(3, lote.body.get("afetados").asInt());
        assertEquals(3, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?"
            + " and pago_em = DATE '2026-11-30' and versao = 1", Integer.class, espaco),
            "os 3 itens foram pagos");

        var bloqueada = call("POST", "/financas/contas/" + contaId + "/arquivar", null, token);
        assertEquals(429, bloqueada.status, String.valueOf(bloqueada.body));
        assertEquals("MUITAS_REQUISICOES", bloqueada.body.get("code").asString());
        String retryAfter = bloqueada.response.headers().firstValue("Retry-After").orElse("");
        assertFalse(retryAfter.isBlank(), "Retry-After obrigatório no 429 do lote");
        long segundos = Long.parseLong(retryAfter);
        assertTrue(segundos >= 1 && segundos <= 60, "Retry-After na janela: " + segundos);
        assertEquals(0, jdbc.queryForObject("select count(*) from contas_financeiras where espaco_id = ?"
            + " and arquivado_em is not null", Integer.class, espaco),
            "a escrita bloqueada não arquivou a conta");
    }
}
