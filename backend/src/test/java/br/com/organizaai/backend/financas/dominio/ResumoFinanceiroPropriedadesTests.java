package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T08 — propriedades do resumo financeiro (200 casos por propriedade, semente fixa), exigência de cálculo
 * financeiro do {@code AGENTS.md}/skill {@code ds-testing}.
 *
 * <p>As propriedades não repetem a implementação: conservação da soma por categoria, saída só com raízes,
 * ordenação determinística e resultado do mês = receitas − despesas com a identidade inversa.</p>
 */
class ResumoFinanceiroPropriedadesTests {

    private static final Moeda BRL = Moeda.BRL;
    private static final int CASOS = 200;

    /** Árvore aleatória de até 8 raízes e até 4 filhas cada, com valores de despesa por categoria. */
    private record Arvore(List<ResumoFinanceiro.CategoriaDaArvore> categorias,
                          Map<Long, Dinheiro> despesas, Set<Long> raizes) {
    }

    private static Arvore arvore(Random sorteio) {
        int quantidadeRaizes = sorteio.nextInt(1, 9);
        List<ResumoFinanceiro.CategoriaDaArvore> categorias = new ArrayList<>();
        Map<Long, Dinheiro> despesas = new LinkedHashMap<>();
        Set<Long> raizes = new HashSet<>();
        long proximoId = 1;
        for (int raiz = 0; raiz < quantidadeRaizes; raiz++) {
            long raizId = proximoId++;
            raizes.add(raizId);
            categorias.add(new ResumoFinanceiro.CategoriaDaArvore(raizId, null, "Raiz " + raizId, "#101010"));
            if (sorteio.nextBoolean()) {
                despesas.put(raizId, Dinheiro.de(sorteio.nextLong(1L, 1_000_000_000L), BRL));
            }
            int filhas = sorteio.nextInt(0, 5);
            for (int filha = 0; filha < filhas; filha++) {
                long filhaId = proximoId++;
                categorias.add(new ResumoFinanceiro.CategoriaDaArvore(filhaId, raizId,
                    "Filha " + filhaId, "#202020"));
                if (sorteio.nextBoolean()) {
                    despesas.put(filhaId, Dinheiro.de(sorteio.nextLong(1L, 1_000_000_000L), BRL));
                }
            }
        }
        return new Arvore(List.copyOf(categorias), Map.copyOf(despesas), Set.copyOf(raizes));
    }

    @Test
    @DisplayName("RN-060/RN-070 — a soma das despesas por raiz é a soma de todas as despesas, em 200 casos")
    void conservacaoDaSoma() {
        Random sorteio = new Random(20261130L);
        for (int caso = 0; caso < CASOS; caso++) {
            Arvore cenario = arvore(sorteio);
            List<ResumoFinanceiro.DespesaCategoria> saida = ResumoFinanceiro.agruparDespesasPorRaiz(
                cenario.categorias(), cenario.despesas());

            long esperado = cenario.despesas().values().stream().mapToLong(Dinheiro::centavos).sum();
            long obtido = saida.stream().mapToLong(linha -> linha.total().centavos()).sum();
            assertEquals(esperado, obtido, "caso " + caso + ": a soma por raiz precisa conservar os centavos");
            assertTrue(saida.stream().allMatch(linha -> cenario.raizes().contains(linha.categoriaId())),
                "caso " + caso + ": toda linha precisa ser uma raiz");
        }
    }

    @Test
    @DisplayName("RN-060 — a saída é ordenada por valor desc e id asc em 200 casos")
    void ordenacaoDeterministica() {
        Random sorteio = new Random(19850410L);
        for (int caso = 0; caso < CASOS; caso++) {
            Arvore cenario = arvore(sorteio);
            List<ResumoFinanceiro.DespesaCategoria> saida = ResumoFinanceiro.agruparDespesasPorRaiz(
                cenario.categorias(), cenario.despesas());
            List<ResumoFinanceiro.DespesaCategoria> ordenada = new ArrayList<>(saida);
            ordenada.sort(Comparator
                .comparingLong((ResumoFinanceiro.DespesaCategoria linha) -> linha.total().centavos()).reversed()
                .thenComparingLong(ResumoFinanceiro.DespesaCategoria::categoriaId));
            assertEquals(ordenada, saida, "caso " + caso + ": ordem estável do contrato");
        }
    }

    @Test
    @DisplayName("RF-060 — resultado do mês = receitas − despesas e a soma inversa devolve receitas em 200 casos")
    void resultadoDoMes() {
        Random sorteio = new Random(777L);
        for (int caso = 0; caso < CASOS; caso++) {
            Dinheiro receitas = Dinheiro.de(sorteio.nextLong(0L, 1_000_000_000_000L), BRL);
            Dinheiro despesas = Dinheiro.de(sorteio.nextLong(0L, 1_000_000_000_000L), BRL);
            Dinheiro resultado = ResumoFinanceiro.resultadoDoMes(receitas, despesas);
            assertEquals(receitas.centavos() - despesas.centavos(), resultado.centavos(),
                "caso " + caso + ": receitas - despesas em centavos");
            assertEquals(receitas.centavos(), resultado.somar(despesas).centavos(),
                "caso " + caso + ": resultado + despesas devolve receitas");
            assertEquals(0, resultado.somar(despesas).subtrair(receitas).centavos());
        }
    }
}
