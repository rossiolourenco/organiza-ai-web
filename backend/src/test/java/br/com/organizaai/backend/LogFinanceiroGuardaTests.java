package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/RF-13/I6 — guarda estática de log financeiro.
 *
 * <p>A trilha de lançamento grava descrição e valor no banco; eles não podem vazar para log. Esta guarda varre o
 * código de produção do pacote {@code financas} <b>e o handler de erro do núcleo</b> ({@code config/ErrosApi}) e
 * reprova qualquer chamada de log/impressão que mencione valor, descrição, saldo, e-mail, senha, token, IP ou
 * user-agent — exatamente os dados que a F1-T03 passou a manipular. Também confere que o SQL/parâmetros continuam
 * fora do log ({@code show-sql=false}/{@code format_sql=false}).</p>
 *
 * <p>A varredura é por <b>instrução</b>, não por linha: uma chamada de log multilinha (parênteses desbalanceados)
 * é unida antes da checagem, para o termo proibido não escapar por estar na continuação. Parênteses dentro de
 * string, char, text block e comentário de linha não contam, então um {@code text block} de SQL não gruda na
 * instrução seguinte.</p>
 */
class LogFinanceiroGuardaTests {

    private static final Path FINANCAS = Path.of("src", "main", "java", "br", "com", "organizaai", "backend",
        "financas");

    /** Handler de erro do núcleo: também loga, também precisa ficar fora do dado financeiro. */
    private static final Path ERROS_DO_NUCLEO = Path.of("src", "main", "java", "br", "com", "organizaai",
        "backend", "config", "ErrosApi.java");

    private static final Path PROPERTIES = Path.of("src", "main", "resources", "application.properties");

    /** Chamadas que podem carregar dado para o log/saída padrão (`log`, `logger`, `LOGGER`). */
    private static final Pattern CHAMADA = Pattern.compile(
        "(?i)\\b((log|logger)\\s*\\.\\s*(trace|debug|info|warn|error)|system\\s*\\.\\s*(out|err)"
            + "|printstacktrace)\\b");

    /**
     * Termos que não podem aparecer numa instrução de log do módulo.
     *
     * <p>Cobre também as formas que a primeira versão deixava passar: sufixo/camelCase ({@code valorCentavos}),
     * acessores ({@code getDescricao}/{@code getValor}) e o campo {@code logger}. Para IP, aceita {@code ip},
     * {@code getIp}, {@code enderecoIp} e {@code ipAddress} sem casar palavras como "participar" ou "script"
     * (as alternativas de camelCase são sensíveis à caixa de propósito).</p>
     */
    private static final Pattern TERMO_PROIBIDO = Pattern.compile(
        "(?i)(\\w*(valor|descri[cç][aã]o|saldo|email|senha|token|useragent|user_agent)\\w*"
            + "|\\be-?mail\\w*|\\bip\\b|(?-i:\\bip[A-Z]\\w*)|(?-i:\\w*Ip\\b))");

    @Test
    @DisplayName("RF-13/I6 — nenhum log do pacote financas menciona valor/descrição/saldo/e-mail/senha/token/IP/UA")
    void nenhumLogFinanceiroVazaDado() throws IOException {
        List<String> violacoes = new ArrayList<>();
        try (Stream<Path> arquivos = Files.walk(FINANCAS)) {
            for (Path arquivo : arquivos.filter(caminho -> caminho.toString().endsWith(".java")).toList()) {
                violacoes.addAll(proibidas(arquivo));
            }
        }

        assertTrue(violacoes.isEmpty(),
            "log financeiro não pode conter valor/descrição/saldo/e-mail/senha/token/IP/UA:\n"
                + String.join("\n", violacoes));
    }

