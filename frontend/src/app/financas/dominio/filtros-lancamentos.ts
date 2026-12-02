import { TipoLancamentoFinanceiro } from "../models/lancamento-financeiro";
import {
  FiltrosLancamentos,
  StatusLancamento,
} from "../models/consulta-lancamentos";
import { dataApiValida } from "./data";

/**
 * Filtros da consulta de lançamentos: validação de URL, serialização e utilidades puras (F1-T06-web).
 *
 * A URL guarda apenas filtros **estruturados** (`de`, `ate`, `contaId`, `categoriaId`, `status`, `tipo`). O
 * `texto` de busca fica só em memória: descrição/observação não deve aparecer em histórico do navegador,
 * bookmarks ou links compartilhados (W4/D196). A consulta em si ainda leva `?texto=` à API e esse parâmetro pode
 * ser registrado no access log do servidor — risco aceito (R21), com mitigação no Nginx/F1-T10 (`log_format` sem
 * query ou busca por POST). A autoridade das regras continua no servidor; aqui é só UX para não enviar uma
 * consulta que já nasce inválida.
 */

/** Menor e maior comprimento aceitos para o texto de busca (`texto` > 100 é 400 na API). */
export const MAX_TEXTO_BUSCA = 100;

/** Interface mínima de `ParamMap`/`URLSearchParams` usada pela leitura da URL (testável sem Router). */
export interface ParametrosUrl {
  get(nome: string): string | null;
  /** Chaves presentes na URL; permite comparar a forma canônica (o `ParamMap` real sempre as expõe). */
  keys?: readonly string[];
}

const STATUS_VALIDOS: readonly StatusLancamento[] = ["PAGO", "PENDENTE"];
const TIPOS_VALIDOS: readonly TipoLancamentoFinanceiro[] = ["RECEITA", "DESPESA", "TRANSFERENCIA", "AJUSTE"];

/**
 * Lê os filtros da URL aplicando a mesma validação de borda do contrato.
 *
 * Valores ausentes/inválidos são ignorados (a tela abre sem aquele filtro); se `de > ate`, o período inteiro é
 * descartado, porque metade dele não tem significado. `texto` nunca é lido da URL (ver o comentário do módulo).
 */
export function lerFiltrosDaUrl(params: ParametrosUrl): FiltrosLancamentos {
  let de = dataDoParametro(params.get("de"));
  let ate = dataDoParametro(params.get("ate"));
  if (de !== null && ate !== null && de > ate) {
    de = null;
    ate = null;
  }

  return {
    de,
    ate,
    contaId: idDoParametro(params.get("contaId")),
    categoriaId: idDoParametro(params.get("categoriaId")),
    status: statusDoParametro(params.get("status")),
    tipo: tipoDoParametro(params.get("tipo")),
    texto: null,
  };
}

/** Parâmetros da URL com só os filtros estruturados aplicados (nunca `texto`). */
export function filtrosParaUrl(filtros: FiltrosLancamentos): Record<string, string> {
  const params: Record<string, string> = {};
  if (filtros.de !== null) params["de"] = filtros.de;
  if (filtros.ate !== null) params["ate"] = filtros.ate;
  if (filtros.contaId !== null) params["contaId"] = String(filtros.contaId);
  if (filtros.categoriaId !== null) params["categoriaId"] = String(filtros.categoriaId);
  if (filtros.status !== null) params["status"] = filtros.status;
  if (filtros.tipo !== null) params["tipo"] = filtros.tipo;
  return params;
}

/**
 * `true` quando a URL atual difere da forma canônica dos filtros lidos (valor inválido descartado, `texto` presente
 * ou chave desconhecida). A tela usa isso para `replaceUrl` uma vez na abertura, sem criar entrada no histórico e
 * sem manter busca em link/bookmark (D196/W4).
 */
