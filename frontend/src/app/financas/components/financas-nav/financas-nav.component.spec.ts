import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";

import { FinancasNavComponent } from "./financas-nav.component";

@Component({
  standalone: true,
  template: '<p class="stub">Tela</p>',
})
class StubComponent {}

describe("FinancasNavComponent", () => {
  let fixture: ComponentFixture<FinancasNavComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [FinancasNavComponent],
      providers: [provideRouter([{ path: "**", component: StubComponent }])],
    }).compileComponents();

    fixture = TestBed.createComponent(FinancasNavComponent);
    fixture.detectChanges();
  });

  function links(): HTMLAnchorElement[] {
    return Array.from(fixture.nativeElement.querySelectorAll("a")) as HTMLAnchorElement[];
  }

  it("oferece as telas de negócio do módulo com a rota de cada uma (D66/D257)", () => {
    expect(links().map((link) => (link.textContent ?? "").trim())).toEqual([
      "Resumo",
      "Contas",
      "Lançamentos",
      "Categorias",
    ]);
    expect(links()[0].getAttribute("href")).toBe("/financas/resumo");
    expect(links()[1].getAttribute("href")).toBe("/financas/contas");
    expect(links()[2].getAttribute("href")).toBe("/financas/lancamentos");
    expect(links()[3].getAttribute("href")).toBe("/financas/categorias");
  });

  it("marca a tela atual com aria-current e a classe de ativo", async () => {
    await TestBed.inject(Router).navigateByUrl("/financas/categorias");
    fixture.detectChanges();

    expect(links()[3].classList.contains("ativo")).toBeTrue();
    expect(links()[3].getAttribute("aria-current")).toBe("page");
    expect(links()[0].classList.contains("ativo")).toBeFalse();
    expect(links()[0].getAttribute("aria-current")).toBeNull();
    expect(links()[1].classList.contains("ativo")).toBeFalse();
    expect(links()[2].classList.contains("ativo")).toBeFalse();
  });

  it("marca o resumo como atual em /financas/resumo", async () => {
    await TestBed.inject(Router).navigateByUrl("/financas/resumo");
    fixture.detectChanges();

    expect(links()[0].classList.contains("ativo")).toBeTrue();
    expect(links()[0].getAttribute("aria-current")).toBe("page");
    expect(links()[1].classList.contains("ativo")).toBeFalse();
  });
});
