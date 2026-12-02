package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T08 — fórmulas e agrupamento do resumo financeiro (RF-060, RN-001/060/070/ADR-0003).
 *
 * <p>O domínio não conhece entidade/JPA: a árvore chega como {@link ResumoFinanceiro.CategoriaDaArvore} e os
 * valores como {@link Dinheiro}; o serviço só transporta. As propriedades ficam em
 * {@link ResumoFinanceiroPropriedadesTests}.</p>
 */
class ResumoFinanceiroTests {

    private static final Moeda BRL = Moeda.BRL;

    private static ResumoFinanceiro.CategoriaDaArvore raiz(long id, String nome) {
        return new ResumoFinanceiro.CategoriaDaArvore(id, null, nome, "#112233");
    }

    private static ResumoFinanceiro.CategoriaDaArvore filha(long id, long pai, String nome) {
        return new ResumoFinanceiro.CategoriaDaArvore(id, pai, nome, "#445566");
    }

    @Test
    @DisplayName("RF-060 — resultado do mês é receitas − despesas em centavos inteiros (inclusive negativo)")
    void resultadoDoMes() {
        assertEquals(Dinheiro.de(15000, BRL), ResumoFinanceiro.resultadoDoMes(
            Dinheiro.de(30000, BRL), Dinheiro.de(15000, BRL)));
        assertEquals(Dinheiro.de(-500, BRL), ResumoFinanceiro.resultadoDoMes(
            Dinheiro.de(1000, BRL), Dinheiro.de(1500, BRL)));
        assertEquals(Dinheiro.de(0, BRL), ResumoFinanceiro.resultadoDoMes(
            Dinheiro.de(999, BRL), Dinheiro.de(999, BRL)));
    }

