/**
 * Datas de negócio no cliente (ADR-0003/ARQUITETURA §3): a API usa `DATE` sem fuso no formato `AAAA-MM-DD`.
 *
 * Nenhuma função aqui constrói `Date` a partir da string, para não deslocar um dia em fusos negativos.
 */

const DATA_API = /^(\d{4})-(\d{2})-(\d{2})$/;
const DATA_BR = /^(\d{1,2})\/(\d{1,2})\/(\d{4})$/;

function bissexto(ano: number): boolean {
  return (ano % 4 === 0 && ano % 100 !== 0) || ano % 400 === 0;
}

function diasNoMes(ano: number, mes: number): number {
  if (mes === 2) return bissexto(ano) ? 29 : 28;
  if (mes === 4 || mes === 6 || mes === 9 || mes === 11) return 30;
  return 31;
}

function dataValida(ano: number, mes: number, dia: number): boolean {
  if (ano < 1 || mes < 1 || mes > 12 || dia < 1) return false;
  return dia <= diasNoMes(ano, mes);
}

/** `true` somente para `AAAA-MM-DD` com data existente no calendário. */
export function dataApiValida(texto: string | null | undefined): boolean {
  if (typeof texto !== "string") return false;
  const encontrado = DATA_API.exec(texto);
  if (!encontrado) return false;
  return dataValida(Number(encontrado[1]), Number(encontrado[2]), Number(encontrado[3]));
}

/**
 * Converte `AAAA-MM-DD` (API) em `dd/mm/aaaa` (exibição), sem tocar em fuso.
 * Devolve `null` para texto vazio, formato diferente ou data impossível.
 */
export function formatarDataApi(texto: string | null | undefined): string | null {
  if (typeof texto !== "string" || !dataApiValida(texto)) return null;
  const [ano, mes, dia] = texto.split("-");
  return `${dia}/${mes}/${ano}`;
}

/**
 * Converte `dd/mm/aaaa` (aceita `d/m/aaaa`) em `AAAA-MM-DD` (API).
 * Devolve `null` para texto vazio, formato diferente ou data impossível.
 */
export function lerDataApi(texto: string | null | undefined): string | null {
  if (typeof texto !== "string") return null;
  const encontrado = DATA_BR.exec(texto.trim());
  if (!encontrado) return null;

  const dia = Number(encontrado[1]);
  const mes = Number(encontrado[2]);
  const ano = Number(encontrado[3]);
  if (!dataValida(ano, mes, dia)) return null;

  return `${encontrado[3]}-${String(mes).padStart(2, "0")}-${String(dia).padStart(2, "0")}`;
}

/**
 * Data civil de "hoje" no fuso do aparelho, no formato da API (`AAAA-MM-DD`).
 *
 * É o padrão do saldo inicial na tela de contas. Usa `Date` apenas para ler o calendário local (ano/mês/dia) —
 * nunca para converter uma string `AAAA-MM-DD`, que deslocaria um dia em fuso negativo (F0-T08).
 */
export function dataHojeApi(agora: Date = new Date()): string {
  const ano = String(agora.getFullYear()).padStart(4, "0");
  const mes = String(agora.getMonth() + 1).padStart(2, "0");
  const dia = String(agora.getDate()).padStart(2, "0");
  return `${ano}-${mes}-${dia}`;
}

/**
 * Formata um **instante** ISO-8601 (ex.: `ocorridoEm` da trilha) em `dd/mm/aaaa hh:mm` no fuso do aparelho.
 *
 * Diferente de `formatarDataApi`, aqui a conversão de fuso é correta e desejada: o valor é um `TIMESTAMPTZ`, não
 * uma data civil. Devolve `null` para texto vazio, valor não-string ou instante inválido — a tela mostra `—`.
 */
export function formatarDataHoraApi(texto: string | null | undefined): string | null {
  if (typeof texto !== "string") return null;
  const valor = texto.trim();
  // `ocorridoEm` é um instante ISO-8601 (data + hora); uma data civil `AAAA-MM-DD` não entra aqui.
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/.test(valor)) return null;
  const instante = new Date(valor);
  if (Number.isNaN(instante.getTime())) return null;
  return new Intl.DateTimeFormat("pt-BR", { dateStyle: "short", timeStyle: "short" }).format(instante);
}

/** Aplica a máscara `dd/mm/aaaa` sobre os dígitos informados (máximo 8), preservando o parcial. */
export function mascararData(texto: string | null | undefined): string {
  const digitos = typeof texto === "string" ? texto.replace(/\D/g, "").slice(0, 8) : "";
  if (digitos.length <= 2) return digitos;
  if (digitos.length <= 4) return `${digitos.slice(0, 2)}/${digitos.slice(2)}`;
  return `${digitos.slice(0, 2)}/${digitos.slice(2, 4)}/${digitos.slice(4)}`;
}
