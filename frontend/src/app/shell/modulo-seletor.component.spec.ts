import { ComponentFixture, TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";
import { computed, signal } from "@angular/core";
import { of } from "rxjs";

import { ModuloSeletorComponent } from "./modulo-seletor.component";
import { ModuloId, ModulosService } from "../services/modulos.service";

describe("ModuloSeletorComponent", () => {
  let fixture: ComponentFixture<ModuloSeletorComponent>;
  let router: Router;
  let habilitado = signal(false);
  let ultimo: ModuloId = "tarefas";
  let escolhas: ModuloId[] = [];

  async function montar(
    financas: boolean,
    preferencia: ModuloId = "tarefas",
    url = "/",
  ): Promise<void> {
    habilitado = signal(financas);
    ultimo = preferencia;
    escolhas = [];

    await TestBed.configureTestingModule({
      imports: [ModuloSeletorComponent],
      providers: [
        provideRouter([]),
        {
          provide: ModulosService,
          useValue: {
            financasHabilitado: computed(() => habilitado()),
            carregar: () => of({ tarefas: true, financas: habilitado() }),
            ultimoModulo: () => ultimo,
            definirUltimoModulo: (modulo: ModuloId) => {
              ultimo = modulo;
              escolhas.push(modulo);
            },
          },
        },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    Object.defineProperty(router, "url", { configurable: true, get: () => url });
    spyOn(router, "navigate").and.resolveTo(true);
    spyOn(router, "navigateByUrl").and.resolveTo(true);

    fixture = TestBed.createComponent(ModuloSeletorComponent);
    fixture.detectChanges();
  }

  function elemento(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function botoes(): HTMLButtonElement[] {
    return Array.from(elemento().querySelectorAll(".modulo-seletor button")) as HTMLButtonElement[];
  }

  it("não renderiza o seletor quando Finanças está desligado", async () => {
    await montar(false);

    expect(elemento().querySelector(".modulo-seletor")).toBeNull();
  });

  it("renderiza Tarefas e Finanças quando a flag está ligada", async () => {
    await montar(true);

    expect(botoes().map((botao) => botao.textContent?.trim())).toEqual(["Tarefas", "Finanças"]);
  });

  it("navega para Finanças e grava a preferência", async () => {
    await montar(true);

    botoes()[1].click();
    fixture.detectChanges();

    expect(escolhas).toEqual(["financas"]);
    expect(router.navigate).toHaveBeenCalledWith(["/financas"]);
    expect(botoes()[1].classList.contains("active")).toBeTrue();
    expect(botoes()[1].getAttribute("aria-pressed")).toBe("true");
  });

  it("navega para Tarefas e grava a preferência", async () => {
    await montar(true, "financas", "/financas");

    botoes()[0].click();

    expect(escolhas).toEqual(["tarefas"]);
    expect(router.navigate).toHaveBeenCalledWith(["/home"]);
  });

  it("retoma Finanças uma vez ao cair na home com a flag ligada", async () => {
    await montar(true, "financas", "/home");

    expect(router.navigateByUrl).toHaveBeenCalledWith("/financas", { replaceUrl: true });
  });

  it("não retoma Finanças com preferência Tarefas", async () => {
    await montar(true, "tarefas", "/home");

    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it("não retoma Finanças com a flag desligada", async () => {
    await montar(false, "financas", "/home");

    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it("não retoma Finanças fora da home (link direto para Tarefas)", async () => {
    await montar(true, "financas", "/tarefas");

    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });
});
