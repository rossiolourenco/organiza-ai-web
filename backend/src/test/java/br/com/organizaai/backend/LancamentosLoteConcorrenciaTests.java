package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dto.AcaoLoteLancamentoRequest;
import br.com.organizaai.backend.financas.dto.ItemAcaoLoteRequest;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.service.AuditoriaFinanceiraService;
import br.com.organizaai.backend.financas.service.LancamentoFinanceiroLoteService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * F1-T06/RN-103/CA7 — a corrida real do {@code @Version} no flush do lote vira 409, sem aplicação parcial.
 *
 * <p>O teste roda o serviço dentro de um {@code TransactionTemplate} com um delegado do repositório: depois do
 * primeiro {@code findByIdAndEspacoId}, uma transação {@code REQUIRES_NEW} incrementa a versão do lançamento,
 * exatamente como outra sessão faria entre o carregamento e o flush. O Hibernate então tenta o
 * {@code UPDATE ... WHERE versao = 0}, não encontra a linha e o serviço traduz para
 * {@code CONFLITO_CONCORRENCIA}; a transação do lote é desfeita (nenhum {@code pagoEm}/versão/trilha do lote
 * fica). A prova em PostgreSQL real é o cenário de lote do {@code PostgresIntegrationTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_lote_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosLoteConcorrenciaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transacoes;

    @Autowired
    LancamentoFinanceiroRepository lancamentos;

    @Autowired
    CategoriaFinanceiraRepository categorias;

    @Autowired
    ContextoEspacoRls contextoRls;

    @Autowired
    AuditoriaFinanceiraService auditoria;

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
            Map.of("nome", "DEMO Lote Corrida", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome) throws Exception {
        var resposta = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarCategoria(Conta conta, String nome) throws Exception {
        var resposta = call("POST", "/financas/categorias", Map.of(
            "nome", nome, "natureza", "DESPESA"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarLancamento(Conta conta, long contaId, long categoriaId, long valor) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", "DESPESA");
        dados.put("descricao", "Lançamento da corrida");
        dados.put("valorCentavos", valor);
        dados.put("data", "2026-11-29");
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        var resposta = call("POST", "/financas/lancamentos", dados, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int trilha(long espacoId) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId);
    }

    /** Delega ao repositório real e, na primeira busca por id, simula outra sessão commitando a versão. */
    LancamentoFinanceiroRepository repositorioComCorrida(long primeiro, TransactionTemplate outraSessao) {
        AtomicBoolean jaAlterou = new AtomicBoolean();
        return (LancamentoFinanceiroRepository) Proxy.newProxyInstance(
            LancamentoFinanceiroRepository.class.getClassLoader(),
            new Class<?>[] {LancamentoFinanceiroRepository.class},
            (proxy, metodo, argumentos) -> {
                Object resultado;
                try {
                    resultado = metodo.invoke(lancamentos, argumentos);
                } catch (InvocationTargetException falha) {
                    throw falha.getCause();
                }
                if ("findByIdAndEspacoId".equals(metodo.getName())
                    && resultado instanceof Optional<?> encontrado && encontrado.isPresent()
                    && jaAlterou.compareAndSet(false, true)) {
                    outraSessao.executeWithoutResult(status -> jdbc.update(
                        "update lancamentos set versao = versao + 1 where id = ?", primeiro));
                }
                return resultado;
            });
    }

    @Test
    @DisplayName("RN-103/CA7 — versão alterada entre o load e o flush: 409 e nenhum efeito do lote")
    void corridaNoFlushVira409SemEfeito() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta corrida lote");
        long categoria = criarCategoria(conta, "Categoria corrida lote");
        long primeiro = criarLancamento(conta, contaId, categoria, 1000);
        long segundo = criarLancamento(conta, contaId, categoria, 2000);
        long espaco = espacoDe(conta.id);
        int trilhaAntes = trilha(espaco);

        TransactionTemplate outraSessao = new TransactionTemplate(transacoes);
        outraSessao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        LancamentoFinanceiroLoteService servico = new LancamentoFinanceiroLoteService(
            repositorioComCorrida(primeiro, outraSessao), categorias, contextoRls, auditoria);
        AcaoLoteLancamentoRequest pedido = new AcaoLoteLancamentoRequest("MARCAR_PAGO",
            LocalDate.of(2026, 11, 30), null,
            List.of(new ItemAcaoLoteRequest(primeiro, 0), new ItemAcaoLoteRequest(segundo, 0)));

        ConflitoConcorrenciaException erro = assertThrows(ConflitoConcorrenciaException.class,
            () -> new TransactionTemplate(transacoes).executeWithoutResult(
                status -> servico.executar(conta.id, espaco, pedido)));

        assertEquals("CONFLITO_CONCORRENCIA", erro.codigo());
        assertEquals(409, erro.status());
        assertEquals(1, jdbc.queryForObject("select versao from lancamentos where id = ?",
            Integer.class, primeiro), "a versão da outra sessão permanece");
        assertNull(jdbc.queryForObject("select pago_em from lancamentos where id = ?",
            LocalDate.class, primeiro), "o lote não pagou o primeiro");
        assertEquals(0, jdbc.queryForObject("select versao from lancamentos where id = ?",
            Integer.class, segundo), "o segundo não mudou");
        assertNull(jdbc.queryForObject("select pago_em from lancamentos where id = ?",
            LocalDate.class, segundo), "o segundo não foi pago");
        assertEquals(trilhaAntes, trilha(espaco), "o lote perdedor não grava trilha");
    }
}
