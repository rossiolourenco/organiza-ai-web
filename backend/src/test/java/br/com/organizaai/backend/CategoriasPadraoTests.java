package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.service.CategoriasPadrao;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02/RF-021 — guarda do catálogo do conjunto padrão, sem Spring.
 *
 * <p>O catálogo é a fonte das 36 categorias criadas junto do espaço; um item inválido só apareceria quando um
 * usuário novo abrisse o módulo. Aqui valem as mesmas regras da borda (dois níveis, natureza, tamanho, cor,
 * ícone) e a unicidade por raiz/natureza, além do total que a API e a spec citam.</p>
 */
class CategoriasPadraoTests {

    private static final Pattern COR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Pattern ICONE = Pattern.compile("[a-z0-9][a-z0-9-]{0,39}");
    private static final Pattern NOME_INVALIDO = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");
    private static final Pattern NOME_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    @Test
    @DisplayName("RF-021/RC-06 — 36 categorias: 8 raízes de despesa com 22 filhas e 5 de receita com 1 filha")
    void totalDoCatalogo() {
        assertEquals(36, CategoriasPadrao.total());
        assertEquals(13, CategoriasPadrao.RAIZES.size());

        long despesas = CategoriasPadrao.RAIZES.stream()
            .filter(raiz -> raiz.natureza() == NaturezaCategoria.DESPESA)
            .mapToLong(raiz -> 1 + raiz.item().subcategorias().size()).sum();
        long receitas = CategoriasPadrao.RAIZES.stream()
            .filter(raiz -> raiz.natureza() == NaturezaCategoria.RECEITA)
            .mapToLong(raiz -> 1 + raiz.item().subcategorias().size()).sum();
        assertEquals(30, despesas);
        assertEquals(6, receitas);

        List<String> nomes = CategoriasPadrao.RAIZES.stream()
            .map(raiz -> raiz.item().nome()).toList();
        assertTrue(nomes.containsAll(List.of("Moradia", "Alimentação", "Transporte", "Saúde", "Educação",
            "Lazer", "Compras", "Outros", "Salário", "Freelance", "Investimentos", "Vendas")), nomes.toString());
    }

    @Test
    @DisplayName("RN-070 — o catálogo tem no máximo dois níveis")
    void apenasDoisNiveis() {
        for (CategoriasPadrao.Raiz raiz : CategoriasPadrao.RAIZES) {
            for (CategoriasPadrao.Item filha : raiz.item().subcategorias()) {
                assertTrue(filha.subcategorias().isEmpty(),
                    "filha não pode ter filhas (RN-070): " + raiz.item().nome() + " > " + filha.nome());
            }
        }
    }

    @Test
    @DisplayName("RC-03 — todo nome do catálogo cabe na borda (60, NFC, sem controle/invisíveis/<> e com letra)")
    void nomesValidos() {
        for (CategoriasPadrao.Raiz raiz : CategoriasPadrao.RAIZES) {
            validarNome(raiz.item().nome());
            for (CategoriasPadrao.Item filha : raiz.item().subcategorias()) {
                validarNome(filha.nome());
            }
        }
    }

    @Test
    @DisplayName("RC-01 — raízes têm cor/ícone válidos; filhas herdam a natureza e não repetem cor/ícone")
    void coresEIconesDasRaizes() {
        for (CategoriasPadrao.Raiz raiz : CategoriasPadrao.RAIZES) {
            assertTrue(COR.matcher(raiz.item().cor()).matches(),
                "cor da raiz: " + raiz.item().nome() + " -> " + raiz.item().cor());
            assertTrue(ICONE.matcher(raiz.item().icone()).matches(),
                "ícone da raiz: " + raiz.item().nome() + " -> " + raiz.item().icone());
            assertTrue(raiz.natureza() == NaturezaCategoria.DESPESA
                || raiz.natureza() == NaturezaCategoria.RECEITA);
            for (CategoriasPadrao.Item filha : raiz.item().subcategorias()) {
                assertNull(filha.cor(), "filha sem cor própria: " + filha.nome());
                assertNull(filha.icone(), "filha sem ícone próprio: " + filha.nome());
            }
        }
    }

    @Test
    @DisplayName("RC-01 — nomes de raízes únicos por natureza e de filhas únicos dentro da raiz")
    void nomesUnicosNoMesmoNivel() {
        Set<String> raizes = new HashSet<>();
        for (CategoriasPadrao.Raiz raiz : CategoriasPadrao.RAIZES) {
            String chave = raiz.natureza() + "|" + raiz.item().nome();
            assertTrue(raizes.add(chave), "raiz duplicada: " + chave);

            Set<String> filhas = new HashSet<>();
            for (CategoriasPadrao.Item filha : raiz.item().subcategorias()) {
                assertTrue(filhas.add(filha.nome()),
                    "filha duplicada em " + raiz.item().nome() + ": " + filha.nome());
            }
        }
        assertEquals(13, raizes.size());
    }

    private static void validarNome(String nome) {
        assertFalse(nome.isBlank(), "nome vazio");
        assertTrue(nome.length() <= 60, "nome > 60: " + nome);
        assertEquals(nome, Normalizer.normalize(nome, Normalizer.Form.NFC), "nome precisa estar em NFC: " + nome);
        assertFalse(NOME_INVALIDO.matcher(nome).find(), "nome com caractere inválido: " + nome);
        assertTrue(NOME_UTIL.matcher(nome).find(), "nome sem letra/número: " + nome);
    }
}
