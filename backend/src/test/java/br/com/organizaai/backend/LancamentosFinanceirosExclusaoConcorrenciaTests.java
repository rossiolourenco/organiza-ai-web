package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03 — concorrência entre editar e excluir o mesmo lançamento (RN-103, CA4/CA14).
 *
 * <p>O {@code DELETE} carrega o lançamento, chama {@code delete} e faz {@code flush}: o {@code @Version} entra no
 * {@code WHERE} do {@code DELETE}. Se outra transação gravou uma edição entre o carregamento e o {@code flush}, o
 * {@code DELETE} afeta zero linhas, o Hibernate lança {@code OptimisticLockingFailureException} e o serviço traduz
 * para <b>409 {@code CONFLITO_CONCORRENCIA}</b> — nunca 204 em cima da edição alheia nem 500.</p>
 *
 * <p>A barreira é colocada no próprio repositório (decorador {@code @Primary} que delega ao repositório Spring
 * Data): a thread da exclusão para <b>depois</b> do carregamento e <b>antes</b> do {@code delete}, a edição
 * concorrente é confirmada e só então a exclusão segue. Sem {@code sleep} e com ordem determinística, o teste
 * prova o caminho do serviço de ponta a ponta (HTTP 409), inclusive a ausência de trilha {@code EXCLUIR} na
 * perdedora.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_exclusao_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
@Import(LancamentosFinanceirosExclusaoConcorrenciaTests.BarreiraConfig.class)
class LancamentosFinanceirosExclusaoConcorrenciaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Barreira barreira;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    /** Barreira entre o carregamento e o {@code delete} do repositório (usada só pela thread da exclusão). */
    static class Barreira {
        final CountDownLatch chegouAoDelete = new CountDownLatch(1);
        final CountDownLatch podeExcluir = new CountDownLatch(1);
        final AtomicBoolean armada = new AtomicBoolean(false);

        void armar() {
            armada.set(true);
        }

        void bloquear() throws InterruptedException {
            if (!armada.compareAndSet(true, false)) {
                return;
            }
            chegouAoDelete.countDown();
            if (!podeExcluir.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("A edição concorrente não liberou a exclusão.");
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class BarreiraConfig {

        @Bean
        Barreira barreira() {
            return new Barreira();
        }

        /**
         * Decorador transparente do repositório: a exclusão só segue depois que a edição concorrente confirmar.
         * Atende a interface (que estende {@code JpaRepository}) por proxy dinâmico, sem tocar no código de
         * produção.
         */
        @Bean
        @Primary
        LancamentoFinanceiroRepository lancamentosComBarreira(
            @Qualifier("lancamentoFinanceiroRepository") LancamentoFinanceiroRepository real, Barreira barreira) {
            return (LancamentoFinanceiroRepository) Proxy.newProxyInstance(
                LancamentoFinanceiroRepository.class.getClassLoader(),
                new Class<?>[] {LancamentoFinanceiroRepository.class},
                (proxy, metodo, argumentos) -> {
                    if ("delete".equals(metodo.getName()) && argumentos != null && argumentos.length == 1) {
                        barreira.bloquear();
                    }
                    try {
                        return metodo.invoke(real, argumentos);
                    } catch (InvocationTargetException falha) {
                        throw falha.getCause();
                    }
                });
        }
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
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Exclusão Concorrente", "email", email, "senha", "Senha-atual-2026"),
            null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", "Conta da exclusão", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    long criarCategoria(Conta conta) throws Exception {
        var criada = call("POST", "/financas/categorias", Map.of(
            "nome", "Categoria da exclusão", "natureza", "DESPESA"), conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    long criarLancamento(Conta conta, long contaId, long categoriaId) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", "DESPESA");
        dados.put("descricao", "Exclusão concorrente");
        dados.put("valorCentavos", 1000);
        dados.put("data", "2026-11-29");
        dados.put("pagoEm", "2026-11-29");
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        var criado = call("POST", "/financas/lancamentos", dados, conta.token, UUID.randomUUID().toString());
        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        return criado.body.get("id").asLong();
    }

    @Test
    @DisplayName("RN-103/CA4 — edição vence a corrida e a exclusão perdedora recebe 409 (sem 500 e sem trilha)")
    void exclusaoPerdedoraRecebe409SemTrilha() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta);
        long categoriaId = criarCategoria(conta);
        long id = criarLancamento(conta, contaId, categoriaId);
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, conta.id);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and operacao = 'EXCLUIR'",
            Integer.class, espacoId));

        barreira.armar();
        ExecutorService executor = Executors.newFixedThreadPool(1);
        try {
            Future<Resultado> exclusao = executor.submit(() -> call("DELETE",
                "/financas/lancamentos/" + id, null, conta.token, null));
            assertTrue(barreira.chegouAoDelete.await(30, TimeUnit.SECONDS),
                "a exclusão precisa chegar ao repositório antes do commit da edição");

            // Edição concorrente (outra conexão/transação) entre o carregamento e o DELETE: a versão sobe para 1.
            assertEquals(1, jdbc.update("update lancamentos set versao = versao + 1,"
                + " descricao = 'Editado na concorrência', atualizado_em = now() where id = ?", id));

            barreira.podeExcluir.countDown();
            Resultado resultado = exclusao.get(30, TimeUnit.SECONDS);

            assertEquals(409, resultado.status, resultado.body == null ? "" : resultado.body.toString());
            assertNotNull(resultado.body, "o 409 devolve Problem Details");
            assertEquals("CONFLITO_CONCORRENCIA", resultado.body.get("code").asString());
            assertEquals("O lançamento foi alterado por outra sessão. Recarregue e tente novamente.",
                resultado.body.get("message").asString());
            assertTrue(resultado.status < 500, "a corrida nunca vira 500");
            assertEquals(1, jdbc.queryForObject("select count(*) from lancamentos where id = ?",
                Integer.class, id), "a exclusão perdedora não apagou a linha editada");
            assertEquals("Editado na concorrência", jdbc.queryForObject(
                "select descricao from lancamentos where id = ?", String.class, id));
            assertEquals(1, jdbc.queryForObject("select versao from lancamentos where id = ?",
                Integer.class, id));
            assertEquals(0, jdbc.queryForObject(
                "select count(*) from auditoria_financeira where espaco_id = ?"
                    + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR'",
                Integer.class, espacoId), "a perdedora não escreve trilha de exclusão");
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from auditoria_financeira where espaco_id = ? and entidade ="
                    + " 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'", Integer.class, espacoId));
            List<String> operacoes = jdbc.queryForList(
                "select operacao from auditoria_financeira where espaco_id = ?"
                    + " and entidade = 'LANCAMENTO_FINANCEIRO' order by id",
                String.class, espacoId);
            assertEquals(List.of("CRIAR"), operacoes, "nenhuma trilha ALTERAR/EXCLUIR da perdedora");
            assertFalse(resultado.body.has("stackTrace"));
        } finally {
            executor.shutdownNow();
        }
    }
}
