import { LancamentoFinanceiro } from "../models/lancamento-financeiro";

/**
 * Consolidação das pernas de transferência para a lista (F1-T04-web, RF-03/D124).
 *
 * A API entrega cada perna como um lançamento `TRANSFERENCIA` com o mesmo `grupoTransferenciaId`; a tela mostra
 * **uma linha** por transferência, na posição da primeira perna na ordem do servidor (`data desc`, `id desc`).
 * Nenhum valor é recalculado: a linha usa os campos da perna `SAIDA` (ou `ENTRADA`, se a saída faltar) e classifica
 * o par (`completa`/`parcial`/`divergente`) — nunca esconde a linha. O saldo é a F1-T05.
 */

/**
 * Estado do par na lista: `parcial` quando falta uma das pernas, `divergente` quando as duas existem mas não
 * formam o par canônico (versões diferentes ou perna repetida). Só `completa` é editável/excluível (D134/D142).
 */
export type EstadoTransferencia = "completa" | "parcial" | "divergente";

/** A transferência como a lista a exibe (a unidade, não a perna). */
export interface TransferenciaConsolidada {
  /** Chave estável da linha (`grupoId`; para uma perna sem grupo, o id da perna). */
  chave: string;
  grupoId: string | null;
  contaOrigemId: number | null;
  contaDestinoId: number | null;
  valorCentavos: number;
  moeda: string;
  data: string;
  pagoEm: string | null;
  descricao: string;
  versao: number;
  estado: EstadoTransferencia;
}

export type LinhaLancamento =
  | { tipo: "LANCAMENTO"; lancamento: LancamentoFinanceiro }
  | { tipo: "TRANSFERENCIA"; transferencia: TransferenciaConsolidada };

/**
 * Agrupa as pernas por `grupoTransferenciaId` preservando a ordem do servidor.
 *
 * Lançamentos comuns viram uma linha cada. A primeira perna de cada grupo vira a linha da transferência e as
 * demais são consumidas por ela; uma perna `TRANSFERENCIA` sem grupo vira uma linha incompleta (nunca é exibida
 * como receita/despesa).
 */
export function agruparLancamentos(lancamentos: readonly LancamentoFinanceiro[]): LinhaLancamento[] {
  const grupos = new Map<string, LancamentoFinanceiro[]>();
  for (const lancamento of lancamentos) {
    const grupoId = lancamento.grupoTransferenciaId;
    if (lancamento.tipo !== "TRANSFERENCIA" || !grupoId) continue;
    const pernas = grupos.get(grupoId);
    if (pernas) {
      pernas.push(lancamento);
    } else {
      grupos.set(grupoId, [lancamento]);
    }
  }

  const vistas = new Set<string>();
  const linhas: LinhaLancamento[] = [];

  for (const lancamento of lancamentos) {
    if (lancamento.tipo !== "TRANSFERENCIA") {
      linhas.push({ tipo: "LANCAMENTO", lancamento });
      continue;
    }

    const grupoId = lancamento.grupoTransferenciaId;
    if (!grupoId) {
      linhas.push({ tipo: "TRANSFERENCIA", transferencia: consolidar(null, [lancamento]) });
      continue;
    }
    if (vistas.has(grupoId)) continue;

    vistas.add(grupoId);
    linhas.push({ tipo: "TRANSFERENCIA", transferencia: consolidar(grupoId, grupos.get(grupoId) ?? [lancamento]) });
  }

  return linhas;
}

function consolidar(grupoId: string | null, pernas: readonly LancamentoFinanceiro[]): TransferenciaConsolidada {
  const saida = pernas.find((perna) => perna.direcaoTransferencia === "SAIDA") ?? null;
  const entrada = pernas.find((perna) => perna.direcaoTransferencia === "ENTRADA") ?? null;
  const base = saida ?? entrada ?? pernas[0];

  return {
    chave: grupoId ?? `perna-${base.id}`,
    grupoId,
    contaOrigemId: saida?.contaId ?? (base.direcaoTransferencia === "SAIDA" ? base.contaId : null),
    contaDestinoId: entrada?.contaId ?? (base.direcaoTransferencia === "ENTRADA" ? base.contaId : null),
    valorCentavos: base.valorCentavos,
    moeda: base.moeda,
    data: base.data,
    pagoEm: base.pagoEm,
    descricao: base.descricao,
    versao: base.versao,
    estado: estadoDoPar(pernas, saida, entrada),
  };
}

/**
 * Classifica o par para a lista: `completa` exige exatamente as duas pernas canônicas na mesma versão; sem uma
 * direção é `parcial`; com as duas direções mas fora do canônico (versão divergente/perna repetida) é `divergente`.
 */
function estadoDoPar(
  pernas: readonly LancamentoFinanceiro[],
  saida: LancamentoFinanceiro | null,
  entrada: LancamentoFinanceiro | null,
): EstadoTransferencia {
  if (saida === null || entrada === null) return "parcial";
  return pernas.length === 2 && saida.versao === entrada.versao ? "completa" : "divergente";
}