export function urlForaDaCanonica(params: ParametrosUrl, filtros: FiltrosLancamentos): boolean {
  const esperados = filtrosParaUrl(filtros);
  const chavesEsperadas = Object.keys(esperados);
  if (!params.keys) {
    return chavesEsperadas.some((campo) => params.get(campo) !== esperados[campo]);
  }

  if (params.keys.length !== chavesEsperadas.length) return true;
  return params.keys.some(
    (campo) => !Object.prototype.hasOwnProperty.call(esperados, campo) || params.get(campo) !== esperados[campo],
  );
}

/**
 * Chave estável dos filtros que vivem na URL, na mesma ordem das chaves.
 *
 * Usada para não recarregar duas vezes quando a navegação só ecoa o que a própria tela aplicou. Como o `texto`
 * não entra na URL, ele também não entra na chave: mudar só a busca recarrega sob demanda, sem navegar.
 */
export function chaveDaUrl(filtros: FiltrosLancamentos): string {
  const params = filtrosParaUrl(filtros);
  return Object.keys(params)
    .sort()
    .map((campo) => `${campo}=${params[campo]}`)
    .join("&");
}

/** `true` quando ao menos um filtro (inclusive o texto em memória) está aplicado. */
export function filtrosAtivos(filtros: FiltrosLancamentos): boolean {
  return (
    filtros.de !== null ||
    filtros.ate !== null ||
    filtros.contaId !== null ||
    filtros.categoriaId !== null ||
    filtros.status !== null ||
    filtros.tipo !== null ||
    (filtros.texto !== null && filtros.texto.trim() !== "")
  );
}

/** Normaliza o texto de busca (NFC + `strip`) e recusa vazio ou acima de 100; a API aplica o resto. */
export function normalizarTextoBusca(texto: string | null | undefined): string | null {
  if (typeof texto !== "string") return null;
  const normalizado = texto.normalize("NFC").trim();
  if (!normalizado || normalizado.length > MAX_TEXTO_BUSCA) return null;
  return normalizado;
}

/** Filtros a partir do formulário: trim no texto e descarte de vazio (os demais já vêm tipados). */
export function filtrosDoFormulario(valores: {
  de: string | null;
  ate: string | null;
  contaId: number | null;
  categoriaId: number | null;
  status: StatusLancamento | null;
  tipo: TipoLancamentoFinanceiro | null;
  texto: string;
}): FiltrosLancamentos {
  return {
    de: valores.de,
    ate: valores.ate,
    contaId: valores.contaId,
    categoriaId: valores.categoriaId,
    status: valores.status,
    tipo: valores.tipo,
    texto: normalizarTextoBusca(valores.texto),
  };
}

/** Filtros padrão para um formulário limpo (texto como string vazia). */
export function filtrosParaFormulario(filtros: FiltrosLancamentos): {
  de: string | null;
  ate: string | null;
  contaId: number | null;
  categoriaId: number | null;
  status: StatusLancamento | null;
  tipo: TipoLancamentoFinanceiro | null;
  texto: string;
} {
  return {
    de: filtros.de,
    ate: filtros.ate,
    contaId: filtros.contaId,
    categoriaId: filtros.categoriaId,
    status: filtros.status,
    tipo: filtros.tipo,
    texto: filtros.texto ?? "",
  };
}

function dataDoParametro(texto: string | null): string | null {
  if (texto === null) return null;
  const valor = texto.trim();
  return dataApiValida(valor) ? valor : null;
}

function idDoParametro(texto: string | null): number | null {
  if (texto === null) return null;
  const valor = texto.trim();
  if (!/^\d+$/.test(valor)) return null;
  const id = Number(valor);
  return Number.isSafeInteger(id) && id > 0 ? id : null;
}

function statusDoParametro(texto: string | null): StatusLancamento | null {
  if (texto === null) return null;
  const valor = texto.trim() as StatusLancamento;
  return STATUS_VALIDOS.includes(valor) ? valor : null;
}

function tipoDoParametro(texto: string | null): TipoLancamentoFinanceiro | null {
  if (texto === null) return null;
  const valor = texto.trim() as TipoLancamentoFinanceiro;
  return TIPOS_VALIDOS.includes(valor) ? valor : null;
}
