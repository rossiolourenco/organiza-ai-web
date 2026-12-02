package br.com.organizaai.backend.financas.model;

/**
 * Natureza da categoria financeira (RN-071, {@code categorias_financeiras.natureza} na V010).
 *
 * <p>Despesas só podem ser classificadas em categorias de despesa e receitas só em receita; a filha herda a
 * natureza da raiz (F1-T02). O valor gravado é o nome do enum, igual ao {@code CHECK} do banco e ao JSON.</p>
 */
public enum NaturezaCategoria {

    RECEITA,
    DESPESA
}
