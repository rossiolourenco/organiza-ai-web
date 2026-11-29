import { ComponentFixture, TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";
import { WritableSignal, signal } from "@angular/core";
import { of } from "rxjs";

import { ModuloSeletorComponent } from "./modulo-seletor.component";
import { ModuloId, ModulosService } from "../services/modulos.service";

describe("ModuloSeletorComponent", () => {
  let fixture: ComponentFixture<ModuloSeletorComponent>;
  let router: Router;
  let habilitado: WritableSignal<boolean>;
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
            financasHabilitado: habilitado.asReadonly(),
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

  it("não renderiza nem reserva espaço quando Finanças está desligado", async () => {
    await montar(false);

    const host = elemento();
    expect(host.querySelector(".modulo-seletor")).toBeNull();
    expect(host.childElementCount).toBe(0);
    expect(getComputedStyle(host).display).toBe("none");
    expect(getComputedStyle(host).marginBottom).toBe("0px");
    expect(host.getBoundingClientRect().height).toBe(0);
  });

  it("renderiza Tarefas e Finanças quando a flag está ligada", async () => {
    await montar(true);

    expect(botoes().map((botao) => botao.textContent?.trim())).toEqual(["Tarefas", "Finanças"]);
  });

  it("reage quando Finanças chega depois da montagem", async () => {
    await montar(false);
    const host = elemento();
    expect(host.querySelector(".modulo-seletor")).toBeNull();
    expect(getComputedStyle(host).display).toBe("none");

    habilitado.set(true);
    fixture.detectChanges();

    expect(getComputedStyle(host).display).not.toBe("none");
    expect(botoes().map((botao) => botao.textContent?.trim())).toEqual(["Tarefas", "Finanças"]);
  });

  it("mantém os botões acessíveis e sem texto transbordando na sidebar colapsada", async () => {
    await montar(true);
    (elemento().parentElement as HTMLElement).classList.add("collapsed");
    fixture.detectChanges();

    const botoesColapsados = botoes();
    expect(botoesColapsados.length).toBe(2);
    expect(botoesColapsados[0].getAttribute("aria-label")).toBe("Tarefas");
    expect(botoesColapsados[0].getAttribute("title")).toBe("Tarefas");
    expect(botoesColapsados[1].getAttribute("aria-label")).toBe("Finanças");
    expect(botoesColapsados[1].getAttribute("title")).toBe("Finanças");

    const rotulos = Array.from(elemento().querySelectorAll(".modulo-seletor .rotulo")) as HTMLElement[];
    expect(rotulos.length).toBe(2);
    expect(rotulos.every((rotulo) => getComputedStyle(rotulo).display === "none")).toBeTrue();
    expect(getComputedStyle(botoesColapsados[0], "::after").content).toContain("T");
    expect(getComputedStyle(botoesColapsados[1], "::after").content).toContain("F");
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
