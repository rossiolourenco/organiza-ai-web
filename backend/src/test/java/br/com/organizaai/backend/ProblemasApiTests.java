package br.com.organizaai.backend;

import br.com.organizaai.backend.config.ProblemasApi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regras de contrato (RC) da F0-T02 no helper central de erros, sem contexto Spring.
 * Os testes de propriedade usam amostras determinísticas: nenhuma dependência nova (RC-14).
 */
class ProblemasApiTests {

    private static final String BASE = "https://organizaai.evox.net.br/erros/";

    @Test
    @DisplayName("RC-02 — code padrão derivado do status dos erros legados")
    void rc02CodigoPadraoDerivadoDoStatus() {
        assertEquals("REQUISICAO_INVALIDA", ProblemasApi.codigoPadrao(400));
        assertEquals("NAO_AUTENTICADO", ProblemasApi.codigoPadrao(401));
        assertEquals("SEM_PERMISSAO", ProblemasApi.codigoPadrao(403));
        assertEquals("NAO_ENCONTRADO", ProblemasApi.codigoPadrao(404));
        assertEquals("METODO_NAO_PERMITIDO", ProblemasApi.codigoPadrao(405));
        assertEquals("CONFLITO", ProblemasApi.codigoPadrao(409));
        assertEquals("MIDIA_NAO_SUPORTADA", ProblemasApi.codigoPadrao(415));
        assertEquals("REGRA_DE_NEGOCIO", ProblemasApi.codigoPadrao(422));
        assertEquals("MUITAS_TENTATIVAS", ProblemasApi.codigoPadrao(429));
        assertEquals("ERRO_HTTP", ProblemasApi.codigoPadrao(418));
        assertEquals("ERRO_INTERNO", ProblemasApi.codigoPadrao(500));
        assertEquals("ERRO_INTERNO", ProblemasApi.codigoPadrao(503));
    }

    @Test
    @DisplayName("RC-03 — title fixo por code em pt-BR, com fallback genérico")
    void rc03TituloPorCodigoEFallback() {
        assertEquals("Dados inválidos", ProblemasApi.titulo("DADOS_INVALIDOS", 400));
        assertEquals("Requisição inválida", ProblemasApi.titulo("REQUISICAO_INVALIDA", 400));
        assertEquals("Não autenticado", ProblemasApi.titulo("NAO_AUTENTICADO", 401));
        assertEquals("Credenciais inválidas", ProblemasApi.titulo("CREDENCIAIS_INVALIDAS", 401));
        assertEquals("Acesso negado", ProblemasApi.titulo("SEM_PERMISSAO", 403));
        assertEquals("Conta indisponível", ProblemasApi.titulo("CONTA_INDISPONIVEL", 403));
        assertEquals("Não encontrado", ProblemasApi.titulo("NAO_ENCONTRADO", 404));
        assertEquals("Método não permitido", ProblemasApi.titulo("METODO_NAO_PERMITIDO", 405));
        assertEquals("Conflito", ProblemasApi.titulo("CONFLITO", 409));
        assertEquals("Mídia não suportada", ProblemasApi.titulo("MIDIA_NAO_SUPORTADA", 415));
        assertEquals("Regra de negócio", ProblemasApi.titulo("REGRA_DE_NEGOCIO", 422));
        assertEquals("Muitas tentativas", ProblemasApi.titulo("MUITAS_TENTATIVAS", 429));
        assertEquals("Erro interno", ProblemasApi.titulo("ERRO_INTERNO", 500));
        assertEquals("Erro", ProblemasApi.titulo("QUALQUER_COISA", 418));
        assertEquals("Erro interno", ProblemasApi.titulo("QUALQUER_COISA", 500));
    }

    @Test
    @DisplayName("RC-03 — título em branco cai no título fixo do code/status")
    void rc03TituloEmBrancoUsaFallback() {
        var problema = ProblemasApi.criar(418, "QUALQUER_COISA", "   ", "mensagem", "/api/x");
        assertEquals("Erro", problema.getTitle());
    }

    @Test
    @DisplayName("RC-01/RC-04 — propriedade: qualquer code válido gera type kebab-case e message=detail")
    void rc01Rc04TypeKebabEMessageIgualAoDetailEmAmostrasAleatorias() {
        Random random = new Random(20261128L);
        for (int i = 0; i < 500; i++) {
            String codigo = codigoAleatorio(random);
            int status = 400 + random.nextInt(200);
            String mensagem = "Mensagem " + i + " ção/acento? \"aspas\"";
            String instance = "/api/recurso/" + i;

            ProblemDetail problema = ProblemasApi.criar(status, codigo, null, mensagem, instance);

            assertEquals(status, problema.getStatus());
            assertEquals(codigo, problema.getProperties().get("code"));
            assertEquals(mensagem, problema.getProperties().get("message"));
            assertEquals(mensagem, problema.getDetail());
            assertEquals(BASE + codigo.toLowerCase(Locale.ROOT).replace('_', '-'),
                problema.getType().toString());
            assertEquals(instance, problema.getInstance().toString());
            assertFalse(problema.getTitle().isBlank());
            assertNull(problema.getProperties().get("errors"),
                "RC-06: criar() não adiciona errors[] sem campos");
        }
    }

