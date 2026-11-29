import { Component } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";
import { RouterTestingHarness } from "@angular/router/testing";
import { of } from "rxjs";

import { financasGuard } from "./financas.guard";
import { FINANCAS_ROUTES } from "./financas.routes";
import { ModulosService } from "../services/modulos.service";

@Component({
  standalone: true,
  template: '<p class="home-stub">Início</p>',
})
class HomeStubComponent {}

function rotas() {
  return [
    { path: "home", component: HomeStubComponent },
    {
      path: "financas",
      canActivate: [financasGuard],
      loadChildren: () => Promise.resolve(FINANCAS_ROUTES),
    },
  ];
}

describe("rotas de Finanças", () => {
  function configurar(habilitado: boolean): void {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(rotas()),
        {
          provide: ModulosService,
          useValue: {
            carregar: () => of({ tarefas: true, financas: habilitado }),
            definirUltimoModulo: () => undefined,
          },
        },
      ],
    });
  }

  it("renderiza a casca honesta em /financas com a flag ligada", async () => {
    configurar(true);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas");

    expect(harness.routeNativeElement?.textContent).toContain("Finanças ainda não tem telas nesta versão");
  });

  it("redireciona /financas para /home com a flag desligada, sem quebrar o app", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });
});
