/**
 * Resumo financeiro do dashboard no cliente (F1-T08).
 *
 * Espelha `GET /api/financas/resumo` (spec §8): o backend é a única fonte de cálculo (ADR-0003) e entrega
 * todos os números prontos. `hoje`, `mesInicio` e `mesFim` vêm no fuso do espaço (RN-080); o cliente só
 * formata centavos e datas. Nada é somado, subtraído, dividido ou arredondado aqui — inclusive os blocos de
 * contas ativas e arquivadas, que são exibidos separados e nunca somados entre si (RN-015/D243).
 * Dinheiro sempre em centavos + moeda (RN-001/RN-005) e datas de negócio em `AAAA-MM-DD`.
 */

/** Despesa do mês agrupada pela categoria raiz (`despesasPorCategoria[]`, RN-060/RN-070). */
export interface DespesaPorCategoria {
  categoriaId: number;
  nome: string;
  /** Cor `#RRGGBB` da raiz; nula quando a categoria não tem cor. */
  cor: string | null;
  /** Soma da raiz e das filhas no mês, na moeda do resumo (o campo do contrato é `centavos`). */
  centavos: number;
}

/**
 * Lançamento pendente futuro listado em `proximasContas[]` (limite 10, `data asc, id asc`).
 *
 * É um lançamento de receita/despesa com `pagoEm` nulo e `data >= hoje`, não a entidade de contas a
 * pagar/lembretes da F2-T09. `contaId`/`categoriaId` e os nomes podem vir nulos somente se o DTO do
 * servidor os enviar assim; a tela trata esse caso sem quebrar.
 */
export interface ProximaConta {
  id: number;
  tipo: "RECEITA" | "DESPESA";
  descricao: string;
  valorCentavos: number;
  moeda: string;
  data: string;
  contaId: number | null;
  contaNome: string | null;
  categoriaId: number | null;
  categoriaNome: string | null;
}

/**
 * Resposta de `GET /api/financas/resumo`.
 *
 * `saldoTotalCentavos` é o realizado de hoje das contas **ativas** (RN-010/RN-015); as arquivadas
 * aparecem em `saldoArquivadasCentavos`, fora do total. `saldoPrevistoFimMesCentavos` é o previsto no
 * fim do mês (RN-011). `resultadoMesCentavos` = receitas − despesas, calculado no servidor e podendo
 * ser negativo. A `moeda` do topo vale para todos os `*Centavos` do resumo.
 */
export interface ResumoFinanceiro {
  hoje: string;
  mesInicio: string;
  mesFim: string;
  moeda: string;
  saldoTotalCentavos: number;
  saldoArquivadasCentavos: number;
  saldoPrevistoFimMesCentavos: number;
  receitasMesCentavos: number;
  despesasMesCentavos: number;
  resultadoMesCentavos: number;
  despesasPorCategoria: DespesaPorCategoria[];
  proximasContas: ProximaConta[];
}