    @Test
    @DisplayName("RC-06 — propriedade: errors[] preserva quantidade, ordena e não muta a entrada")
    void rc06CamposOrdenadosSemPerdaEmAmostrasAleatorias() {
        Random random = new Random(42L);
        List<String> campos = List.of("nome", "email", "senha", "itens[0].tarefaId",
            "itens[1].minutosEstimados", "_global");
        for (int rodada = 0; rodada < 200; rodada++) {
            int quantidade = 1 + random.nextInt(12);
            List<ProblemasApi.CampoErro> entrada = new ArrayList<>();
            for (int i = 0; i < quantidade; i++) {
                entrada.add(new ProblemasApi.CampoErro(
                    campos.get(random.nextInt(campos.size())), "mensagem " + random.nextInt(5)));
            }
            List<ProblemasApi.CampoErro> copia = new ArrayList<>(entrada);

            ProblemDetail problema = ProblemasApi.criar(400, "DADOS_INVALIDOS", "Dados inválidos",
                "Confira os campos informados.", "/api/x");
            ProblemasApi.adicionarCampos(problema, entrada);

            @SuppressWarnings("unchecked")
            List<ProblemasApi.CampoErro> armazenados =
                (List<ProblemasApi.CampoErro>) problema.getProperties().get("errors");
            assertEquals(copia, entrada, "entrada não pode ser mutada");
            assertEquals(quantidade, armazenados.size(), "nenhum erro pode ser descartado");
            List<ProblemasApi.CampoErro> esperados = new ArrayList<>(copia);
            esperados.sort((a, b) -> {
                int porCampo = a.campo().compareTo(b.campo());
                return porCampo != 0 ? porCampo : a.mensagem().compareTo(b.mensagem());
            });
            assertEquals(esperados, armazenados);
            assertThrows(UnsupportedOperationException.class,
                () -> armazenados.add(new ProblemasApi.CampoErro("x", "y")));
        }
    }

    @Test
    @DisplayName("RC-06 — campos nulos ou vazios não criam errors[]")
    void rc06SemCamposNaoCriaErrors() {
        ProblemDetail nulo = ProblemasApi.criar(400, "DADOS_INVALIDOS", "Dados inválidos",
            "Confira os campos informados.", "/api/x");
        ProblemasApi.adicionarCampos(nulo, null);
        assertNull(nulo.getProperties().get("errors"));

        ProblemDetail vazio = ProblemasApi.criar(400, "DADOS_INVALIDOS", "Dados inválidos",
            "Confira os campos informados.", "/api/x");
        ProblemasApi.adicionarCampos(vazio, List.of());
        assertNull(vazio.getProperties().get("errors"));
    }

    @Test
    @DisplayName("RC-07/RC-15 — correlationId só entra no problema quando presente")
    void rc07CorrelacaoOpcional() {
        ProblemDetail comCorrelacao = ProblemasApi.criar(500, "ERRO_INTERNO", "Erro interno",
            "Erro interno. Tente novamente mais tarde.", "/api/x");
        ProblemasApi.adicionarCorrelacao(comCorrelacao, "8f14e45f-ceea-4b1e-9a0e-2b7c1c1d9c11");
        assertEquals("8f14e45f-ceea-4b1e-9a0e-2b7c1c1d9c11",
            comCorrelacao.getProperties().get("correlationId"));

        ProblemDetail semCorrelacao = ProblemasApi.criar(500, "ERRO_INTERNO", "Erro interno",
            "Erro interno. Tente novamente mais tarde.", "/api/x");
        ProblemasApi.adicionarCorrelacao(semCorrelacao, "  ");
        assertNull(semCorrelacao.getProperties().get("correlationId"));
    }

    @Test
    @DisplayName("RC-13 — código de produção não volta a devolver Map.of(\"message\", ...)")
    void rc13CodigoDeProducaoNaoUsaMapOfMessage() throws IOException {
        Path raiz = Path.of("src", "main", "java");
        if (!Files.isDirectory(raiz)) {
            raiz = Path.of("backend", "src", "main", "java");
        }
        assertTrue(Files.isDirectory(raiz), "diretório de produção não encontrado: " + raiz);

        Pattern proibido = Pattern.compile("Map\\.of\\s*\\(\\s*\"message\"");
        List<String> violacoes = new ArrayList<>();
        try (var arquivos = Files.walk(raiz)) {
            for (Path arquivo : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
                String texto = Files.readString(arquivo, StandardCharsets.UTF_8);
                Matcher matcher = proibido.matcher(texto);
                if (matcher.find()) {
                    violacoes.add(raiz.relativize(arquivo).toString());
                }
            }
        }
        assertTrue(violacoes.isEmpty(),
            "RC-13: use o helper central ou ErroDominio; violações em " + violacoes);
    }

    /** Gera um code em UPPER_SNAKE_CASE, como os codes públicos do contrato. */
    private static String codigoAleatorio(Random random) {
        int partes = 1 + random.nextInt(4);
        StringBuilder codigo = new StringBuilder();
        for (int parte = 0; parte < partes; parte++) {
            if (parte > 0) {
                codigo.append('_');
            }
            codigo.append((char) ('A' + random.nextInt(26)));
            int resto = random.nextInt(6);
            for (int i = 0; i < resto; i++) {
                codigo.append(random.nextBoolean()
                    ? (char) ('A' + random.nextInt(26))
                    : (char) ('0' + random.nextInt(10)));
            }
        }
        return codigo.toString();
    }
}
