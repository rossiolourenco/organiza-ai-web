import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";

import { FinancasPlaceholderComponent } from "./financas-placeholder.component";
import { ModulosService } from "../../../services/modulos.service";

@Component({
  standalone: true,
  template: "",
})
class HomeStubComponent {}

describe("FinancasPlaceholderComponent", () => {
  let fixture: ComponentFixture<FinancasPlaceholderComponent>;
  let definirUltimoModulo: jasmine.Spy;

  async function montar(): Promise<void> {
    definirUltimoModulo = jasmine.createSpy("definirUltimoModulo");

    await TestBed.configureTestingModule({
      imports: [FinancasPlaceholderComponent],
      providers: [
        provideRouter([{ path: "home", component: HomeStubComponent }]),
        { provide: ModulosService, useValue: { definirUltimoModulo } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(FinancasPlaceholderComponent);
    fixture.detectChanges();
  }

  function elemento(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it("mostra a casca honesta, sem dado financeiro fictício", async () => {
    await montar();
    const texto = elemento().textContent ?? "";

    expect(texto).toContain("Finanças ainda não tem telas nesta versão");
    expect(texto).toContain("neste ambiente");
    expect(texto).not.toContain("nesta conta");
    expect(texto).toContain("Voltar para Tarefas");
    expect(texto).not.toMatch(/R\$/);
  });

  it("grava Tarefas como último módulo ao voltar pela casca", async () => {
    await montar();

    (elemento().querySelector(".voltar") as HTMLAnchorElement).click();

    expect(definirUltimoModulo).toHaveBeenCalledWith("tarefas");
  });
});
