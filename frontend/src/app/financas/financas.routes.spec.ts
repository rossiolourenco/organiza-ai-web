import { Component } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";
import { RouterTestingHarness } from "@angular/router/testing";
import { of } from "rxjs";

import { routes as rotasDoApp } from "../app.routes";
import { financasGuard } from "./financas.guard";
import { FINANCAS_ROUTES } from "./financas.routes";
import { ModulosService } from "../services/modulos.service";
import { AjusteSaldoService } from "./services/ajuste-saldo.service";
import { CategoriaFinanceiraService } from "./services/categoria-financeira.service";
import { ContaFinanceiraService } from "./services/conta-financeira.service";
import { LancamentoFinanceiroService } from "./services/lancamento-financeiro.service";
import { ResumoFinanceiroService } from "./services/resumo-financeiro.service";
import { SaldoFinanceiroService } from "./services/saldo-financeiro.service";
import { TransferenciaService } from "./services/transferencia.service";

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
        {
          provide: ContaFinanceiraService,
          useValue: { listar: () => of([]) },
        },
        {
          provide: SaldoFinanceiroService,
          useValue: {
            consultar: () =>
              of({
                hoje: "2026-11-29",
                data: "2026-11-29",
                moeda: "BRL",
                contas: [],
                totalRealizadoCentavos: 0,
                totalPrevistoCentavos: 0,
              }),
          },
        },
        {
          provide: ResumoFinanceiroService,
          useValue: {
            consultar: () =>
              of({
                hoje: "2026-11-29",
                mesInicio: "2026-11-01",
                mesFim: "2026-11-30",
                moeda: "BRL",
                saldoTotalCentavos: 0,
                saldoArquivadasCentavos: 0,
                saldoPrevistoFimMesCentavos: 0,
                receitasMesCentavos: 0,
                despesasMesCentavos: 0,
                resultadoMesCentavos: 0,
                despesasPorCategoria: [],
                proximasContas: [],
              }),
          },
        },
        {
          provide: CategoriaFinanceiraService,
          useValue: { listar: () => of([]) },
        },
        {
          provide: LancamentoFinanceiroService,
          useValue: { consultar: () => of({ itens: [], proximoCursor: null, temMais: false }) },
        },
        {
          provide: TransferenciaService,
          useValue: { criar: () => of({}), atualizar: () => of({}), excluir: () => of(undefined) },
        },
        {
          provide: AjusteSaldoService,
          useValue: { criar: () => of({}), atualizar: () => of({}), excluir: () => of(undefined) },
        },
      ],
    });
  }

  it("abre a tela de contas em /financas com a flag ligada", async () => {
    configurar(true);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas");

    expect(TestBed.inject(Router).url).toBe("/financas/contas");
    expect(harness.routeNativeElement?.textContent).toContain("Contas");
    expect(harness.routeNativeElement?.textContent).toContain("Nenhuma conta ainda");
  });

  it("abre o resumo em /financas/resumo com a flag ligada, sem mudar a entrada do módulo (D27/D257)", async () => {
    configurar(true);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/resumo");

    expect(TestBed.inject(Router).url).toBe("/financas/resumo");
    expect(harness.routeNativeElement?.textContent).toContain("Quanto você tem");
    expect(harness.routeNativeElement?.textContent).toContain("O que vence a partir de hoje");
  });

  it("abre a tela de categorias em /financas/categorias com a flag ligada", async () => {
    configurar(true);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/categorias");

    expect(TestBed.inject(Router).url).toBe("/financas/categorias");
    expect(harness.routeNativeElement?.textContent).toContain("Categorias");
    expect(harness.routeNativeElement?.textContent).toContain("Nenhuma categoria ainda");
  });

  it("abre a tela de lançamentos em /financas/lancamentos com a flag ligada", async () => {
    configurar(true);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/lancamentos");

    expect(TestBed.inject(Router).url).toBe("/financas/lancamentos");
    expect(harness.routeNativeElement?.textContent).toContain("Lançamentos");
    expect(harness.routeNativeElement?.textContent).toContain("Nenhum lançamento ainda");
  });

  it("redireciona /financas para /home com a flag desligada, sem quebrar o app", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });

  it("protege também o link direto para /financas/contas com a flag desligada", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/contas");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });

  it("protege também o link direto para /financas/resumo com a flag desligada", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/resumo");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });

  it("protege também o link direto para /financas/categorias com a flag desligada", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/categorias");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });

  it("protege também o link direto para /financas/lancamentos com a flag desligada", async () => {
    configurar(false);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl("/financas/lancamentos");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(harness.routeNativeElement?.textContent).toContain("Início");
  });

  /**
   * Regressão do **wiring real**: o E2E e as specs acima montam uma árvore de rotas própria (`rotas()`), então uma
   * remoção do `loadChildren`/`canActivate` em `app.routes.ts` passaria despercebida. Aqui o módulo real é importado e
   * só a entrada é inspecionada — sem `bootstrapApplication`, sem navegação e sem carregar o app inteiro (A1).
   */
  it("registra /financas no app real com loadChildren e financasGuard na entrada do shell", () => {
    const shell = rotasDoApp.find((rota) => rota.path === "" && rota.children);
    expect(shell).toBeDefined();

    const financas = shell?.children?.find((rota) => rota.path === "financas");
    expect(financas).toBeDefined();
    expect(financas?.component).toBeUndefined();
    expect(typeof financas?.loadChildren).toBe("function");
    expect(financas?.canActivate).toEqual([financasGuard]);
    // As telas continuam vindo das rotas lazy do módulo (nenhuma duplicação no app).
    expect(FINANCAS_ROUTES.map((rota) => rota.path)).toEqual([
      "",
      "resumo",
      "contas",
      "lancamentos",
      "categorias",
    ]);
  });
});
