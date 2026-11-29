import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormControl, ReactiveFormsModule } from "@angular/forms";

import { CampoDinheiroComponent } from "./campo-dinheiro.component";

@Component({
  standalone: true,
  imports: [ReactiveFormsModule, CampoDinheiroComponent],
  template: `
    <app-campo-dinheiro
      [formControl]="controle"
      [moeda]="moeda"
      [rotulo]="rotulo"
      [erro]="erro"
      [invalido]="invalido"
    />
  `,
})
class HospedeiroComponent {
  controle = new FormControl<number | null>(null);
  moeda = "BRL";
  rotulo = "Valor do lançamento";
  erro: string | null = null;
  invalido = false;
}

describe("CampoDinheiroComponent", () => {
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
    return (fixture.nativeElement as HTMLElement).querySelector("app-campo-dinheiro") as HTMLElement;
  }

  function digitar(...digitos: string[]): void {
    for (const digito of digitos) {
      const campo = entrada();
      campo.value = `${campo.value}${digito}`;
      campo.dispatchEvent(new Event("input"));
      fixture.detectChanges();
    }
  }

  function colar(texto: string): Event {
    const evento = new Event("paste", { cancelable: true });
    Object.defineProperty(evento, "clipboardData", { value: { getData: () => texto } });
    entrada().dispatchEvent(evento);
    fixture.detectChanges();
    return evento;
  }

  it("exibe o valor recebido do formulário em pt-BR", async () => {
    await montar();
    expect(entrada().value).toBe("");

    hospedeiro.controle.setValue(123456);
    fixture.detectChanges();

    expect(entrada().value).toBe("R$ 1.234,56");
    expect(entrada().getAttribute("aria-label")).toBe("Valor do lançamento");
    expect(entrada().getAttribute("aria-invalid")).toBeNull();
  });

  it("aplica a máscara de centavos da direita para a esquerda e emite inteiros", async () => {
    await montar();

    const esperado = [
      ["1", "R$ 0,01", 1],
      ["2", "R$ 0,12", 12],
      ["3", "R$ 1,23", 123],
      ["4", "R$ 12,34", 1234],
      ["5", "R$ 123,45", 12345],
      ["6", "R$ 1.234,56", 123456],
    ] as const;

    for (const [digito, texto, centavos] of esperado) {
      digitar(digito);
      expect(entrada().value).toBe(texto);
      expect(hospedeiro.controle.value).toBe(centavos);
    }
  });

  it("aceita colar valores em pt-BR e na forma decimal da RN-002", async () => {
    await montar();

    const evento = colar("R$ 1.234,56");

    expect(evento.defaultPrevented).toBeTrue();
    expect(hospedeiro.controle.value).toBe(123456);
    expect(entrada().value).toBe("R$ 1.234,56");

    colar("1234.56");
    expect(hospedeiro.controle.value).toBe(123456);
  });

  it("ignora colagem inválida e mantém o valor anterior", async () => {
    await montar();
    hospedeiro.controle.setValue(500);
    fixture.detectChanges();

    colar("abc");

    expect(hospedeiro.controle.value).toBe(500);
    expect(entrada().value).toBe("R$ 5,00");
  });

  it("reduz um centavo no Backspace e permite limpar pelo campo", async () => {
    await montar();
    hospedeiro.controle.setValue(123456);
    fixture.detectChanges();

    const campo = entrada();
    campo.value = campo.value.slice(0, -1);
    campo.dispatchEvent(new Event("input"));
    fixture.detectChanges();

    expect(hospedeiro.controle.value).toBe(12345);
    expect(entrada().value).toBe("R$ 123,45");

    campo.value = "";
    campo.dispatchEvent(new Event("input"));
    fixture.detectChanges();

    expect(hospedeiro.controle.value).toBeNull();
    expect(entrada().value).toBe("");
  });

  it("marca tocado no blur sem mudar o valor", async () => {
    await montar();
    hospedeiro.controle.setValue(123456);
    fixture.detectChanges();

    entrada().dispatchEvent(new Event("blur"));
    fixture.detectChanges();
    expect(host().classList).toContain("campo-dinheiro-tocado");
    expect(hospedeiro.controle.value).toBe(123456);
  });

  it("confirma o toque no Enter sem mudar o valor", async () => {
    await montar();
    hospedeiro.controle.setValue(123456);
    fixture.detectChanges();

    entrada().dispatchEvent(new KeyboardEvent("keydown", { key: "Enter" }));
    fixture.detectChanges();

    expect(host().classList).toContain("campo-dinheiro-tocado");
    expect(hospedeiro.controle.value).toBe(123456);
    expect(entrada().value).toBe("R$ 1.234,56");
  });

  it("respeita o estado desabilitado", async () => {
    await montar();
    hospedeiro.controle.setValue(100);
    hospedeiro.controle.disable();
    fixture.detectChanges();

    expect(entrada().disabled).toBeTrue();
    expect(host().classList).toContain("campo-dinheiro-desabilitado");

    hospedeiro.controle.enable();
    fixture.detectChanges();
    expect(entrada().disabled).toBeFalse();
  });

  it("expõe erro acessível com aria-invalid, aria-describedby e role=alert", async () => {
    await montar();
    hospedeiro.erro = "Informe um valor maior que zero.";
    hospedeiro.invalido = true;
    fixture.detectChanges();

    const erro = (fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement;

    expect(entrada().getAttribute("aria-invalid")).toBe("true");
    expect(erro.getAttribute("role")).toBe("alert");
    expect(erro.textContent).toContain("Informe um valor maior que zero.");
    expect(entrada().getAttribute("aria-describedby")).toBe(erro.id);
    expect(host().classList).toContain("campo-dinheiro-invalido");

    hospedeiro.erro = null;
    hospedeiro.invalido = false;
    fixture.detectChanges();

    expect(entrada().getAttribute("aria-invalid")).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
  });

  it("usa a moeda informada na exibição", async () => {
    await montar();
    hospedeiro.controle.setValue(123456);
    hospedeiro.moeda = "USD";
    fixture.detectChanges();

    expect(entrada().value).toBe("US$ 1.234,56");
  });

  it("normaliza moeda vazia, minúscula, símbolo ou escala diferente sem quebrar o render", async () => {
    await montar();
    hospedeiro.controle.setValue(123456);
    fixture.detectChanges();

    for (const moeda of ["", "brl", "R$", "JPY"]) {
      hospedeiro.moeda = moeda;
      fixture.detectChanges();
      expect(entrada().value).withContext(`moeda "${moeda}"`).toBe("R$ 1.234,56");
    }
  });

  it("cola o símbolo da moeda do campo (US$ em USD) e recusa o de outra moeda", async () => {
    await montar();
    hospedeiro.moeda = "USD";
    fixture.detectChanges();

    colar("US$ 1.234,56");
    expect(hospedeiro.controle.value).toBe(123456);
    expect(entrada().value).toBe("US$ 1.234,56");

    colar("R$ 9,99");
    expect(hospedeiro.controle.value).toBe(123456);
    expect(entrada().value).toBe("US$ 1.234,56");
  });

  it("aplica o mesmo teto da digitação ao colar valor grande", async () => {
    await montar();
    hospedeiro.controle.setValue(1);
    fixture.detectChanges();

    colar("90071992547409,91");

    expect(hospedeiro.controle.value).toBe(1);
    expect(entrada().value).toBe("R$ 0,01");
  });

  it("cola dígitos puros como reais inteiros (1234 = R$ 1.234,00), diferente de digitar 1234", async () => {
    await montar();

    colar("1234");
    expect(hospedeiro.controle.value).toBe(123400);
    expect(entrada().value).toBe("R$ 1.234,00");

    hospedeiro.controle.setValue(null);
    fixture.detectChanges();
    digitar("1", "2", "3", "4");
    expect(hospedeiro.controle.value).toBe(1234);
    expect(entrada().value).toBe("R$ 12,34");
  });

  it("mostra 'Valor inválido.' quando o formulário traz valor fora do contrato", async () => {
    await montar();

    hospedeiro.controle.setValue(1.5);
    fixture.detectChanges();

    const erro = (fixture.nativeElement as HTMLElement).querySelector("p.erro") as HTMLElement;

    expect(entrada().value).toBe("");
    expect(hospedeiro.controle.value).toBe(1.5);
    expect(erro.textContent).toContain("Valor inválido.");
    expect(entrada().getAttribute("aria-invalid")).toBe("true");

    hospedeiro.controle.setValue(100);
    fixture.detectChanges();

    expect(entrada().value).toBe("R$ 1,00");
    expect((fixture.nativeElement as HTMLElement).querySelector("p.erro")).toBeNull();
  });

  it("limita a 15 dígitos e mantém o valor anterior no excesso", async () => {
    await montar();
    hospedeiro.controle.setValue(1);
    fixture.detectChanges();

    const campo = entrada();
    campo.value = "1234567890123456";
    campo.dispatchEvent(new Event("input"));
    fixture.detectChanges();

    expect(hospedeiro.controle.value).toBe(1);
    expect(entrada().value).toBe("R$ 0,01");
  });
});
