import { HttpErrorResponse } from "@angular/common/http";

/**
 * Problem Details (RFC 9457) como a API responde (ADR-0007): `message` é mantido para compatibilidade,
 * `code` é estável e `errors[]` traz a validação por campo.
 */
export interface ProblemaApi {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  message?: string;
  code?: string;
  errors?: ErroCampoApi[];
}

export interface ErroCampoApi {
  campo: string;
  mensagem: string;
}

/** Texto e campos que o formulário consegue exibir, sem detalhe técnico do servidor. */
export interface ErroDeFormulario {
  mensagem: string;
  campos: Record<string, string>;
}

const MENSAGENS_POR_CODIGO = new Map<string, string>([
  ["DADOS_INVALIDOS", "Confira os dados informados e tente novamente."],
  ["CONFLITO", "Este registro foi alterado por outra pessoa. Recarregue e tente novamente."],
  [
    "CHAVE_IDEMPOTENCIA_REUTILIZADA",
    "Esta ação já foi enviada com outros dados. Recarregue a página e tente novamente.",
  ],
  ["NAO_AUTENTICADO", "Sua sessão expirou. Entre novamente para continuar."],
]);

const CHAVES_PROIBIDAS = new Set(["__proto__", "constructor", "prototype"]);
const MENSAGEM_GENERICA = "Não foi possível concluir a ação. Tente novamente.";

/**
 * Converte um `HttpErrorResponse` no que o formulário precisa: uma mensagem pt-BR e as mensagens por campo.
 *
 * - `message` só é usado em 4xx (compatibilidade com o contrato atual);
 * - `code` conhecido tem texto próprio;
 * - 5xx, status 0 (rede) e corpo inválido caem em texto fixo — `detail`, `message` e `errors[]` do servidor
 *   nunca são exibidos em erro interno (ADR-0007 e `security-core.md`);
 * - `detail` nunca é lido, porque em 4xx ele é cópia de `message`.
 */
export function traduzirErroApi(erro: HttpErrorResponse): ErroDeFormulario {
  const status = typeof erro?.status === "number" ? erro.status : 0;
  const corpo = lerCorpo(erro);
  const erroExterno = status > 0 && status < 500;

  const campos = erroExterno ? lerCampos(corpo?.errors) : {};

  if (erroExterno) {
    const codigo = typeof corpo?.code === "string" ? corpo.code : "";
    const mensagemDoCodigo = MENSAGENS_POR_CODIGO.get(codigo);
    if (mensagemDoCodigo) return { mensagem: mensagemDoCodigo, campos };

    const mensagem = typeof corpo?.message === "string" ? corpo.message.trim() : "";
    if (mensagem) return { mensagem, campos };
  }

  return { mensagem: mensagemPorStatus(status), campos };
}

function lerCorpo(erro: HttpErrorResponse): ProblemaApi | null {
  const corpo: unknown = erro?.error;
  if (typeof corpo !== "object" || corpo === null) return null;
  return corpo as ProblemaApi;
}

function lerCampos(erros: unknown): Record<string, string> {
  const campos: Record<string, string> = {};
  if (!Array.isArray(erros)) return campos;

  for (const item of erros) {
    if (typeof item !== "object" || item === null) continue;
    const { campo, mensagem } = item as ErroCampoApi;
    if (typeof campo !== "string" || typeof mensagem !== "string") continue;

    const chave = campo.trim();
    const texto = mensagem.trim();
    if (!chave || !texto || CHAVES_PROIBIDAS.has(chave)) continue;
    campos[chave] = texto;
  }
  return campos;
}

function mensagemPorStatus(status: number): string {
  if (status === 0) {
    return "Não foi possível falar com o servidor. Verifique sua conexão e tente novamente.";
  }
  if (status === 401) return "Sua sessão expirou. Entre novamente para continuar.";
  if (status === 403) return "Você não tem permissão para esta ação.";
  if (status === 404) return "Não encontramos o que você procura.";
  if (status === 409) {
    return "Este registro foi alterado por outra pessoa. Recarregue e tente novamente.";
  }
  if (status === 429) return "Muitas tentativas. Aguarde um instante e tente novamente.";
  if (status >= 500) {
    return "Não foi possível concluir a ação agora. Tente novamente em alguns instantes.";
  }
  return MENSAGEM_GENERICA;
}
