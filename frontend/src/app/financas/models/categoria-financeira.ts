/**
 * Categorias financeiras no cliente (F1-T02).
 *
 * Tipos espelham o contrato de `GET/POST/PUT /api/financas/categorias` (spec §8.2). A lista da API é **plana** e
 * ordenada por natureza, raiz e nome: o agrupamento em dois níveis é feito na tela. `categoriaPaiId` nulo é raiz;
 * `versao` é a que o cliente devolve no `PUT` (RN-103).
 */

/** Naturezas aceitas pela API (`NaturezaCategoria` no backend, CHECK na V010). */
export type NaturezaCategoria = "RECEITA" | "DESPESA";

/** Ordem de exibição das seções: despesa primeiro (é o uso mais frequente no dia a dia). */
export const NATUREZAS_CATEGORIA: readonly NaturezaCategoria[] = ["DESPESA", "RECEITA"];

/** Resposta da API: a entidade nunca é exposta diretamente (DTO na borda). */
export interface CategoriaFinanceira {
  id: number;
  nome: string;
  natureza: NaturezaCategoria;
  categoriaPaiId: number | null;
  cor: string | null;
  icone: string | null;
  arquivada: boolean;
  arquivadoEm: string | null;
  versao: number;
  criadoEm: string;
  atualizadoEm: string;
}

/** Corpo do `POST /api/financas/categorias`; `categoriaPaiId` ausente/nulo cria uma raiz (RC-03). */
export interface CategoriaFinanceiraCriacao {
  nome: string;
  natureza: NaturezaCategoria;
  categoriaPaiId: number | null;
  cor: string | null;
  icone: string | null;
}

/**
 * Corpo do `PUT /api/financas/categorias/{id}`.
 *
 * Leva só o que a tela pode substituir — nome, cor, ícone — e a `versao` lida. `natureza` e `categoriaPaiId` são
 * **omitidos** de propósito: o RC-04 os aceita como opcionais e, se enviados, exigem o mesmo valor atual. Omitir
 * elimina a chance de 400 `VALOR_INVALIDO` por `categoriaPaiId` explícito em filha e não muda nada (D63).
 */
export interface CategoriaFinanceiraAtualizacao {
  nome: string;
  cor: string | null;
  icone: string | null;
  versao: number;
}
