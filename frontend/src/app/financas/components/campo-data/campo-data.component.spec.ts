import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormControl, ReactiveFormsModule } from "@angular/forms";

import { CampoDataComponent } from "./campo-data.component";

@Component({
  standalone: true,
  imports: [ReactiveFormsModule, CampoDataComponent],
  template: `
    <app-campo-data
      [formControl]="controle"
      [rotulo]="rotulo"
      [erro]="erro"
      [invalido]="invalido"
    />
  `,
})
class HospedeiroComponent {
  controle = new FormControl<string | null>(null);
  rotulo = "Data do lançamento";
  erro: string | null = null;
  invalido = false;
}

describe("CampoDataComponent", () => {
  let fixture: ComponentFixture<HospedeiroComponent>;
  let hospedeiro: HospedeiroComponent;

  async function montar(): Promise<void> {
    await TestBed.configureTestingModule({ imports: [HospedeiroComponent] }).compileComponents();

    fixture = TestBed.createComponent(HospedeiroComponent);
    hospedeiro = fixture.componentInstance;
    fixture.detectChanges();
  }

  function entrada(): HTMLInputElement {
    return (fixture.nativeElement as HTMLElement).querySelector("input") as HTMLInputElement;
  }

  function host(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector("app-campo-data") as HTMLElement;
  }

  function digitar(...digitos: string[]): void {
    for (const digito of digitos) {
      const campo = entrada();
      campo.value = `${campo.value}${digito}`;
      campo.dispatchEvent(new Event("input"));
      fixture.detectChanges();
    }
  }

  function digitarTexto(texto: string): void {
    const campo = entrada();
    campo.value = texto;
    campo.dispatchEvent(new Event("input"));
    fixture.detectChanges();
  }

  function sair(): void {
    entrada().dispatchEvent(new Event("blur"));
    fixture.detectChanges();
  }

  function colarData(texto: string): Event {
    const evento = new Event("paste", { cancelable: true });
    Object.defineProperty(evento, "clipboardData", { value: { getData: () => texto } });
    entrada().dispatchEvent(evento);
    fixture.detectChanges();
    return evento;
  }

  it("exibe a data da API como dd/mm/aaaa sem deslocar o fuso", async () => {
    await montar();
    hospedeiro.controle.setValue("2026-01-01");
    fixture.detectChanges();

    expect(entrada().value).toBe("01/01/2026");
    expect(entrada().getAttribute("aria-label")).toBe("Data do lançamento");
    expect(entrada().getAttribute("aria-invalid")).toBeNull();
  });

  it("aplica a máscara progressiva e emite AAAA-MM-DD", async () => {
    await montar();

    digitar("0", "1", "0", "2", "2", "0", "2", "6");

    expect(entrada().value).toBe("01/02/2026");
    expect(hospedeiro.controle.value).toBe("2026-02-01");
  });

  it("aplica a máscara ao colar o texto completo", async () => {
    await montar();

    digitarTexto("31122026");

    expect(entrada().value).toBe("31/12/2026");
    expect(hospedeiro.controle.value).toBe("2026-12-31");
  });

  it("aceita colar AAAA-MM-DD, dd/mm/aaaa e d/m/aaaa", async () => {
    await montar();

    const iso = colarData("2026-12-31");
    expect(iso.defaultPrevented).toBeTrue();
    expect(entrada().value).toBe("31/12/2026");
    expect(hospedeiro.controle.value).toBe("2026-12-31");

    colarData("1/2/2026");
    expect(entrada().value).toBe("01/02/2026");
    expect(hospedeiro.controle.value).toBe("2026-02-01");

    colarData("31/12/2026");
    expect(entrada().value).toBe("31/12/2026");
    expect(hospedeiro.controle.value).toBe("2026-12-31");
  });

  it("recusa colagem inválida sem alterar o valor", async () => {
    await montar();
    hospedeiro.controle.setValue("2026-01-01");
    fixture.detectChanges();

    const evento = colarData("31/02/2026");

    expect(evento.defaultPrevented).toBeTrue();
    expect(entrada().value).toBe("01/01/2026");
    expect(hospedeiro.controle.value).toBe("2026-01-01");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
  });

  it("mostra 'Data inválida.' e emite null para data impossível no blur", async () => {
    await montar();

    digitarTexto("31/02/2026");
    sair();

    const erro = (fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement;

    expect(hospedeiro.controle.value).toBeNull();
    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect(erro.textContent).toContain("Data inválida.");
    expect(erro.getAttribute("role")).toBe("alert");
    expect(entrada().getAttribute("aria-describedby")).toBe(erro.id);
    expect(host().classList).toContain("campo-data-invalido");
  });

  it("mostra 'Data inválida.' para data incompleta no blur", async () => {
    await montar();

    digitar("0", "1", "0", "2");
    sair();

    expect(entrada().value).toBe("01/02");
    expect(hospedeiro.controle.value).toBeNull();
    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect(
      ((fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement).textContent,
    ).toContain("Data inválida.");
  });

  it("limpa 'Data inválida.' e o aria-invalid quando o formulário reseta o valor (regressão)", async () => {
    await montar();
    digitarTexto("31/02/2026");
    sair();

    expect(host().classList).toContain("campo-data-invalido");
    expect(entrada().getAttribute("aria-invalid")).toBe("true");

    hospedeiro.controle.reset();
    fixture.detectChanges();

    expect(entrada().value).toBe("");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
    expect(entrada().getAttribute("aria-invalid")).toBeNull();
    expect(entrada().getAttribute("aria-describedby")).toBeNull();
  });

  it("emite null e limpa o erro quando o campo fica vazio", async () => {
    await montar();
    hospedeiro.controle.setValue("2026-01-01");
    fixture.detectChanges();

    digitarTexto("");
    sair();

    expect(hospedeiro.controle.value).toBeNull();
    expect(entrada().value).toBe("");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
  });

  it("dá precedência à mensagem de erro do formulário", async () => {
    await montar();
    hospedeiro.erro = "Informe a data.";
    hospedeiro.invalido = true;
    fixture.detectChanges();

    const erro = (fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement;

    expect(erro.textContent).toContain("Informe a data.");
    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect(entrada().getAttribute("aria-describedby")).toBe(erro.id);

    hospedeiro.erro = null;
    hospedeiro.invalido = false;
    fixture.detectChanges();

    expect(entrada().getAttribute("aria-invalid")).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
  });

  it("respeita o estado desabilitado", async () => {
    await montar();
    hospedeiro.controle.disable();
    fixture.detectChanges();

    expect(entrada().disabled).toBeTrue();
    expect(host().classList).toContain("campo-data-desabilitado");

    hospedeiro.controle.enable();
    fixture.detectChanges();
    expect(entrada().disabled).toBeFalse();
  });

  it("confirma o toque no Enter sem mudar o valor", async () => {
    await montar();
    hospedeiro.controle.setValue("2026-01-01");
    fixture.detectChanges();

    entrada().dispatchEvent(new KeyboardEvent("keydown", { key: "Enter" }));
    fixture.detectChanges();

    expect(host().classList).toContain("campo-data-tocado");
    expect(hospedeiro.controle.value).toBe("2026-01-01");
    expect(entrada().value).toBe("01/01/2026");
  });

  it("valida no Enter e mostra 'Data inválida.' como no blur", async () => {
    await montar();

    digitarTexto("31/02/2026");
    entrada().dispatchEvent(new KeyboardEvent("keydown", { key: "Enter" }));
    fixture.detectChanges();

    const erro = (fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement;

    expect(hospedeiro.controle.value).toBeNull();
    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect(erro.textContent).toContain("Data inválida.");
    expect(host().classList).toContain("campo-data-tocado");
  });

  it("descarta valor fora do contrato AAAA-MM-DD na escrita", async () => {
    await montar();

    hospedeiro.controle.setValue("2026-13-01");
    fixture.detectChanges();

    expect(entrada().value).toBe("");
    expect(hospedeiro.controle.value).toBe("2026-13-01");
  });

  it("limpa 'Data inválida.' ao descartar valor fora do contrato na escrita (rodada 2)", async () => {
    await montar();
    digitarTexto("31/02/2026");
    sair();

    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).not.toBeNull();

    hospedeiro.controle.setValue("2026-13-01");
    fixture.detectChanges();

    // O valor fora do contrato continua sendo descartado, mas o erro local (e o vermelho) não fica órfão.
    expect(entrada().value).toBe("");
    expect(hospedeiro.controle.value).toBe("2026-13-01");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
    expect(entrada().getAttribute("aria-invalid")).toBeNull();
    expect(entrada().getAttribute("aria-describedby")).toBeNull();
    expect(host().classList).not.toContain("campo-data-invalido");
  });
});
