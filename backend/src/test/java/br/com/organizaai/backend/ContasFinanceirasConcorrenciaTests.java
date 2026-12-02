package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01 — concorrência das escritas de conta: exclusão, PUT e arquivamento com duas transações reais.
 *
 * <p>O {@code @Version} decide a corrida: duas requisições carregam a mesma versão e só uma grava; a perdedora
 * recebe 409 {@code CONFLITO_CONCORRENCIA} (RN-103), nunca 200 com perda silenciosa nem 500. O proxy de teste
 * (via {@link BeanPostProcessor}) delega ao repositório real e segura as duas transações logo depois do
 * carregamento, tornando o cenário determinístico; a exclusão também tem um caso com o {@code delete} falhando
 * direto no repositório.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:contas_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ContasFinanceirasConcorrenciaTests {

    /** Marca o proxy de teste para o {@link BeanPostProcessor} não envolver o próprio envoltório. */
    interface RepositorioDeTeste {
    }

    /** Estado compartilhado entre as requisições do teste e o proxy do repositório. */
    static final class Coordenador {
        private AtomicInteger chegadas = new AtomicInteger();
        private CountDownLatch ambos = new CountDownLatch(1);
        volatile boolean esperarAsDuas;
        volatile boolean falharDelete;

        void reiniciar() {
            chegadas = new AtomicInteger();
            ambos = new CountDownLatch(1);
            esperarAsDuas = false;
            falharDelete = false;
        }

        void chegou() {
            if (!esperarAsDuas) {
                return;
            }
            if (chegadas.incrementAndGet() >= 2) {
                ambos.countDown();
            }
            try {
                if (!ambos.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                        "as duas transações precisam carregar a conta antes de gravar");
                }
            } catch (InterruptedException interrompida) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("barreira interrompida", interrompida);
            }
        }
    }

    static final Coordenador COORDENADOR = new Coordenador();

    @TestConfiguration
    static class RepositorioCoordenadoConfig {

        @Bean
        static BeanPostProcessor envolverContas() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String nome) {
                    if (bean instanceof ContaFinanceiraRepository repo
                        && !(bean instanceof RepositorioDeTeste)) {
                        return criarProxy(repo);
                    }
                    return bean;
                }
            };
        }
    }

    static ContaFinanceiraRepository criarProxy(ContaFinanceiraRepository real) {
        return (ContaFinanceiraRepository) Proxy.newProxyInstance(
            ContaFinanceiraRepository.class.getClassLoader(),
            new Class<?>[] {ContaFinanceiraRepository.class, RepositorioDeTeste.class},
            (proxy, metodo, argumentos) -> {
                if ("findByIdAndEspacoId".equals(metodo.getName())) {
                    Object resultado = invocar(real, metodo, argumentos);
                    COORDENADOR.chegou();
                    return resultado;
                }
                if ("delete".equals(metodo.getName()) && COORDENADOR.falharDelete) {
                    throw new OptimisticLockingFailureException("simula versão perdida no delete");
                }
                return invocar(real, metodo, argumentos);
            });
    }

    static Object invocar(ContaFinanceiraRepository real, Method metodo, Object[] argumentos) throws Throwable {
        try {
            return metodo.invoke(real, argumentos);
        } catch (InvocationTargetException falha) {
            throw falha.getCause();
        }
    }

    @BeforeEach
    void reiniciarCoordenador() {
        COORDENADOR.reiniciar();
    }

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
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

    String token() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Concorrência", "email", email, "senha", "Senha-atual-2026"), null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return login.body.get("token").asString();
    }

    long criarConta(String token) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", "Conta concorrente", "tipo", "CORRENTE", "saldoInicialCentavos", 1000,
            "dataSaldoInicial", "2026-11-01"), token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    List<Resultado> duasEscritas(String token, String metodo, String path, Object corpo) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (int pedido = 0; pedido < 2; pedido++) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return call(metodo, path, corpo, token, null);
                }));
            }
            inicio.countDown();
            List<Resultado> resultados = new ArrayList<>();
            for (Future<Resultado> futuro : futuros) {
                resultados.add(futuro.get(30, TimeUnit.SECONDS));
            }
            return resultados;
        } finally {
            executor.shutdownNow();
        }
    }

    static List<Integer> status(List<Resultado> resultados) {
        List<Integer> status = new ArrayList<>();
        resultados.forEach(resultado -> status.add(resultado.status));
        Collections.sort(status);
        return status;
    }

    @Test
    @DisplayName("RN-103/CA3 — dois PUTs com a mesma versão: um grava, o outro recebe 409 (sem 500)")
    void putConcorrenteUmGravaEOutroRecebe409() throws Exception {
        String token = token();
        long id = criarConta(token);
        COORDENADOR.esperarAsDuas = true;

        var resultados = duasEscritas(token, "PUT", "/financas/contas/" + id, Map.of(
            "nome", "Conta concorrente editada", "tipo", "CORRENTE", "saldoInicialCentavos", 2000,
            "dataSaldoInicial", "2026-11-01", "versao", 0));

        assertEquals(List.of(200, 409), status(resultados), "um PUT vence, o outro conflita");
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where entidade = 'CONTA_FINANCEIRA'"
                + " and operacao = 'ALTERAR' and entidade_id = ?", Integer.class, id),
            "só a vencedora escreve a trilha");
        assertEquals(1, jdbc.queryForObject(
            "select versao from contas_financeiras where id = ?", Integer.class, id));
    }

    @Test
    @DisplayName("RN-103/CA4 — dois arquivamentos: um 200, o outro 409 (sem 500)")
    void arquivamentoConcorrenteUmGravaEOutroRecebe409() throws Exception {
        String token = token();
        long id = criarConta(token);
        COORDENADOR.esperarAsDuas = true;

        var resultados = duasEscritas(token, "POST", "/financas/contas/" + id + "/arquivar", null);

        assertEquals(List.of(200, 409), status(resultados), "um arquivamento vence, o outro conflita");
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertTrue(jdbc.queryForObject(
            "select arquivado_em is not null from contas_financeiras where id = ?", Boolean.class, id));
    }

    @Test
    @DisplayName("RF-07 — duas exclusões: uma 204, a outra 409 (sem 500) e a conta sai uma única vez")
    void exclusaoConcorrenteNaoVira500() throws Exception {
        String token = token();
        long id = criarConta(token);
        COORDENADOR.esperarAsDuas = true;

        var resultados = duasEscritas(token, "DELETE", "/financas/contas/" + id, null);

        assertEquals(List.of(204, 409), status(resultados), "uma exclusão vence, a outra conflita");
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from contas_financeiras where id = ?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where entidade = 'CONTA_FINANCEIRA'"
                + " and operacao = 'EXCLUIR' and entidade_id = ?", Integer.class, id),
            "só a vencedora registra a exclusão");
    }

    @Test
    @DisplayName("RF-07 — falha do repositório no DELETE é 409 CONFLITO_CONCORRENCIA, não 500")
    void deleteComConflitoDoRepositorioVira409() throws Exception {
        String token = token();
        long id = criarConta(token);
        COORDENADOR.falharDelete = true;

        var resultado = call("DELETE", "/financas/contas/" + id, null, token, null);

        assertEquals(409, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("CONFLITO_CONCORRENCIA", resultado.body.get("code").asString());
        assertFalse(resultado.body.has("stack"), "Problem Details sem detalhe interno");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from contas_financeiras where id = ?", Integer.class, id),
            "a conta não foi apagada pela transação perdedora");
    }
}
