package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.CategoriaArquivadaException;
import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraCriacaoRequest;
import br.com.organizaai.backend.financas.service.CategoriaFinanceiraService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02 — concorrência das escritas de categoria com duas requisições reais.
 *
 * <p>O {@code @Version} decide a corrida do {@code PUT}: as duas enviam a versão 0 e só uma grava; a perdedora
 * recebe 409 {@code CONFLITO_CONCORRENCIA} (RN-103), nunca 200 com perda silenciosa nem 500. A unicidade de
 * nome de filha é decidida pelo índice da V010/Hibernate, traduzido para 409 {@code CATEGORIA_DUPLICADA}.
 * Arquivar/excluir são idempotentes ou conflitam (409/404), também sem 500.</p>
 *
 * <p>A corrida arquivar raiz × criar filha é provada com travas reais: o arquivamento segura a linha da raiz
 * ({@code PESSIMISTIC_WRITE}) enquanto a criação tenta a trava de leitura do pai; a criação só prossegue depois
 * do commit e enxerga a raiz arquivada (409), sem filha ativa sob raiz arquivada.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:categorias_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=10000",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class CategoriasFinanceirasConcorrenciaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CategoriaFinanceiraService categoriaService;

    @Autowired
    PlatformTransactionManager gerenciadorTransacoes;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Sessao(String token, long usuarioId, long espacoId) {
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

    Sessao sessao() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Concorrência Categorias", "email", email, "senha", "Senha-atual-2026"),
            null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        String token = login.body.get("token").asString();
        var espaco = call("GET", "/financas/espaco", null, token, null);
        assertEquals(200, espaco.status, "primeiro acesso cria o espaço pessoal");
        return new Sessao(token, login.body.get("id").asLong(), espaco.body.get("id").asLong());
    }

    String token() throws Exception {
        return sessao().token();
    }

    static void aguardar(CountDownLatch sinal, String etapa) {
        try {
            if (!sinal.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("tempo esgotado esperando " + etapa);
            }
        } catch (InterruptedException interrompida) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrompido esperando " + etapa, interrompida);
        }
    }

    long criarRaiz(String token, String nome) throws Exception {
        var criada = call("POST", "/financas/categorias", Map.of(
            "nome", nome, "natureza", "DESPESA"), token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    List<Resultado> duasEscritas(String token, String metodo, String path, Object corpo, String chave,
                                 boolean chavePorPedido) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (int pedido = 0; pedido < 2; pedido++) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return call(metodo, path, corpo, token,
                        chavePorPedido ? UUID.randomUUID().toString() : chave);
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
    @DisplayName("RC-03/CA9 — duas criações da mesma filha: uma 201, a outra 409 CATEGORIA_DUPLICADA")
    void criacaoDuplicadaConcorrenteNaoDuplica() throws Exception {
        String token = token();
        long paiId = criarRaiz(token, "Raiz da corrida");
        Map<String, Object> corpo = Map.of(
            "nome", "Filha da corrida", "natureza", "DESPESA", "categoriaPaiId", paiId);

        var resultados = duasEscritas(token, "POST", "/financas/categorias", corpo, null, true);

        assertEquals(List.of(201, 409), status(resultados), "uma criação vence, a outra conflita");
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertTrue(resultados.stream().anyMatch(r -> r.status == 409
            && "CATEGORIA_DUPLICADA".equals(r.body.get("code").asString())), "código do conflito");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where categoria_pai_id = ? and nome = ?",
            Integer.class, paiId, "Filha da corrida"));
    }

    @Test
    @DisplayName("RN-103/CA5 — dois PUTs com a mesma versão: um grava, o outro recebe 409 (sem 500)")
    void putConcorrenteUmGravaEOutroRecebe409() throws Exception {
        String token = token();
        long id = criarRaiz(token, "Categoria da corrida PUT");
        Map<String, Object> corpo = Map.of(
            "nome", "Categoria editada na corrida", "versao", 0);

        var resultados = duasEscritas(token, "PUT", "/financas/categorias/" + id, corpo, null, false);

        assertEquals(List.of(200, 409), status(resultados), "um PUT vence, o outro conflita");
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where entidade = 'CATEGORIA_FINANCEIRA'"
                + " and operacao = 'ALTERAR' and entidade_id = ?", Integer.class, id),
            "só a vencedora escreve a trilha");
        assertEquals(1, jdbc.queryForObject(
            "select versao from categorias_financeiras where id = ?", Integer.class, id));
    }

    @Test
    @DisplayName("RF-08 — dois arquivamentos: sem 500, estado final arquivado e uma única trilha")
    void arquivamentoConcorrenteNaoVira500() throws Exception {
        String token = token();
        long id = criarRaiz(token, "Categoria da corrida arquivar");

        var resultados = duasEscritas(token, "POST", "/financas/categorias/" + id + "/arquivar", null, null,
            false);

        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertTrue(resultados.stream().allMatch(r -> r.status == 200 || r.status == 409),
            "as respostas são 200 (idempotente) ou 409: " + status(resultados));
        assertTrue(jdbc.queryForObject(
            "select arquivado_em is not null from categorias_financeiras where id = ?", Boolean.class, id));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where entidade = 'CATEGORIA_FINANCEIRA'"
                + " and operacao = 'ALTERAR' and entidade_id = ?", Integer.class, id),
            "a arquivada uma vez gera uma única trilha");
    }

    @Test
    @DisplayName("RF-07 — duas exclusões: uma 204, a outra 404/409 (sem 500) e uma única trilha EXCLUIR")
    void exclusaoConcorrenteNaoVira500() throws Exception {
        String token = token();
        long id = criarRaiz(token, "Categoria da corrida excluir");

        var resultados = duasEscritas(token, "DELETE", "/financas/categorias/" + id, null, null, false);

        List<Integer> status = status(resultados);
        assertEquals(1, status.stream().filter(s -> s == 204).count(), "uma exclusão vence: " + status);
        assertTrue(status.stream().allMatch(s -> s == 204 || s == 404 || s == 409),
            "a perdedora é 404/409: " + status);
        assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where id = ?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where entidade = 'CATEGORIA_FINANCEIRA'"
                + " and operacao = 'EXCLUIR' and entidade_id = ?", Integer.class, id),
            "só a vencedora registra a exclusão");
    }

    @Test
    @DisplayName("RF-08/RN-070 — arquivar a raiz serializa com a criação de filha: a filha não nasce sob raiz arquivada")
    void arquivamentoDaRaizBloqueiaCriacaoDeFilhaNaCorrida() throws Exception {
        Sessao sessao = sessao();
        long raizId = criarRaiz(sessao.token(), "Raiz da corrida arquivar/criar");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        CountDownLatch arquivamentoTravou = new CountDownLatch(1);
        CountDownLatch criacaoTentou = new CountDownLatch(1);
        try {
            Future<?> arquivamento = executor.submit(() -> {
                aguardar(inicio, "início do arquivamento");
                new TransactionTemplate(gerenciadorTransacoes).executeWithoutResult(status -> {
                    categoriaService.definirArquivamento(sessao.usuarioId(), sessao.espacoId(), raizId, true);
                    arquivamentoTravou.countDown();
                    aguardar(criacaoTentou, "tentativa de criação da filha");
                    try {
                        // Mantém a transação (e a trava de escrita) aberta enquanto a criação tenta o pai.
                        Thread.sleep(400);
                    } catch (InterruptedException interrompida) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("arquivamento interrompido", interrompida);
                    }
                });
                return null;
            });
            Future<Throwable> criacao = executor.submit(() -> {
                aguardar(inicio, "início da criação");
                aguardar(arquivamentoTravou, "trava do arquivamento");
                criacaoTentou.countDown();
                try {
                    categoriaService.criar(sessao.usuarioId(), sessao.espacoId(),
                        new CategoriaFinanceiraCriacaoRequest("Filha da corrida arquivar/criar", "DESPESA",
                            raizId, null, null));
                    return null;
                } catch (Throwable falha) {
                    return falha;
                }
            });

            inicio.countDown();
            arquivamento.get(30, TimeUnit.SECONDS);
            Throwable falhaDaCriacao = criacao.get(30, TimeUnit.SECONDS);

            assertInstanceOf(CategoriaArquivadaException.class, falhaDaCriacao,
                "a criação espera o commit e enxerga a raiz arquivada: " + falhaDaCriacao);
            assertEquals(0, jdbc.queryForObject(
                "select count(*) from categorias_financeiras where categoria_pai_id = ?",
                Integer.class, raizId), "nenhuma filha ativa sob raiz arquivada");
            assertTrue(jdbc.queryForObject(
                "select arquivado_em is not null from categorias_financeiras where id = ?",
                Boolean.class, raizId), "a raiz termina arquivada");
        } finally {
            executor.shutdownNow();
        }
    }
}