    @Test
    @DisplayName("RF-13/I6 — o handler de erro do núcleo também fica fora de dado financeiro")
    void handlerDoNucleoNaoVazaDadoFinanceiro() throws IOException {
        assertTrue(Files.isRegularFile(ERROS_DO_NUCLEO),
            "handler de erro do núcleo ausente: " + ERROS_DO_NUCLEO.toAbsolutePath());
        List<String> violacoes = proibidas(ERROS_DO_NUCLEO);
        assertTrue(violacoes.isEmpty(), "log do núcleo não pode conter dado financeiro:\n"
            + String.join("\n", violacoes));
        assertFalse(instrucoes("log.error(\"falha ao gravar {}\", descricao);").isEmpty(),
            "a guarda do núcleo não é vazia");
    }

    @Test
    @DisplayName("RF-13 — a guarda não é vazia: reprova um log sintético e aprova um log neutro")
    void guardaTemControlePositivo() {
        assertFalse(instrucoes("log.info(\"valor {}\", valor);").isEmpty(),
            "o controle positivo precisa reprovar valor");
        assertFalse(instrucoes("log.error(\"falha para {} com descrição\", email);").isEmpty(),
            "o controle positivo precisa reprovar descrição/e-mail");
        assertTrue(instrucoes("log.info(\"expurgo concluído: {} linhas\", total);").isEmpty(),
            "um log neutro (contagem) é permitido");
    }

    @Test
    @DisplayName("A7/RF-13 — a guarda pega camelCase, acessores e o campo logger")
    void guardaPegaFormasAmpliadas() {
        assertFalse(instrucoes("log.info(\"valor {}\", valorCentavos);").isEmpty(),
            "valorCentavos (sufixo/camelCase) precisa reprovar");
        assertFalse(instrucoes("log.info(\"edição {}\", lancamento.getDescricao());").isEmpty(),
            "getDescricao (acessor) precisa reprovar");
        assertFalse(instrucoes("log.info(\"saldo {}\", getSaldo());").isEmpty(),
            "getSaldo (acessor) precisa reprovar");
        assertFalse(instrucoes("logger.info(\"valor {}\", valorCentavos);").isEmpty(),
            "o campo logger também é chamada de log");
        assertFalse(instrucoes("LOGGER.error(\"ip {}\", getIp());").isEmpty(),
            "LOGGER e getIp precisam reprovar");
        assertFalse(instrucoes("log.info(\"agente {}\", userAgent);").isEmpty());
        assertFalse(instrucoes("log.info(\"endereço {}\", ipAddress);").isEmpty());
        assertTrue(instrucoes("logger.info(\"processado em {} ms\", duracao);").isEmpty(),
            "um log neutro no logger continua permitido");
        assertTrue(instrucoes("log.info(\"participação no script: {}\", total);").isEmpty(),
            "a guarda de IP não pode casar 'participação'/'script'");
    }

    @Test
    @DisplayName("RF-13 — chamada multilinha é unida antes da checagem (o termo não escapa na continuação)")
    void logMultilinhaNaoEscapa() {
        String multilinha = "log.error(\n    \"falha ao gravar\",\n    valor);";
        assertFalse(instrucoes(multilinha).isEmpty(),
            "o termo proibido na continuação da chamada precisa reprovar");
        List<String> unidas = dividir(multilinha);
        assertEquals(1, unidas.size(), "a chamada multilinha vira uma única instrução");
        assertTrue(unidas.get(0).contains("valor"), "a instrução unida mantém a continuação");
        // Um log multilinha neutro continua permitido.
        assertTrue(instrucoes("log.info(\n    \"expurgo concluído: {} linhas\",\n    total);").isEmpty());
        // Text block de SQL entre as instruções não gruda na chamada de log seguinte.
        String comTextBlock = "String sql = \"\"\"\n    select ip, user_agent from auditoria_financeira"
            + " where valor > ?\n    \"\"\";\nlog.info(\"expurgo concluído: {} linhas\", total);";
        assertTrue(instrucoes(comTextBlock).isEmpty(),
            "o SQL do text block não pode contaminar a instrução de log neutro");
    }

