import { ComponentFixture, TestBed } from "@angular/core/testing";
import { WritableSignal, signal } from "@angular/core";
import { Router, provideRouter } from "@angular/router";
import { of } from "rxjs";

import { AppShellComponent } from "./app-shell.component";
import { ModulosService } from "../services/modulos.service";
import { SessionService } from "../services/session.service";
import { ThemeService } from "../services/theme.service";

describe("AppShellComponent", () => {
  let fixture: ComponentFixture<AppShellComponent>;
  let router: Router;
  let limparChamado: boolean;
  let limparModulos: boolean;
  let financasHabilitado: WritableSignal<boolean>;

  async function montar(papel: "USER" | "ADMIN" | "SUPER_ADMIN" = "USER", financas = false): Promise<void> {
    limparChamado = false;
    limparModulos = false;
    financasHabilitado = signal(financas);
    await TestBed.configureTestingModule({
      imports: [AppShellComponent],
      providers: [
        provideRouter([]),
        {
          provide: SessionService,
          useValue: {
            usuario: () => ({ id: 1, nome: "Ana Silva", email: "ana@example.invalid", papel }),
            limpar: () => {
              limparChamado = true;
            },
          },
        },
        { provide: ThemeService, useValue: { dark: false, alternar: () => undefined } },
        {
          provide: ModulosService,
          useValue: {
            financasHabilitado: financasHabilitado.asReadonly(),
            carregar: () => of({ tarefas: true, financas: financasHabilitado() }),
            ultimoModulo: () => "tarefas",
            definirUltimoModulo: () => undefined,
            limpar: () => {
              limparModulos = true;
            },
          },
        },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    spyOn(router, "navigate").and.resolveTo(true);
    localStorage.removeItem("organiza-sidebar-collapsed");
    fixture = TestBed.createComponent(AppShellComponent);
    fixture.detectChanges();
  }

  function elemento(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it("renderiza a navegação completa e a identidade Premium", async () => {
    await montar();

    expect(elemento().querySelector(".brand-text")?.textContent).toContain("Premium Experience");
    const links = Array.from(elemento().querySelectorAll(".admin-nav a")) as HTMLAnchorElement[];
    expect(links.map((a) => a.textContent?.trim())).toEqual([
      "Início", "Tarefas", "Planejar", "Foco", "Hábitos", "Revisão", "Categorias", "Lixeira",
    ]);
  });

  it("posiciona o seletor de módulo no topo da barra lateral", async () => {
    await montar();

    const seletor = elemento().querySelector(".admin-sidebar app-modulo-seletor");
    expect(seletor).not.toBeNull();
    expect(seletor?.previousElementSibling?.classList.contains("admin-brand")).toBeTrue();
  });

  it("mostra a navegação inferior no mobile com cinco itens", async () => {
    await montar();

    const nav = elemento().querySelector(".user-bottom-nav") as HTMLElement;
    const itens = Array.from(nav.querySelectorAll("a")) as HTMLAnchorElement[];
    expect(itens.map((a) => a.textContent?.trim())).toEqual([
      "Início", "Tarefas", "Planejar", "Foco", "Perfil",
    ]);
    expect(nav.classList.contains("com-financas")).toBeFalse();
  });

  it("acrescenta Finanças à navegação inferior somente com a flag ligada", async () => {
    await montar("USER", true);

    const nav = elemento().querySelector(".user-bottom-nav") as HTMLElement;
    const itens = Array.from(nav.querySelectorAll("a")) as HTMLAnchorElement[];
    expect(itens.map((a) => a.textContent?.trim())).toEqual([
      "Início", "Tarefas", "Planejar", "Foco", "Finanças", "Perfil",
    ]);
    expect(itens.some((a) => a.getAttribute("href") === "/financas")).toBeTrue();
    expect(nav.classList.contains("com-financas")).toBeTrue();
  });

  it("reage quando Finanças chega depois da montagem", async () => {
    await montar("USER", false);

    const antes = elemento().querySelector(".user-bottom-nav") as HTMLElement;
    expect(antes.querySelectorAll("a").length).toBe(5);
    expect(antes.classList.contains("com-financas")).toBeFalse();

    financasHabilitado.set(true);
    fixture.detectChanges();

    const depois = elemento().querySelector(".user-bottom-nav") as HTMLElement;
    expect(Array.from(depois.querySelectorAll("a")).map((a) => a.textContent?.trim())).toEqual([
      "Início", "Tarefas", "Planejar", "Foco", "Finanças", "Perfil",
    ]);
    expect(depois.classList.contains("com-financas")).toBeTrue();
  });

  it("limpa o estado de módulos ao sair da área autenticada", async () => {
    await montar();

    expect(limparModulos).toBeFalse();

    fixture.destroy();

    expect(limparModulos).toBeTrue();
  });

  it("recolhe a sidebar e persiste a preferência", async () => {
    await montar();

    expect(elemento().querySelector(".admin-shell")?.classList.contains("collapsed")).toBeFalse();
    (elemento().querySelector(".sidebar-toggle") as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(elemento().querySelector(".admin-shell")?.classList.contains("collapsed")).toBeTrue();
    expect(localStorage.getItem("organiza-sidebar-collapsed")).toBe("1");
  });

  it("só exibe o atalho de Admin para papéis administrativos", async () => {
    await montar("USER");
    const temAdmin = () =>
      Array.from(elemento().querySelectorAll(".admin-nav a")).some((a) => a.textContent?.trim() === "Admin");
    expect(temAdmin()).toBeFalse();

    TestBed.resetTestingModule();
    await montar("ADMIN");
    expect(temAdmin()).toBeTrue();
  });

  it("encerra a sessão ao sair", async () => {
    await montar();

    (elemento().querySelector('button[aria-label="Sair"]') as HTMLButtonElement).click();

    expect(limparChamado).toBeTrue();
    expect(router.navigate).toHaveBeenCalledWith(["/login"]);
  });
});
