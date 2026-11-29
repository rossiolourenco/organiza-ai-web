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
 * código de produção do pacote {@code financas} e reprova qualquer chamada de log/impressão que mencione valor,
 * descrição, saldo, e-mail, senha, token, IP ou user-agent — exatamente os dados que a F1-T03 passou a manipular.
 * Também confere que o SQL/parâmetros continuam fora do log ({@code show-sql=false}/{@code format_sql=false}).</p>
 */
class LogFinanceiroGuardaTests {

    private static final Path FINANCAS = Path.of("src", "main", "java", "br", "com", "organizaai", "backend",
        "financas");
    private static final Path PROPERTIES = Path.of("src", "main", "resources", "application.properties");

    /** Chamadas que podem carregar dado para o log/saída padrão. */
    private static final Pattern CHAMADA = Pattern.compile(
        "(?i)\\b(log\\.(trace|debug|info|warn|error)|system\\.(out|err)|printstacktrace)\\b");

    /** Termos que não podem aparecer numa linha de log do módulo. */
    private static final Pattern TERMO_PROIBIDO = Pattern.compile(
        "(?i)\\b(valor|valores|descricao|descrição|saldo|email|e-mail|senha|token|ip|useragent|user_agent)\\b");

    @Test
    @DisplayName("RF-13/I6 — nenhum log do pacote financas menciona valor/descrição/saldo/e-mail/senha/token/IP/UA")
    void nenhumLogFinanceiroVazaDado() throws IOException {
        List<String> violacoes = new ArrayList<>();
        try (Stream<Path> arquivos = Files.walk(FINANCAS)) {
            for (Path arquivo : arquivos.filter(caminho -> caminho.toString().endsWith(".java")).toList()) {
                String fonte = Files.readString(arquivo, StandardCharsets.UTF_8);
                for (String linha : fonte.split("\\R")) {
                    if (CHAMADA.matcher(linha).find() && TERMO_PROIBIDO.matcher(linha).find()) {
                        violacoes.add(arquivo.getFileName() + ": " + linha.strip());
                    }
                }
            }
        }

        assertTrue(violacoes.isEmpty(),
            "log financeiro não pode conter valor/descrição/saldo/e-mail/senha/token/IP/UA:\n"
                + String.join("\n", violacoes));
    }

    @Test
    @DisplayName("RF-13 — a guarda não é vazia: reprova um log sintético e aprova um log neutro")
    void guardaTemControlePositivo() {
        assertFalse(linhasProibidas("log.info(\"valor {}\", valor);").isEmpty(),
            "o controle positivo precisa reprovar valor");
        assertFalse(linhasProibidas("log.error(\"falha para {} com descrição\", email);").isEmpty(),
            "o controle positivo precisa reprovar descrição/e-mail");
        assertTrue(linhasProibidas("log.info(\"expurgo concluído: {} linhas\", total);").isEmpty(),
            "um log neutro (contagem) é permitido");
    }

    @Test
    @DisplayName("RF-13 — SQL e parâmetros continuam fora do log de produção")
    void sqlForaDoLog() throws IOException {
        String propriedades = Files.readString(PROPERTIES, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        assertTrue(propriedades.contains("spring.jpa.show-sql=false"));
        assertTrue(propriedades.contains("spring.jpa.properties.hibernate.format_sql=false"));
    }

    /** Extrai as linhas com chamada de log/print que contenham um termo proibido (usado também no controle). */
    static List<String> linhasProibidas(String fonte) {
        List<String> linhas = new ArrayList<>();
        for (String linha : fonte.split("\\R")) {
            if (CHAMADA.matcher(linha).find() && TERMO_PROIBIDO.matcher(linha).find()) {
                linhas.add(linha.strip());
            }
        }
        return linhas;
    }

    @Test
    @DisplayName("RF-13 — a varredura encontrou os arquivos do módulo (não passa vazia)")
    void varreduraEncontraArquivos() throws IOException {
        try (Stream<Path> arquivos = Files.walk(FINANCAS)) {
            long total = arquivos.filter(caminho -> caminho.toString().endsWith(".java")).count();
            assertTrue(total > 0, "nenhum arquivo Java encontrado em " + FINANCAS.toAbsolutePath());
        }
    }
}
