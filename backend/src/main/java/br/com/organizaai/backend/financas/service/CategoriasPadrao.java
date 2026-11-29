package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.NaturezaCategoria;

import java.util.List;

/**
 * Catálogo fixo do conjunto padrão de categorias (RF-021, F1-T02), criado junto do espaço pessoal.
 *
 * <p>São dados de inicialização, não uma regra calculada: o serviço copia cada item para uma linha normal de
 * {@code categorias_financeiras} (editável, arquivável e excluível). As raízes têm cor e ícone; as filhas herdam
 * a natureza da raiz e não repetem cor/ícone (o cliente deve usar os da raiz quando a filha não tiver os
 * próprios).</p>
 *
 * <p>O catálogo respeita o modelo: no máximo dois níveis (RN-070), natureza compatível entre raiz/filha
 * (RN-071), nomes únicos no mesmo nível/natureza e {@code nome VARCHAR(60)}, {@code cor #RRGGBB} e
 * {@code icone} slug (RC-01/RC-03).</p>
 */
public final class CategoriasPadrao {

    /**
     * Item do catálogo. Filhas são um item com {@code subcategorias} vazio; {@code natureza} é sempre a da
     * raiz.
     */
    public record Item(String nome, String cor, String icone, List<Item> subcategorias) {
    }

    /** Raiz do catálogo com a natureza que todas as filhas herdam. */
    public record Raiz(NaturezaCategoria natureza, Item item) {
    }

    /** Raízes padrão, na ordem em que o produto as apresenta (despesas e depois receitas). */
    public static final List<Raiz> RAIZES = List.of(
        despesa(raiz("Moradia", "#B45309", "home",
            filha("Aluguel"), filha("Condomínio"), filha("Energia"), filha("Água"), filha("Internet"))),
        despesa(raiz("Alimentação", "#DC2626", "utensils",
            filha("Mercado"), filha("Restaurantes"), filha("Delivery"))),
        despesa(raiz("Transporte", "#2563EB", "car",
            filha("Combustível"), filha("Transporte público"), filha("Estacionamento"))),
        despesa(raiz("Saúde", "#059669", "heart",
            filha("Farmácia"), filha("Consultas"), filha("Plano de saúde"))),
        despesa(raiz("Educação", "#7C3AED", "book",
            filha("Cursos"), filha("Material escolar"))),
        despesa(raiz("Lazer", "#DB2777", "smile",
            filha("Streaming"), filha("Viagens"), filha("Hobbies"))),
        despesa(raiz("Compras", "#D97706", "shopping-bag",
            filha("Roupas"), filha("Eletrônicos"), filha("Casa"))),
        despesa(raiz("Outros", "#6B7280", "dots")),
        receita(raiz("Salário", "#16A34A", "wallet")),
        receita(raiz("Freelance", "#0891B2", "laptop")),
        receita(raiz("Investimentos", "#0D9488", "chart", filha("Dividendos"))),
        receita(raiz("Vendas", "#CA8A04", "tag")),
        receita(raiz("Outros", "#6B7280", "dots")));

    private CategoriasPadrao() {
    }

    /** Total de linhas criadas (raízes + filhas) — usado pelo serviço e pela guarda de testes. */
    public static long total() {
        return RAIZES.stream().mapToLong(raiz -> 1 + raiz.item().subcategorias().size()).sum();
    }

    private static Raiz despesa(Item raiz) {
        return new Raiz(NaturezaCategoria.DESPESA, raiz);
    }

    private static Raiz receita(Item raiz) {
        return new Raiz(NaturezaCategoria.RECEITA, raiz);
    }

    private static Item raiz(String nome, String cor, String icone, Item... subcategorias) {
        return new Item(nome, cor, icone, List.of(subcategorias));
    }

    private static Item filha(String nome) {
        return new Item(nome, null, null, List.of());
    }
}