    @Test
    @DisplayName("RF-13 — SQL e parâmetros continuam fora do log de produção")
    void sqlForaDoLog() throws IOException {
        String propriedades = Files.readString(PROPERTIES, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        assertTrue(propriedades.contains("spring.jpa.show-sql=false"));
        assertTrue(propriedades.contains("spring.jpa.properties.hibernate.format_sql=false"));
    }

    @Test
    @DisplayName("RF-13 — a varredura encontrou os arquivos do módulo (não passa vazia)")
    void varreduraEncontraArquivos() throws IOException {
        try (Stream<Path> arquivos = Files.walk(FINANCAS)) {
            long total = arquivos.filter(caminho -> caminho.toString().endsWith(".java")).count();
            assertTrue(total > 0, "nenhum arquivo Java encontrado em " + FINANCAS.toAbsolutePath());
        }
    }

    // ---------------------------------------------------------------- apoio

    /** Instruções de log com termo proibido em um arquivo (caminho: instrução). */
    static List<String> proibidas(Path arquivo) throws IOException {
        String fonte = Files.readString(arquivo, StandardCharsets.UTF_8);
        List<String> violacoes = new ArrayList<>();
        for (String instrucao : instrucoes(fonte)) {
            if (proibida(instrucao)) {
                violacoes.add(arquivo.getFileName() + ": " + instrucao.strip().replaceAll("\\s+", " "));
            }
        }
        return violacoes;
    }

    static boolean proibida(String instrucao) {
        return CHAMADA.matcher(instrucao).find() && TERMO_PROIBIDO.matcher(instrucao).find();
    }

    /** Instruções de log/impressão sintéticas que contenham um termo proibido (usado nos controles). */
    static List<String> instrucoes(String fonte) {
        List<String> proibidas = new ArrayList<>();
        for (String instrucao : dividir(fonte)) {
            if (proibida(instrucao)) {
                proibidas.add(instrucao.strip());
            }
        }
        return proibidas;
    }

    /**
     * Divide a fonte em instruções, juntando as linhas enquanto houver parêntese aberto. Parênteses em string,
     * char, text block e comentário de linha não contam.
     */
    static List<String> dividir(String fonte) {
        List<String> instrucoes = new ArrayList<>();
        StringBuilder atual = new StringBuilder();
        boolean[] emTextBlock = {false};
        int parenteses = 0;
        for (String linha : fonte.split("\\R")) {
            atual.append(linha).append('\n');
            parenteses += saldoDeParenteses(linha, emTextBlock);
            if (parenteses <= 0) {
                instrucoes.add(atual.toString());
                atual.setLength(0);
                parenteses = 0;
            }
        }
        if (atual.length() > 0) {
            instrucoes.add(atual.toString());
        }
        return instrucoes;
    }

    /** Saldo de {@code (}/{@code )} da linha, ignorando literais e comentários; controla o estado do text block. */
    private static int saldoDeParenteses(String linha, boolean[] emTextBlock) {
        int saldo = 0;
        char aspas = 0;
        boolean escape = false;
        for (int i = 0; i < linha.length(); i++) {
            char atual = linha.charAt(i);
            if (emTextBlock[0]) {
                if (atual == '"' && linha.startsWith("\"\"\"", i)) {
                    emTextBlock[0] = false;
                    i += 2;
                }
                continue;
            }
            if (aspas != 0) {
                if (escape) {
                    escape = false;
                } else if (atual == '\\') {
                    escape = true;
                } else if (atual == aspas) {
                    aspas = 0;
                }
                continue;
            }
            if (atual == '"' && linha.startsWith("\"\"\"", i)) {
                emTextBlock[0] = true;
                i += 2;
                continue;
            }
            if (atual == '"' || atual == '\'') {
                aspas = atual;
                continue;
            }
            if (atual == '/' && i + 1 < linha.length() && linha.charAt(i + 1) == '/') {
                break;
            }
            if (atual == '(') {
                saldo++;
            } else if (atual == ')') {
                saldo--;
            }
        }
        return saldo;
    }
}
