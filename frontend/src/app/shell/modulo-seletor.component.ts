import { Component, OnDestroy, OnInit } from "@angular/core";
import { NavigationEnd, Router } from "@angular/router";
import { Subscription, filter } from "rxjs";

import { ModuloId, ModulosService } from "../services/modulos.service";

/**
 * Seletor "Tarefas | Finanças" do topo da barra lateral (ADR-0011).
 *
 * Só aparece quando `GET /api/modulos` anuncia Finanças habilitado. A escolha é lembrada por aparelho e o
 * último módulo é retomado no máximo uma vez por carregamento, apenas quando a rota de entrada é `/home`.
 */
@Component({
  selector: "app-modulo-seletor",
  standalone: true,
  templateUrl: "./modulo-seletor.component.html",
  styleUrl: "./modulo-seletor.component.css",
})
export class ModuloSeletorComponent implements OnInit, OnDestroy {
  moduloAtivo: ModuloId = "tarefas";

  private navegacao?: Subscription;
  private carga?: Subscription;

  constructor(
    public modulos: ModulosService,
    private router: Router,
  ) {}

  ngOnInit(): void {
    this.atualizarModuloAtivo(this.router.url);
    this.navegacao = this.router.events
      .pipe(filter((evento): evento is NavigationEnd => evento instanceof NavigationEnd))
      .subscribe((evento) => this.atualizarModuloAtivo(evento.urlAfterRedirects));

    // Dispara a leitura única (compartilhada com o guard) e retoma a preferência uma vez, logo após a carga.
    // Só age quando a rota de entrada é `/home`; links diretos e cliques posteriores em Início não são desviados.
    this.carga = this.modulos
      .carregar()
      .subscribe(() => this.retomarUltimoModulo(this.router.url));
  }

  ngOnDestroy(): void {
    this.navegacao?.unsubscribe();
    this.carga?.unsubscribe();
  }

  selecionarModulo(modulo: ModuloId): void {
    if (modulo === "financas" && !this.modulos.financasHabilitado()) return;
    this.modulos.definirUltimoModulo(modulo);
    this.moduloAtivo = modulo;
    void this.router.navigate([modulo === "financas" ? "/financas" : "/home"]);
  }

  private atualizarModuloAtivo(url: string): void {
    this.moduloAtivo = url.startsWith("/financas") ? "financas" : "tarefas";
  }

  private retomarUltimoModulo(url: string): void {
    if (url !== "/home" || !this.modulos.financasHabilitado()) return;
    if (this.modulos.ultimoModulo() === "financas") {
      void this.router.navigateByUrl("/financas", { replaceUrl: true });
    }
  }
}
