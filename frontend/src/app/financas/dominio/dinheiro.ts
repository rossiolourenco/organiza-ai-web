/**
 * Dinheiro no cliente: apenas formatação e leitura (ADR-0003).
 *
 * O valor é sempre inteiro de centavos + moeda; nenhum cálculo autoritativo e nenhum arredondamento acontecem
 * aqui (ADR-0009). A formatação não usa `centavos / 100` para não depender de ponto flutuante.
 */

const SIMBOLO_PREFIXO = /^R\$\s*/i;
const MOEDA_ISO = /^[A-Z]{3}$/;

const formatadorInteiro = new Intl.NumberFormat("pt-BR", { maximumFractionDigits: 0 });
const formatadoresMoeda = new Map<string, Intl.NumberFormat>();

function formatadorDaMoeda(moeda: string): Intl.NumberFormat {
  const existente = formatadoresMoeda.get(moeda);
  if (existente) return existente;

  // O modelo de centavos (ADR-0003) fixa 2 casas; moedas sem centavos (ex.: JPY) ficam para a Fase 4.
  const criado = new Intl.NumberFormat("pt-BR", {
    style: "currency",
    currency: moeda,
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  formatadoresMoeda.set(moeda, criado);
  return criado;
}

/**
 * Formata centavos em pt-BR (`123456` + `BRL` → `R$ 1.234,56`; negativo → `-R$ 1.234,56`).
 *
 * Exige inteiro no intervalo seguro de `number` (o JSON da API já não representa centavos acima de
 * `Number.MAX_SAFE_INTEGER`) e moeda ISO 4217 de 3 letras. Lança `RangeError`/`TypeError` na violação — é erro de
 * programação, não dado de usuário.
 */
export function formatarCentavos(centavos: number, moeda = "BRL"): string {
  if (!Number.isInteger(centavos) || !Number.isSafeInteger(centavos)) {
    throw new RangeError("Centavos precisa ser um inteiro seguro.");
  }
  if (!MOEDA_ISO.test(moeda)) {
    throw new TypeError("Moeda precisa ser um código ISO 4217 de 3 letras maiúsculas.");
  }

  const negativo = centavos < 0;
  const absoluto = Math.abs(centavos);
  const inteiros = Math.trunc(absoluto / 100);
  const resto = absoluto % 100;

  const partes = formatadorDaMoeda(moeda).formatToParts(0);
  const simbolo = partes.find((parte) => parte.type === "currency")?.value;
  if (!simbolo) {
    throw new TypeError(`Moeda sem símbolo reconhecido: ${moeda}.`);
  }
  const separadorDecimal = partes.find((parte) => parte.type === "decimal")?.value ?? ",";

  const agrupado = formatadorInteiro.format(inteiros);
  const texto = `${simbolo} ${agrupado}${separadorDecimal}${String(resto).padStart(2, "0")}`;
  return negativo ? `-${texto}` : texto;
}

/**
 * Lê um valor digitado/colado e devolve centavos, ou `null` quando o texto não é um valor válido.
 *
 * Aceita `1.234,56`, `1234,56`, `1234`, `R$ 1.234,56` e o ponto decimal da RN-002 (`1234.56`). Rejeita letras,
 * vazio, mais de 2 casas decimais, negativos e valores fora do intervalo seguro de `number`. Não usa
 * `parseFloat`: o inteiro é montado a partir dos dígitos.
 */
export function lerCentavos(texto: string | null | undefined): number | null {
  if (typeof texto !== "string") return null;

  let limpo = texto.trim();
  if (!limpo) return null;
  limpo = limpo.replace(SIMBOLO_PREFIXO, "").trim();
  if (!limpo) return null;

  if (limpo.includes(",")) return lerComVirgula(limpo);
  if (limpo.includes(".")) return lerComPonto(limpo);
  return /^\d+$/.test(limpo) ? montarCentavos(limpo, "") : null;
}

function lerComVirgula(texto: string): number | null {
  // Com vírgula, o ponto só pode ser separador de milhar em grupos de 3 (1.234,56) ou não existir (1234,56).
  const encontrado = /^(?:(\d{1,3}(?:\.\d{3})+)|(\d+)),(\d{1,2})$/.exec(texto);
  if (!encontrado) return null;

  const inteiros = (encontrado[1] || encontrado[2] || "").replace(/\./g, "");
  return montarCentavos(inteiros, encontrado[3] ?? "");
}

function lerComPonto(texto: string): number | null {
  // 1.234 / 1.234.567: milhar pt-BR. 1234.56 / 12.34: ponto decimal da RN-002 (1 ou 2 casas).
  if (/^\d{1,3}(?:\.\d{3})+$/.test(texto)) {
    return montarCentavos(texto.replace(/\./g, ""), "");
  }

  const decimal = /^(\d+)\.(\d{1,2})$/.exec(texto);
  if (!decimal) return null;
  return montarCentavos(decimal[1] ?? "", decimal[2] ?? "");
}

function montarCentavos(inteiros: string, fracao: string): number | null {
  const normalizados = inteiros.replace(/^0+(?=\d)/, "");
  const centavos = Number(normalizados) * 100 + Number((fracao + "00").slice(0, 2));
  return Number.isSafeInteger(centavos) ? centavos : null;
}
