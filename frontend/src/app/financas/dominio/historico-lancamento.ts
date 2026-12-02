import {
  DadosLancamentoHistorico,
  EventoHistoricoLancamento,
} from "../models/consulta-lancamentos";

/**
 * Leitura do histórico de lançamento (F1-T06-web, RF-033/RN-112).
 *
 * A trilha devolve `antes`/`depois` como snapshots JSON; a tela mostra só os campos que conhece, na ordem em que
 * o usuário pensa no lançamento. Nenhum valor é recalculado: a formatação de dinheiro/data fica no componente,
 * que tem a moeda e as listas de conta/categoria. O que este módulo decide é **qual** campo mudou e o rótulo.
 */

/** Campo exibido no histórico, com os valores crus dos snapshots (podem ser `null`/ausentes). */
export interface CampoHistorico {
  campo: string;
  rotulo: string;
  antes: unknown;
  depois: unknown;
}

type CampoConhecido = { campo: string; rotulo: string };

/** Ordem visual dos campos; `versao` e metadados técnicos ficam de fora. */
const CAMPOS_CONHECIDOS: readonly CampoConhecido[] = [
  { campo: "tipo", rotulo: "Tipo" },
  { campo: "direcaoAjuste", rotulo: "Direção do ajuste" },
  { campo: "descricao", rotulo: "Descrição" },
  { campo: "valorCentavos", rotulo: "Valor" },
  { campo: "moeda", rotulo: "Moeda" },
  { campo: "data", rotulo: "Data" },
  { campo: "pagoEm", rotulo: "Pagamento" },
  { campo: "contaId", rotulo: "Conta" },
  { campo: "categoriaId", rotulo: "Categoria" },
  { campo: "observacao", rotulo: "Observação" },
];

/** Rótulo pt-BR da operação da trilha; valores futuros são exibidos como vieram (sem detalhe interno). */
export function rotuloOperacao(operacao: string): string {
  switch (operacao.trim().toUpperCase()) {
    case "CRIAR":
      return "Criado";
    case "ALTERAR":
      return "Alterado";
    case "EXCLUIR":
      return "Excluído";
    default:
      return operacao;
  }
}

/**
 * Campos a mostrar no evento: criação/exclusão mostram o snapshot inteiro conhecido; alteração mostra só o que
 * mudou (comparação estrita, tratando ausente e `null` como o mesmo "sem valor"). Operações futuras com um só
 * lado do snapshot caem no mesmo formato de criação/exclusão.
 */
export function camposDoEvento(evento: EventoHistoricoLancamento): CampoHistorico[] {
  const operacao = evento.operacao.trim().toUpperCase();
  if (operacao === "CRIAR") return doSnapshot(evento.depois, "depois");
  if (operacao === "EXCLUIR") return doSnapshot(evento.antes, "antes");
  if (evento.antes === null || evento.depois === null) {
    return evento.depois !== null ? doSnapshot(evento.depois, "depois") : doSnapshot(evento.antes, "antes");
  }

  return CAMPOS_CONHECIDOS.filter(({ campo }) => !mesmoValor(evento.antes?.[campo], evento.depois?.[campo])).map(
    ({ campo, rotulo }) => ({
      campo,
      rotulo,
      antes: evento.antes?.[campo] ?? null,
      depois: evento.depois?.[campo] ?? null,
    }),
  );
}

function doSnapshot(
  dados: DadosLancamentoHistorico | null,
  lado: "antes" | "depois",
): CampoHistorico[] {
  if (dados === null) return [];
  return CAMPOS_CONHECIDOS.filter(({ campo }) => temValor(dados[campo])).map(({ campo, rotulo }) => ({
    campo,
    rotulo,
    antes: lado === "antes" ? dados[campo] : null,
    depois: lado === "depois" ? dados[campo] : null,
  }));
}

function temValor(valor: unknown): boolean {
  return valor !== null && valor !== undefined && valor !== "";
}

function mesmoValor(antes: unknown, depois: unknown): boolean {
  if (antes === depois) return true;
  return !temValor(antes) && !temValor(depois);
}
