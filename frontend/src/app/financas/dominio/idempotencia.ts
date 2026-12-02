/**
 * Chave de idempotência dos envios financeiros (RN-100, ADR-0003).
 *
 * A API exige `Idempotency-Key` nas criações e devolve o mesmo resultado para a mesma chave + mesmo conteúdo. A
 * chave é gerada no cliente por envio; não é segredo nem dado da conta e tem apenas que ser improvável de repetir.
 */

/** Fonte de aleatoriedade injetável para o teste; o padrão é `globalThis.crypto`. */
export interface FonteAleatoria {
  randomUUID?: () => string;
  getRandomValues?: (destino: Uint8Array) => Uint8Array;
}

/** Contador do último recurso: só é usado em ambiente sem Web Crypto (nenhum navegador suportado hoje). */
let contadorLocal = 0;

/**
 * Gera uma chave para o header `Idempotency-Key`.
 *
 * Usa `crypto.randomUUID()` quando o navegador oferece (contexto seguro). Em contexto não seguro (HTTP em IP de rede
 * local, por exemplo) a `randomUUID` não existe, mas `crypto.getRandomValues` continua disponível: 16 bytes
 * aleatórios viram 32 caracteres hex (D37). Só um ambiente sem Web Crypto cai em tempo + contador local.
 */
export function chaveIdempotencia(
  fonte: FonteAleatoria | undefined = globalThis.crypto as FonteAleatoria | undefined,
): string {
  if (fonte && typeof fonte.randomUUID === "function") {
    return fonte.randomUUID();
  }

  if (fonte && typeof fonte.getRandomValues === "function") {
    const bytes = new Uint8Array(16);
    fonte.getRandomValues(bytes);
    return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
  }

  contadorLocal = (contadorLocal + 1) % 0x1000000;
  return `idem-${Date.now().toString(36)}-${contadorLocal.toString(36).padStart(5, "0")}`;
}