    @Test
    @DisplayName("RF-060/RN-001 — resultado sem parcela, entre moedas diferentes ou com estouro falha alto")
    void resultadoInvalido() {
        assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.resultadoDoMes(null, Dinheiro.de(1, BRL)));
        assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.resultadoDoMes(Dinheiro.de(1, BRL), null));
        assertThrows(MoedaIncompativelException.class,
            () -> ResumoFinanceiro.resultadoDoMes(Dinheiro.de(1, BRL), Dinheiro.de(1, Moeda.USD)));
        assertThrows(EstouroAritmeticoException.class, () -> ResumoFinanceiro.resultadoDoMes(
            Dinheiro.de(Long.MIN_VALUE, BRL), Dinheiro.de(1, BRL)));
    }

    @Test
    @DisplayName("RN-060/RN-070 — filha soma na raiz, nome/cor são da raiz e a ordem é valor desc")
    void agrupaPelaRaiz() {
        List<ResumoFinanceiro.CategoriaDaArvore> arvore = List.of(
            raiz(7, "Moradia"), filha(8, 7, "Aluguel"), raiz(9, "Alimentação"));
        Map<Long, Dinheiro> despesas = new HashMap<>();
        despesas.put(8L, Dinheiro.de(3000, BRL));
        despesas.put(7L, Dinheiro.de(7000, BRL));
        despesas.put(9L, Dinheiro.de(2000, BRL));

        List<ResumoFinanceiro.DespesaCategoria> linhas = ResumoFinanceiro.agruparDespesasPorRaiz(
            arvore, despesas);

        assertEquals(2, linhas.size());
        assertEquals(7L, linhas.getFirst().categoriaId());
        assertEquals("Moradia", linhas.getFirst().nome());
        assertEquals("#112233", linhas.getFirst().cor());
        assertEquals(Dinheiro.de(10000, BRL), linhas.getFirst().total(), "7000 da raiz + 3000 da filha");
        assertEquals(9L, linhas.get(1).categoriaId());
        assertEquals(Dinheiro.de(2000, BRL), linhas.get(1).total());
    }

    @Test
    @DisplayName("RN-060 — mês sem despesa devolve lista vazia; categoria sem valor não aparece")
    void semDespesa() {
        List<ResumoFinanceiro.CategoriaDaArvore> arvore = List.of(raiz(7, "Moradia"));
        assertTrue(ResumoFinanceiro.agruparDespesasPorRaiz(arvore, Map.of()).isEmpty());
    }

    @Test
    @DisplayName("RNF — árvore/dado incoerente falha alto em vez de somar errado")
    void dadoIncoerenteFalhaAlto() {
        List<ResumoFinanceiro.CategoriaDaArvore> raizSozinha = List.of(raiz(7, "Moradia"));

        assertThrows(IllegalStateException.class, () -> ResumoFinanceiro.agruparDespesasPorRaiz(
            List.of(raiz(7, "Moradia"), raiz(7, "Repetida")), Map.of()));
        assertThrows(IllegalStateException.class, () -> ResumoFinanceiro.agruparDespesasPorRaiz(
            List.of(filha(8, 99, "Órfã")), Map.of()));
        assertThrows(IllegalStateException.class, () -> ResumoFinanceiro.agruparDespesasPorRaiz(
            List.of(raiz(7, "Raiz"), filha(8, 7, "Filha"), filha(9, 8, "Neta")), Map.of()));
        assertThrows(IllegalStateException.class, () -> ResumoFinanceiro.agruparDespesasPorRaiz(
            raizSozinha, Map.of(99L, Dinheiro.de(100, BRL))));
        assertThrows(IllegalStateException.class, () -> ResumoFinanceiro.agruparDespesasPorRaiz(
            raizSozinha, Map.of(7L, Dinheiro.de(-1, BRL))));

        Map<Long, Dinheiro> semValor = new HashMap<>();
        semValor.put(7L, null);
        assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.agruparDespesasPorRaiz(raizSozinha, semValor));
        assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.agruparDespesasPorRaiz(null, Map.of()));
        assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.agruparDespesasPorRaiz(raizSozinha, null));
    }

    @Test
    @DisplayName("Segurança — mensagem do agregado negativo cita a categoria, nunca o valor em centavos")
    void mensagemDeAgregadoNegativoNaoExpoeValor() {
        long valorNegativo = -987654321L;
        List<ResumoFinanceiro.CategoriaDaArvore> arvore = List.of(raiz(7, "Moradia"));

        IllegalStateException agrupamento = assertThrows(IllegalStateException.class,
            () -> ResumoFinanceiro.agruparDespesasPorRaiz(arvore, Map.of(7L, Dinheiro.de(valorNegativo, BRL))));
        assertFalse(agrupamento.getMessage().contains(String.valueOf(valorNegativo)),
            "o valor em centavos não pode vazar para a mensagem/log: " + agrupamento.getMessage());
        assertTrue(agrupamento.getMessage().contains("categoria 7"),
            "o id da categoria continua no contexto: " + agrupamento.getMessage());

        IllegalStateException linha = assertThrows(IllegalStateException.class,
            () -> new ResumoFinanceiro.DespesaCategoria(7L, "Moradia", "#112233",
                Dinheiro.de(valorNegativo, BRL)));
        assertFalse(linha.getMessage().contains(String.valueOf(valorNegativo)),
            "o valor em centavos não pode vazar para a mensagem/log: " + linha.getMessage());
        assertTrue(linha.getMessage().contains("categoria 7"),
            "o id da categoria continua no contexto: " + linha.getMessage());
    }

    @Test
    @DisplayName("RN-001/RN-005 — somar categorias de moedas diferentes é recusado")
    void moedasDiferentes() {
        List<ResumoFinanceiro.CategoriaDaArvore> arvore = List.of(raiz(7, "Moradia"), filha(8, 7, "Aluguel"));
        Map<Long, Dinheiro> despesas = Map.of(
            7L, Dinheiro.de(100, BRL), 8L, Dinheiro.de(100, Moeda.USD));

        assertThrows(MoedaIncompativelException.class,
            () -> ResumoFinanceiro.agruparDespesasPorRaiz(arvore, despesas));
    }
}
