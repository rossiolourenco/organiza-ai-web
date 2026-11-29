import { Injectable, computed, signal } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { Observable, catchError, map, of, shareReplay, tap, timeout } from "rxjs";

import { API_BASE } from "./api.config";

/** IDs de módulo conhecidos pelos clientes (ADR-0011). */
export type ModuloId = "tarefas" | "financas";

/** Contrato de `GET /api/modulos` (F0-T03). Chaves futuras são ignoradas. */
export interface Modulos {
  tarefas: boolean;
  financas: boolean;
}

export const PREFERENCIA_MODULO_KEY = "organiza-modulo-ativo";

/**
 * Estado dos módulos anunciado por `GET /api/modulos`.
 *
 * A leitura é feita uma vez por sessão (o shell autenticado é o dono do ciclo); Finanças só aparece com
 * `financas === true` e qualquer falha da chamada a mantém desligada (falha fechada, ADR-0011). O último módulo
 * usado é uma preferência local do aparelho, não um dado de conta.
 */
@Injectable({ providedIn: "root" })
export class ModulosService {
  private readonly apiUrl = `${API_BASE}/modulos`;
  private readonly estado = signal<Modulos>({ tarefas: true, financas: false });
  private readonly carregadoInterno = signal(false);
  private requisicao?: Observable<Modulos>;
  private geracao = 0;

  /** Último estado conhecido; o padrão é Tarefas ligado e Finanças desligado. */
  readonly modulos = this.estado.asReadonly();
  /** `true` depois da primeira resposta (mesmo quando a chamada falhou). */
  readonly carregado = this.carregadoInterno.asReadonly();
  /** Atalho usado pelo seletor e pelo guard. */
  readonly financasHabilitado = computed(() => this.estado().financas);

  constructor(private http: HttpClient) {}

  /**
   * Lê `GET /api/modulos` no máximo uma vez. Reutiliza a requisição já criada (o guard e o seletor compartilham)
   * e devolve `financas=false` em qualquer erro ou se o servidor não responder em 5 s, para que o app continue em
   * Tarefas e o guard não fique pendurado.
   */
  carregar(): Observable<Modulos> {
    if (!this.requisicao) {
      const geracaoDaRequisicao = this.geracao;
      this.requisicao = this.http.get<Modulos>(this.apiUrl).pipe(
        map((resposta) => ({ tarefas: true, financas: resposta?.financas === true })),
        timeout(5_000),
        catchError(() => of<Modulos>({ tarefas: true, financas: false })),
        tap((modulos) => {
          // Uma resposta que estava em voo quando a sessão foi limpa não pode repovoar o estado.
          if (geracaoDaRequisicao !== this.geracao) return;
          this.estado.set(modulos);
          this.carregadoInterno.set(true);
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.requisicao;
  }

  /**
   * Esquece o estado em memória para a próxima sessão reler `GET /api/modulos`.
   *
   * Chamado quando a área autenticada é destruída (logout, 401 ou saída do shell); a preferência local do
   * aparelho **não** é apagada, porque é uma escolha de dispositivo e não da sessão.
   */
  limpar(): void {
    this.geracao += 1;
    this.requisicao = undefined;
    this.estado.set({ tarefas: true, financas: false });
    this.carregadoInterno.set(false);
  }

  /** Último módulo usado neste aparelho (ADR-0011); padrão Tarefas. */
  ultimoModulo(): ModuloId {
    return this.lerPreferencia() === "financas" ? "financas" : "tarefas";
  }

  /** Grava a preferência local; nunca lança se o armazenamento estiver bloqueado. */
  definirUltimoModulo(modulo: ModuloId): void {
    try {
      localStorage.setItem(PREFERENCIA_MODULO_KEY, modulo);
    } catch {
      // Sem localStorage (modo privado/restrito): a preferência é opcional e o padrão continua valendo.
    }
  }

  private lerPreferencia(): string | null {
    try {
      return localStorage.getItem(PREFERENCIA_MODULO_KEY);
    } catch {
      return null;
    }
  }
}
