import {
  AfterViewInit,
  Component,
  ElementRef,
  forwardRef,
  Input,
  OnChanges,
  SimpleChanges,
  ViewChild,
} from "@angular/core";
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from "@angular/forms";

import { formatarCentavos, lerCentavos } from "../../dominio/dinheiro";

let proximoIdentificador = 0;

/** Limite de dígitos para o valor não sair do intervalo seguro de `number` (R$ 9.999.999.999.999,99). */
const MAX_DIGITOS = 15;

/**
 * Campo de valor monetário com máscara em centavos.
 *
 * O valor do formulário é **inteiro de centavos** (`number`) ou `null` quando vazio, igual ao contrato JSON da
 * API (`valorCentavos + moeda`, ADR-0003). O cliente só coleta e exibe: nenhum arredondamento acontece aqui
 * (ADR-0009). A digitação entra pela direita, como em um caixa.
 */
@Component({
  selector: "app-campo-dinheiro",
  standalone: true,
  templateUrl: "./campo-dinheiro.component.html",
  styleUrl: "./campo-dinheiro.component.css",
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => CampoDinheiroComponent),
      multi: true,
    },
  ],
  host: {
    "[class.campo-dinheiro-desabilitado]": "desabilitado",
    "[class.campo-dinheiro-invalido]": "invalido || !!erro",
    "[class.campo-dinheiro-tocado]": "tocado",
  },
})
export class CampoDinheiroComponent implements ControlValueAccessor, OnChanges, AfterViewInit {
  /** Moeda ISO 4217 usada na exibição; acompanha o valor da API. */
  @Input() moeda = "BRL";
  /** Nome acessível do campo (`aria-label`). */
  @Input() rotulo = "Valor";
  /** Mensagem de erro dirigida pelo formulário; também liga `aria-invalid`. */
  @Input() erro: string | null = null;
  /** Estado inválido dirigido pelo formulário (ex.: `controle.invalid && controle.touched`). */
  @Input() invalido = false;

  @ViewChild("entrada") private entrada?: ElementRef<HTMLInputElement>;

  readonly idErro = `campo-dinheiro-erro-${++proximoIdentificador}`;
  valor: number | null = null;
  desabilitado = false;
  tocado = false;

  private aoMudar: (valor: number | null) => void = () => {};
  private aoTocar: () => void = () => {};

  ngOnChanges(mudancas: SimpleChanges): void {
    if (mudancas["moeda"]) this.desenhar();
  }

  ngAfterViewInit(): void {
    this.desenhar();
  }

  writeValue(valor: number | null): void {
    this.valor =
      typeof valor === "number" && Number.isInteger(valor) && Number.isSafeInteger(valor) ? valor : null;
    this.desenhar();
  }

  registerOnChange(fn: (valor: number | null) => void): void {
    this.aoMudar = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.aoTocar = fn;
  }

  setDisabledState(desabilitado: boolean): void {
    this.desabilitado = desabilitado;
  }

  get mostrarErro(): boolean {
    return !!this.erro;
  }

  aoDigitar(evento: Event): void {
    const alvo = evento.target as HTMLInputElement;
    const digitos = alvo.value.replace(/\D/g, "");

    if (!digitos) {
      this.aplicar(null);
      return;
    }

    const semZeros = digitos.replace(/^0+(?=\d)/, "");
    if (semZeros.length > MAX_DIGITOS) {
      this.desenhar();
      return;
    }

    const centavos = Number(semZeros);
    if (!Number.isSafeInteger(centavos)) {
      this.desenhar();
      return;
    }

    this.aplicar(centavos);
  }

  aoColar(evento: ClipboardEvent): void {
    const texto = evento.clipboardData?.getData("text") ?? "";
    if (!texto) return;

    evento.preventDefault();
    const centavos = lerCentavos(texto);
    if (centavos === null) {
      this.desenhar();
      return;
    }
    this.aplicar(centavos);
  }

  aoSair(): void {
    this.tocado = true;
    this.desenhar();
    this.aoTocar();
  }

  /** `Enter`/`Tab` não mudam o valor; `Enter` só confirma o toque para o formulário. */
  aoConfirmar(): void {
    this.tocado = true;
    this.aoTocar();
  }

  private aplicar(valor: number | null): void {
    this.valor = valor;
    this.desenhar();
    this.aoMudar(valor);
  }

  private desenhar(): void {
    const elemento = this.entrada?.nativeElement;
    if (!elemento) return;

    const texto = this.valor === null ? "" : formatarCentavos(this.valor, this.moeda);
    if (elemento.value !== texto) elemento.value = texto;
  }
}
