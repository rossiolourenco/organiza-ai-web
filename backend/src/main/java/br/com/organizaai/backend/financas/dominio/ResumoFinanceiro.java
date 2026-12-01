package br.com.organizaai.backend.financas.dominio;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fórmulas e agrupamentos puros do resumo financeiro (RF-060, F1-T08).
 *
 * <p><b>Resultado do mês:</b> {@code receitas − despesas} em centavos inteiros na mesma moeda (RN-001,
 * ADR-0003); pode ser negativo (o mês gastou mais do que entrou). A conta é feita só aqui — o cliente
 * nunca subtrai valores (skill {@code organiza-financas-dominio}).</p>
 *
 * <p><b>Despesas por categoria:</b> o dashboard apresenta a <b>categoria raiz</b> com a soma dela e das
 * filhas (RN-060/RN-070, máximo dois níveis). A árvore chega como {@link CategoriaDaArvore} (sem
 * entidade/JPA) e os valores já agregados por categoria vêm do serviço; a saída é ordenada por valor
 * decrescente e, no empate, pelo id da raiz — determinística para o contrato e os testes. A soma das
 * linhas é sempre igual à soma dos valores de entrada (tem teste de propriedade).</p>
 *
 * <p><b>Fail closed:</b> árvore com id repetido, filha órfã, três níveis, categoria sem valor ou valor
 * negativo é estado incoerente (dado do banco/serviço) e vira {@link IllegalStateException} — nunca um
 * total silenciosamente errado. Somas usam {@link Dinheiro#somar}, que detecta estouro
 * ({@link EstouroAritmeticoException}).</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}).</p>
 */
public final class ResumoFinanceiro {

    private ResumoFinanceiro() {
    }

    /** Categoria da árvore para o agrupamento: id, pai (nulo = raiz), nome e cor para o contrato. */
    public record CategoriaDaArvore(long id, Long categoriaPaiId, String nome, String cor) {

        public CategoriaDaArvore {
            if (id <= 0) {
                throw new IllegalStateException("Categoria do resumo exige id positivo.");
            }
            if (nome == null || nome.isBlank()) {
                throw new IllegalStateException("Categoria do resumo exige nome.");
            }
        }
    }

    /** Linha do contrato: a raiz que recebeu as despesas do mês e o total na moeda do espaço. */
    public record DespesaCategoria(long categoriaId, String nome, String cor, Dinheiro total) {

        public DespesaCategoria {
            if (categoriaId <= 0) {
                throw new IllegalStateException("Despesa por categoria exige id positivo.");
            }
            if (nome == null || nome.isBlank()) {
                throw new IllegalStateException("Despesa por categoria exige nome.");
            }
            if (total == null) {
                throw new IllegalStateException("Despesa por categoria exige o total.");
            }
            if (total.negativo()) {
                // Mensagem sem o valor: o erro pode ir ao log e valor financeiro não vai para log.
                throw new IllegalStateException(
                    "Despesa por categoria não pode ser negativa: categoria " + categoriaId + ".");
            }
        }
    }

    /**
     * Resultado do mês = receitas − despesas (RN-060/RF-060), na moeda das duas parcelas.
     *
     * @throws IllegalStateException      parcela nula (erro de programação/dado)
     * @throws MoedaIncompativelException parcelas de moedas diferentes
     * @throws EstouroAritmeticoException subtração fora do intervalo de {@code long}
     */
    public static Dinheiro resultadoDoMes(Dinheiro receitas, Dinheiro despesas) {
        if (receitas == null || despesas == null) {
            throw new IllegalStateException("Resultado do mês exige receitas e despesas.");
        }
        return receitas.subtrair(despesas);
    }

    /**
     * Agrupa as despesas do mês pela categoria raiz e devolve as linhas ordenadas por valor decrescente
     * (empate pelo id da raiz).
     *
     * @param categorias            árvore do espaço (raízes e filhas, no máximo dois níveis)
     * @param despesasPorCategoria  soma das despesas do mês por <b>qualquer</b> categoria da árvore,
     *                              na moeda do espaço
     * @return uma linha por raiz com despesa; lista imutável (vazia quando não há despesa)
     * @throws IllegalStateException árvore ou mapa nulo, id repetido, filha órfã, três níveis, categoria
     *                               do mapa ausente da árvore, valor nulo/negativo ou moeda divergente
     */
    public static List<DespesaCategoria> agruparDespesasPorRaiz(List<CategoriaDaArvore> categorias,
                                                                Map<Long, Dinheiro> despesasPorCategoria) {
        if (categorias == null || despesasPorCategoria == null) {
            throw new IllegalStateException("Agrupamento de despesas exige a árvore e os valores por categoria.");
        }
        Map<Long, CategoriaDaArvore> porId = new HashMap<>();
        for (CategoriaDaArvore categoria : categorias) {
            if (categoria == null) {
                throw new IllegalStateException("Árvore de categorias do resumo contém item nulo.");
            }
            if (porId.put(categoria.id(), categoria) != null) {
                throw new IllegalStateException("Categoria repetida na árvore do resumo: " + categoria.id());
            }
        }
        for (CategoriaDaArvore categoria : categorias) {
            if (categoria.categoriaPaiId() == null) {
                continue;
            }
            CategoriaDaArvore pai = porId.get(categoria.categoriaPaiId());
            if (pai == null) {
                throw new IllegalStateException("Categoria " + categoria.id() + " aponta para pai inexistente "
                    + categoria.categoriaPaiId() + ".");
            }
            if (pai.categoriaPaiId() != null) {
                throw new IllegalStateException("Categoria " + categoria.id()
                    + " está no terceiro nível (a árvore tem no máximo dois).");
            }
            if (pai.id() == categoria.id()) {
                throw new IllegalStateException("Categoria " + categoria.id() + " é pai de si mesma.");
            }
        }

        Map<Long, Dinheiro> porRaiz = new LinkedHashMap<>();
        for (Map.Entry<Long, Dinheiro> entrada : despesasPorCategoria.entrySet()) {
            Long categoriaId = entrada.getKey();
            Dinheiro valor = entrada.getValue();
            if (categoriaId == null || valor == null) {
                throw new IllegalStateException("Despesa por categoria sem categoria ou sem valor.");
            }
            if (valor.negativo()) {
                // Só o id: valor financeiro nunca vai para a mensagem (e daí para o log).
                throw new IllegalStateException(
                    "Despesa por categoria não pode ser negativa: categoria " + categoriaId + ".");
            }
            CategoriaDaArvore categoria = porId.get(categoriaId);
            if (categoria == null) {
                throw new IllegalStateException("Despesa aponta para categoria ausente da árvore: " + categoriaId);
            }
            long raizId = categoria.categoriaPaiId() == null ? categoria.id() : categoria.categoriaPaiId();
            porRaiz.merge(raizId, valor, Dinheiro::somar);
        }

        List<DespesaCategoria> saida = new ArrayList<>(porRaiz.size());
        for (Map.Entry<Long, Dinheiro> entrada : porRaiz.entrySet()) {
            CategoriaDaArvore raiz = porId.get(entrada.getKey());
            if (raiz == null) {
                throw new IllegalStateException("Raiz ausente da árvore do resumo: " + entrada.getKey());
            }
            saida.add(new DespesaCategoria(raiz.id(), raiz.nome(), raiz.cor(), entrada.getValue()));
        }
        saida.sort(Comparator.comparingLong((DespesaCategoria linha) -> linha.total().centavos()).reversed()
            .thenComparingLong(DespesaCategoria::categoriaId));
        return List.copyOf(saida);
    }
}
