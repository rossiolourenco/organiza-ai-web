package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T03 — regras de dependência da ARQUITETURA §2 (ADR-0002), sem dependência nova: lê os fontes
 * com {@code java.nio.file} em vez de ArchUnit.
 *
 * <p>As contagens mínimas existem para o teste falhar se o scan quebrar, em vez de passar vazio.</p>
 */
class ArquiteturaModulosTests {

    private static final Path FONTES = Path.of("src/main/java/br/com/organizaai/backend");
    private static final Path FINANCAS = FONTES.resolve("financas");

    private static List<Path> java(Path raiz) throws IOException {
        assertTrue(Files.isDirectory(raiz), "diretório de fontes ausente: " + raiz.toAbsolutePath());
        try (Stream<Path> caminhos = Files.walk(raiz)) {
            return caminhos.filter(caminho -> caminho.toString().endsWith(".java"))
                .sorted()
                .toList();
        }
    }

    @Test
    @DisplayName("RF-05/CA6 — nenhum arquivo do núcleo usa br.com.organizaai.backend.financas")
    void nucleoNaoDependeDeFinancas() throws IOException {
        List<Path> nucleo = java(FONTES).stream()
            .filter(caminho -> !caminho.startsWith(FINANCAS))
            .toList();
        assertTrue(nucleo.size() >= 30, "scan do núcleo pequeno demais: " + nucleo.size() + " arquivos");

        List<String> infratores = new ArrayList<>();
        for (Path arquivo : nucleo) {
            String conteudo = Files.readString(arquivo, StandardCharsets.UTF_8);
            if (conteudo.contains("br.com.organizaai.backend.financas")) {
                infratores.add(arquivo.toString());
            }
        }
        assertTrue(infratores.isEmpty(), "o núcleo não pode importar financas: " + infratores);
    }

    @Test
    @DisplayName("RF-06/CA6 — financas.dominio continua Java puro (sem Spring, JPA ou Jackson)")
    void dominioFinanceiroSemFramework() throws IOException {
        List<Path> dominio = java(FINANCAS.resolve("dominio"));
        assertTrue(dominio.size() >= 2, "esperado ao menos ErroDominio e ErroCampo: " + dominio);

        List<String> infratores = new ArrayList<>();
        for (Path arquivo : dominio) {
            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                String texto = linha.trim();
                if (!texto.startsWith("import ")) {
                    continue;
                }
                String alvo = texto.substring("import ".length()).replace("static ", "").trim();
                if (alvo.startsWith("java.") || alvo.startsWith("br.com.organizaai.backend.financas.dominio.")) {
                    continue;
                }
                infratores.add(arquivo.getFileName() + ": " + texto);
            }
        }
        assertTrue(infratores.isEmpty(), "import proibido no domínio: " + infratores);
    }

    @Test
    @DisplayName("F1-T05 — o DTO da borda não depende do serviço: a montagem fica em financas.service")
    void dtoNaoDependeDoServico() throws IOException {
        List<Path> dto = java(FINANCAS.resolve("dto"));
        assertTrue(dto.size() >= 2, "esperado ao menos os DTOs de saldo: " + dto);

        List<String> infratores = new ArrayList<>();
        for (Path arquivo : dto) {
            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                if (linha.trim().startsWith("import br.com.organizaai.backend.financas.service.")) {
                    infratores.add(arquivo.getFileName() + ": " + linha.trim());
                }
            }
        }
        assertTrue(infratores.isEmpty(), "o DTO não pode importar o serviço: " + infratores);
    }

    @Test
    @DisplayName("CA7 — o módulo Finanças não fica vazio (guard e flag existem no pacote do módulo)")
    void moduloFinancasPresente() throws IOException {
        List<Path> modulo = java(FINANCAS);
        assertTrue(modulo.size() >= 5, "esperado domínio, erros, flag e guard do módulo: " + modulo);
        assertTrue(modulo.stream().anyMatch(arquivo -> arquivo.endsWith("FeatureFlagFinancas.java")),
            "FeatureFlagFinancas ausente");
    }
}
