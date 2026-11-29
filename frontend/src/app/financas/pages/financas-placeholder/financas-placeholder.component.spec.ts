import { TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";

import { FinancasPlaceholderComponent } from "./financas-placeholder.component";

describe("FinancasPlaceholderComponent", () => {
  it("mostra a casca honesta, sem dado financeiro fictício", async () => {
    await TestBed.configureTestingModule({
      imports: [FinancasPlaceholderComponent],
      providers: [provideRouter([])],
    }).compileComponents();

    const fixture = TestBed.createComponent(FinancasPlaceholderComponent);
    fixture.detectChanges();
    const texto = (fixture.nativeElement as HTMLElement).textContent ?? "";

    expect(texto).toContain("Finanças ainda não tem telas nesta versão");
    expect(texto).toContain("Voltar para Tarefas");
    expect(texto).not.toMatch(/R\$/);
  });
});
