package br.com.organizaai.backend;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * F1-T08 — resumo financeiro por HTTP no H2 (RF-060, RN-001/005/010/011/012/014/015/022/060/070/080,
 * ADR-0003/0005/0011).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate no perfil local e a trilha/chaves vêm do espelho H2
 * da V008 ({@code @Sql}); o "hoje" é fixo no relógio da suíte (RN-080). O PostgreSQL real (fluxo + RLS) fica
 * no {@code PostgresIntegrationTests}/{@code PostgresRlsIsolationTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:resumo_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ResumoFinanceiroApiTests {

    /** Instante fixo da suíte: 09:00 de 29/11/2026 em São Paulo, independente da data da máquina (RN-080). */
    private static final String HOJE_FIXO = "2026-11-29T12:00:00Z";

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RelogioAjustavel relogio;

    @BeforeEach
    void fixarRelogio() {
        relogio.ajustar(HOJE_FIXO);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioDeTeste {

        @Bean
        @Primary
        RelogioAjustavel relogioDeResumo() {
            return new RelogioAjustavel(Instant.parse(HOJE_FIXO), ZoneOffset.UTC);
        }
    }

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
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
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, null);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Resumo", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta dono, String nome, long saldoInicial, String dataSaldoInicial) throws Exception {
        var resposta = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldoInicial,
            "dataSaldoInicial", dataSaldoInicial), dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarCategoria(Conta dono, String nome, String natureza, Long pai, String cor) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", natureza);
        dados.put("cor", cor);
        if (pai != null) {
            dados.put("categoriaPaiId", pai);
        }
        var resposta = call("POST", "/financas/categorias", dados, dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long categoriaPadrao(Conta dono, String natureza) {
        return jdbc.queryForObject("select id from categorias_financeiras"
            + " where espaco_id = ? and natureza = ? and categoria_pai_id is null order by id limit 1",
            Long.class, espacoDe(dono.id), natureza);
    }

    Resultado lancamento(Conta dono, String tipo, long valorCentavos, String data, String pagoEm,
                         long contaId, long categoriaId, String descricao) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", tipo);
        dados.put("descricao", descricao);
        dados.put("valorCentavos", valorCentavos);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        return call("POST", "/financas/lancamentos", dados, dono.token, UUID.randomUUID().toString());
    }

    void lancar(Conta dono, String tipo, long valorCentavos, String data, String pagoEm, long contaId,
                long categoriaId, String descricao) throws Exception {
        var resposta = lancamento(dono, tipo, valorCentavos, data, pagoEm, contaId, categoriaId, descricao);
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
    }

    void transferir(Conta dono, long origem, long destino, long valor, String data, String pagoEm,
                    String descricao) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("contaOrigemId", origem);
        dados.put("contaDestinoId", destino);
        dados.put("valorCentavos", valor);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("descricao", descricao);
        var resposta = call("POST", "/financas/transferencias", dados, dono.token,
            UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
    }

    void ajustar(Conta dono, String direcao, long valor, String data, String pagoEm, long contaId,
                 String descricao) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("direcao", direcao);
        dados.put("valorCentavos", valor);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("descricao", descricao);
        var resposta = call("POST", "/financas/ajustes", dados, dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
    }

    Resultado resumo(Conta dono) throws Exception {
        return call("GET", "/financas/resumo", null, dono.token);
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    static JsonNode categoriaNoResumo(JsonNode corpo, long categoriaId) {
        for (JsonNode categoria : corpo.get("despesasPorCategoria")) {
            if (categoria.get("categoriaId").asLong() == categoriaId) {
                return categoria;
            }
        }
        return fail("categoria " + categoriaId + " ausente do resumo: " + corpo);
    }

    @Test
    @DisplayName("CA1/CA-contrato — espaço vazio: datas/hoje do servidor, moeda e tudo zero; 401 sem token")
    void espacoVazioEContrato() throws Exception {
        Conta dono = conta();

        var resposta = resumo(dono);

        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        assertEquals("2026-11-29", resposta.body.get("hoje").asString(),
            "o relógio do teste é fixo: o hoje não depende da data da máquina");
        assertEquals("2026-11-01", resposta.body.get("mesInicio").asString());
        assertEquals("2026-11-30", resposta.body.get("mesFim").asString());
        assertEquals("BRL", resposta.body.get("moeda").asString());
        for (String campo : List.of("saldoTotalCentavos", "saldoArquivadasCentavos",
            "saldoPrevistoFimMesCentavos", "receitasMesCentavos", "despesasMesCentavos",
            "resultadoMesCentavos")) {
            assertEquals(0, resposta.body.get(campo).asLong(), campo);
            assertTrue(resposta.body.get(campo).isIntegralNumber(), campo + " em centavos inteiros");
        }
        assertEquals(0, resposta.body.get("despesasPorCategoria").size());
        assertEquals(0, resposta.body.get("proximasContas").size());
        assertFalse(resposta.body.has("espacoId"), "o espaço nunca é exposto");
        assertFalse(resposta.body.has("versao"), "leitura não tem versão");
        assertTrue(resposta.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/json"));

        var semToken = call("GET", "/financas/resumo", null, null);
        assertEquals(401, semToken.status);
        assertEquals("NAO_AUTENTICADO", semToken.body.get("code").asString());
    }

    @Test
    @DisplayName("CA2/CA3/RN-015 — total das ativas, arquivadas em bloco separado e previsto do fim do mês")
    void saldosAtivasArquivadasEPrevisto() throws Exception {
        Conta dono = conta();
        long corrente = criarConta(dono, "Corrente", 100000, "2026-01-01");
        long poupanca = criarConta(dono, "Poupanca", 0, "2026-01-01");
        long antiga = criarConta(dono, "Antiga", 20000, "2026-01-01");
        long receita = categoriaPadrao(dono, "RECEITA");
        long despesa = categoriaPadrao(dono, "DESPESA");

        transferir(dono, corrente, poupanca, 10000, "2026-11-10", "2026-11-10", "Guardar");
        lancar(dono, "RECEITA", 30000, "2026-11-05", "2026-11-10", corrente, receita, "Salário");
        lancar(dono, "DESPESA", 10000, "2026-11-20", "2026-11-20", corrente, despesa, "Mercado");
        lancar(dono, "DESPESA", 5000, "2026-11-30", null, corrente, despesa, "Aluguel pendente");
        lancar(dono, "RECEITA", 2000, "2026-12-05", null, corrente, receita, "Dezembro pendente");
        lancar(dono, "RECEITA", 1000, "2026-11-15", "2026-11-15", antiga, receita, "Receita antiga");
        lancar(dono, "DESPESA", 500, "2026-11-16", "2026-11-16", antiga, despesa, "Despesa antiga");
        assertEquals(200, call("POST", "/financas/contas/" + antiga + "/arquivar", null, dono.token).status);

        var resposta = resumo(dono);
        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        assertEquals(120000, resposta.body.get("saldoTotalCentavos").asLong(),
            "Corrente 110000 + Poupanca 10000; a arquivada fica fora");
        assertEquals(20500, resposta.body.get("saldoArquivadasCentavos").asLong(),
            "20000 + 1000 - 500 da arquivada, em bloco separado (RN-015)");
        assertEquals(115000, resposta.body.get("saldoPrevistoFimMesCentavos").asLong(),
            "realizado de hoje 120000 - pendente de 30/11 (5000); a de 05/12 fica fora");
        var saldosFimMes = call("GET", "/financas/saldos?data=2026-11-30", null, dono.token);
        assertEquals(200, saldosFimMes.status);
        assertEquals(resposta.body.get("saldoPrevistoFimMesCentavos").asLong(),
            saldosFimMes.body.get("totalPrevistoCentavos").asLong(),
            "o previsto do dashboard é o total previsto padrão de /saldos no fim do mês");
        assertEquals(31000, resposta.body.get("receitasMesCentavos").asLong(),
            "30000 da ativa + 1000 da arquivada, competência de novembro");
        assertEquals(15500, resposta.body.get("despesasMesCentavos").asLong(),
            "10000 paga + 5000 pendente + 500 da arquivada");
        assertEquals(15500, resposta.body.get("resultadoMesCentavos").asLong());

        var saldos = call("GET", "/financas/saldos", null, dono.token);
        assertEquals(200, saldos.status);
        assertEquals(resposta.body.get("saldoTotalCentavos").asLong(),
            saldos.body.get("totalRealizadoCentavos").asLong(),
            "o total do dashboard é o mesmo total padrão da F1-T05");
        assertEquals(20500, resposta.body.get("saldoArquivadasCentavos").asLong());
    }

    @Test
    @DisplayName("CA4/CA5/RN-060 — fluxos por competência, sem transferência/ajuste, e despesas pela raiz")
    void fluxosECategorias() throws Exception {
        Conta dono = conta();
        long conta = criarConta(dono, "Corrente", 0, "2026-01-01");
        long destino = criarConta(dono, "Poupanca", 0, "2026-01-01");
        long moradia = criarCategoria(dono, "Moradia T08", "DESPESA", null, "#AABBCC");
        long aluguel = criarCategoria(dono, "Aluguel T08", "DESPESA", moradia, "#111111");
        long alimentacao = criarCategoria(dono, "Alimentação T08", "DESPESA", null, "#112233");
        long salario = criarCategoria(dono, "Salário T08", "RECEITA", null, "#445566");

        lancar(dono, "RECEITA", 30000, "2026-11-05", "2026-11-05", conta, salario, "Salário");
        lancar(dono, "RECEITA", 5000, "2026-11-15", null, conta, salario, "Bônus pendente");
        lancar(dono, "DESPESA", 7000, "2026-11-10", "2026-11-10", conta, moradia, "Condomínio");
        lancar(dono, "DESPESA", 3000, "2026-11-12", null, conta, aluguel, "Aluguel pendente");
        lancar(dono, "DESPESA", 2000, "2026-11-20", "2026-11-20", conta, alimentacao, "Mercado");
        lancar(dono, "RECEITA", 9999, "2026-10-31", "2026-10-31", conta, salario, "Outubro");
        lancar(dono, "DESPESA", 8888, "2026-12-01", "2026-12-01", conta, alimentacao, "Dezembro");
        transferir(dono, conta, destino, 5000, "2026-11-18", "2026-11-18", "Guardar");
        ajustar(dono, "POSITIVO", 4000, "2026-11-19", "2026-11-19", conta, "Ajuste");

        var resposta = resumo(dono);

        assertEquals(35000, resposta.body.get("receitasMesCentavos").asLong(),
            "30000 + 5000; outubro e o ajuste ficam fora");
        assertEquals(12000, resposta.body.get("despesasMesCentavos").asLong(),
            "7000 + 3000 + 2000; dezembro e a transferência ficam fora");
        assertEquals(23000, resposta.body.get("resultadoMesCentavos").asLong());
        assertEquals(2, resposta.body.get("despesasPorCategoria").size());
        assertEquals(moradia, resposta.body.get("despesasPorCategoria").get(0).get("categoriaId").asLong(),
            "ordem do contrato: valor desc (10000 antes de 2000)");
        assertEquals(alimentacao, resposta.body.get("despesasPorCategoria").get(1).get("categoriaId").asLong());
        JsonNode moradiaResumo = categoriaNoResumo(resposta.body, moradia);
        assertEquals("Moradia T08", moradiaResumo.get("nome").asString());
        assertEquals("#AABBCC", moradiaResumo.get("cor").asString());
        assertEquals(10000, moradiaResumo.get("centavos").asLong(), "7000 da raiz + 3000 da filha (RN-060)");
        assertEquals(2000, categoriaNoResumo(resposta.body, alimentacao).get("centavos").asLong());
        assertEquals(12000, resposta.body.get("despesasPorCategoria").get(0).get("centavos").asLong()
            + resposta.body.get("despesasPorCategoria").get(1).get("centavos").asLong(),
            "a soma das raízes é o despesasMes");
        assertTrue(resposta.body.get("proximasContas").isEmpty(),
            "as pendentes do cenário já venceram; próximas só a partir de hoje");
    }

    @Test
    @DisplayName("CA6/RF-060.8 — próximas contas: pendentes futuras, ordem de vencimento, limite 10 e tipos")
    void proximasContas() throws Exception {
        Conta dono = conta();
        long conta = criarConta(dono, "Corrente", 0, "2026-01-01");
        long destino = criarConta(dono, "Poupanca", 0, "2026-01-01");
        long despesa = categoriaPadrao(dono, "DESPESA");
        long receita = categoriaPadrao(dono, "RECEITA");

        LocalDate inicio = LocalDate.of(2026, 11, 29);
        for (int dia = 0; dia < 12; dia++) {
            lancar(dono, "DESPESA", 1000 + dia, inicio.plusDays(dia).toString(), null, conta, despesa,
                "Conta " + dia);
        }
        lancar(dono, "RECEITA", 5000, "2026-11-30", null, conta, receita, "Receber");
        lancar(dono, "DESPESA", 7777, "2026-11-01", null, conta, despesa, "Vencida");
        transferir(dono, conta, destino, 3000, "2026-11-30", null, "Transferencia pendente");
        ajustar(dono, "NEGATIVO", 400, "2026-11-30", null, conta, "Ajuste pendente");

        var resposta = resumo(dono);

        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        JsonNode proximas = resposta.body.get("proximasContas");
        assertEquals(10, proximas.size(), "limite do dashboard");
        List<String> datas = new ArrayList<>();
        proximas.forEach(item -> datas.add(item.get("data").asString()));
        assertEquals(List.of("2026-11-29", "2026-11-30", "2026-11-30", "2026-12-01", "2026-12-02",
            "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06", "2026-12-07"), datas);
        assertTrue(proximas.toString().contains("Receber"), "receita pendente também é próxima conta");
        assertFalse(proximas.toString().contains("Vencida"), "vencida não é próxima");
        assertFalse(proximas.toString().contains("Transferencia pendente"), "transferência fica fora");
        assertFalse(proximas.toString().contains("Ajuste pendente"), "ajuste fica fora");
        JsonNode primeira = proximas.get(0);
        assertEquals("DESPESA", primeira.get("tipo").asString());
        assertEquals(conta, primeira.get("contaId").asLong());
        assertEquals("Corrente", primeira.get("contaNome").asString());
        assertEquals("BRL", primeira.get("moeda").asString());
    }

    @Test
    @DisplayName("D243/CA3 — transferência ativa→arquivada: total ativo + bloco das arquivadas, /saldos intacto")
    void transferenciaComPernaArquivada() throws Exception {
        Conta dono = conta();
        long ativa = criarConta(dono, "Ativa", 50000, "2026-01-01");
        long arquivada = criarConta(dono, "Antiga", 0, "2026-01-01");
        long despesa = categoriaPadrao(dono, "DESPESA");
        transferir(dono, ativa, arquivada, 10000, "2026-11-10", "2026-11-10", "Guardar na antiga");
        lancar(dono, "DESPESA", 700, "2026-11-30", null, arquivada, despesa, "Conta da antiga");
        assertEquals(200, call("POST", "/financas/contas/" + arquivada + "/arquivar", null, dono.token).status);

        var resposta = resumo(dono);
        assertEquals(40000, resposta.body.get("saldoTotalCentavos").asLong(),
            "só a perna da ativa entra no total (RN-015/D153)");
        assertEquals(10000, resposta.body.get("saldoArquivadasCentavos").asLong(),
            "a perna da arquivada aparece no bloco separado");
        assertEquals(40000, resposta.body.get("saldoPrevistoFimMesCentavos").asLong(),
            "o previsto é só das ativas; a pendente da arquivada fica fora");
        assertEquals(1, resposta.body.get("proximasContas").size(),
            "a pendência da conta arquivada continua sendo uma próxima conta");
        assertEquals("Conta da antiga", resposta.body.get("proximasContas").get(0).get("descricao").asString());

        var saldos = call("GET", "/financas/saldos", null, dono.token);
        assertEquals(40000, saldos.body.get("totalRealizadoCentavos").asLong(),
            "o contrato da F1-T05 não muda");
        var comArquivadas = call("GET", "/financas/saldos?incluirArquivadas=true", null, dono.token);
        assertEquals(50000, comArquivadas.body.get("totalRealizadoCentavos").asLong());
    }

    @Test
    @DisplayName("CA-limite — saldo inicial negativo, 1 centavo, centavos ímpares e categoria com pendente")
    void limitesDeDinheiro() throws Exception {
        Conta dono = conta();
        long conta = criarConta(dono, "Cheque especial", -5000, "2026-01-01");
        long receita = categoriaPadrao(dono, "RECEITA");
        long despesa = categoriaPadrao(dono, "DESPESA");
        lancar(dono, "RECEITA", 12345, "2026-11-02", "2026-11-02", conta, receita, "Entrada");
        lancar(dono, "DESPESA", 6789, "2026-11-03", "2026-11-03", conta, despesa, "Saída");
        lancar(dono, "DESPESA", 1, "2026-11-30", null, conta, despesa, "Pendente de 1 centavo");

        var resposta = resumo(dono);

        assertEquals(-5000 + 12345 - 6789, resposta.body.get("saldoTotalCentavos").asLong());
        assertEquals(-5000 + 12345 - 6789 - 1, resposta.body.get("saldoPrevistoFimMesCentavos").asLong(),
            "o pendente de 1 centavo entra inteiro no previsto do fim do mês");
        assertEquals(12345, resposta.body.get("receitasMesCentavos").asLong());
        assertEquals(6789 + 1, resposta.body.get("despesasMesCentavos").asLong());
        assertEquals(1, resposta.body.get("despesasPorCategoria").size());
        assertEquals(6790, resposta.body.get("despesasPorCategoria").get(0).get("centavos").asLong());
        assertEquals(1, resposta.body.get("proximasContas").size());
        assertEquals(1, resposta.body.get("proximasContas").get(0).get("valorCentavos").asLong());
    }

    @Test
    @DisplayName("RN-080 — o mês segue o hoje do servidor: 31/12 e 29/02/2028 (bissexto)")
    void mesSegueOHojeDoServidor() throws Exception {
        Conta dono = conta();
        long conta = criarConta(dono, "Corrente virada", 0, "2026-01-01");
        long receita = categoriaPadrao(dono, "RECEITA");
        long despesa = categoriaPadrao(dono, "DESPESA");
        lancar(dono, "RECEITA", 777, "2026-12-31", "2026-12-31", conta, receita, "Receita de dezembro");
        lancar(dono, "DESPESA", 555, "2027-01-01", "2027-01-01", conta, despesa, "Despesa de janeiro");
        try {
            relogio.ajustar("2026-12-31T12:00:00Z");
            var dezembro = resumo(dono);
            assertEquals("2026-12-31", dezembro.body.get("hoje").asString());
            assertEquals("2026-12-01", dezembro.body.get("mesInicio").asString());
            assertEquals("2026-12-31", dezembro.body.get("mesFim").asString());
            assertEquals(777, dezembro.body.get("receitasMesCentavos").asLong(),
                "só o lançamento de 31/12/2026 entra no mês de dezembro");
            assertEquals(0, dezembro.body.get("despesasMesCentavos").asLong(),
                "o lançamento de 01/01/2027 fica no mês seguinte");

            relogio.ajustar("2027-01-15T12:00:00Z");
            var janeiro = resumo(dono);
            assertEquals("2027-01-15", janeiro.body.get("hoje").asString());
            assertEquals("2027-01-01", janeiro.body.get("mesInicio").asString());
            assertEquals(0, janeiro.body.get("receitasMesCentavos").asLong(),
                "o lançamento de 31/12/2026 fica no mês anterior");
            assertEquals(555, janeiro.body.get("despesasMesCentavos").asLong(),
                "só o lançamento de 01/01/2027 entra no mês de janeiro");

            relogio.ajustar("2028-02-29T12:00:00Z");
            var bissexto = resumo(dono);
            assertEquals("2028-02-29", bissexto.body.get("hoje").asString());
            assertEquals("2028-02-01", bissexto.body.get("mesInicio").asString());
            assertEquals("2028-02-29", bissexto.body.get("mesFim").asString());
        } finally {
            relogio.ajustar(HOJE_FIXO);
        }
    }

    @Test
    @DisplayName("CA-isolamento/ADR-0005 — o resumo de um espaço não vê conta/lançamento/categoria de outro")
    void isolamentoEntreEspacos() throws Exception {
        Conta a = conta();
        long contaA = criarConta(a, "Corrente A", 100000, "2026-01-01");
        long despesa = categoriaPadrao(a, "DESPESA");
        long receita = categoriaPadrao(a, "RECEITA");
        lancar(a, "DESPESA", 70000, "2026-11-05", "2026-11-05", contaA, despesa, "Despesa A");
        lancar(a, "RECEITA", 1234, "2026-12-10", null, contaA, receita, "Receber de A");

        Conta b = conta();
        criarConta(b, "Corrente B", 300, "2026-01-01");

        var respostaA = resumo(a);
        var respostaB = resumo(b);

        assertEquals(30000, respostaA.body.get("saldoTotalCentavos").asLong());
        assertEquals(70000, respostaA.body.get("despesasMesCentavos").asLong());
        assertEquals(1, respostaA.body.get("proximasContas").size(),
            "a pendente futura de A é uma próxima conta");
        assertEquals("Receber de A", respostaA.body.get("proximasContas").get(0).get("descricao").asString());
        assertEquals(300, respostaB.body.get("saldoTotalCentavos").asLong(),
            "o lançamento de A não entra no total de B");
        assertEquals(0, respostaB.body.get("despesasMesCentavos").asLong());
        assertEquals(0, respostaB.body.get("despesasPorCategoria").size());
        assertEquals(0, respostaB.body.get("proximasContas").size(),
            "a pendente futura de A não aparece nas próximas contas de B");
        assertFalse(respostaB.body.toString().contains("Despesa A"));
        assertFalse(respostaB.body.toString().contains("Receber de A"));
    }

    @Test
    @DisplayName("D160/D165 — moeda corrompida no banco vira 500 genérico no resumo, nunca 422")
    void moedaCorrompidaFalhaCom500Generico() throws Exception {
        Conta dono = conta();
        long conta = criarConta(dono, "Corrente", 100000, "2026-01-01");
        assertEquals(1, jdbc.update("update contas_financeiras set moeda = 'XYZ' where id = ?", conta));

        var resposta = resumo(dono);

        assertEquals(500, resposta.status, String.valueOf(resposta.body));
        assertEquals("ERRO_INTERNO", resposta.body.get("code").asString());
        assertEquals("Erro interno. Tente novamente mais tarde.", resposta.body.get("message").asString());
        assertFalse(resposta.body.toString().contains("XYZ"), "o detalhe interno não vaza");
        assertTrue(resposta.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        assertNotNull(resposta.body.get("correlationId"));
    }
}
