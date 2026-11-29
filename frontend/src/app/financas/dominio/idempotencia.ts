/**
 * Chave de idempotência dos envios financeiros (RN-100, ADR-0003).
 *
 * A API exige `Idempotency-Key` nas criações e devolve o mesmo resultado para a mesma chave + mesmo conteúdo. A
 * chave é gerada no cliente por envio; não é segredo nem dado da conta e tem apenas que ser improvável de repetir.
 */

/** Fonte de aleatoriedade injetável para o teste; o padrão é `globalThis.crypto`. */
export interface FonteAleatoria {
  randomUUID?: () => string;
}

/**
 * Gera uma chave para o header `Idempotency-Key`.
 *
 * Usa `crypto.randomUUID()` quando o navegador oferece (contexto seguro); sem ele — HTTP em IP de rede local, por
 * exemplo — cai em um identificador baseado em tempo + aleatório, que continua único o suficiente para a chave.
 */
export function chaveIdempotencia(
  fonte: FonteAleatoria | undefined = globalThis.crypto as FonteAleatoria | undefined,
): string {
  if (fonte && typeof fonte.randomUUID === "function") {
    return fonte.randomUUID();
  }

  const agora = Date.now().toString(36);
  const sufixo = Math.random().toString(36).slice(2, 12).padEnd(10, "0");
  return `idem-${agora}-${sufixo}`;
}
