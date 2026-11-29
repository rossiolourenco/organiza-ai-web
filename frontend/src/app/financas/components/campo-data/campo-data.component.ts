import {
  AfterViewInit,
  Component,
  ElementRef,
  forwardRef,
  Input,
  ViewChild,
} from "@angular/core";
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from "@angular/forms";

import { dataApiValida, formatarDataApi, lerDataApi, mascararData } from "../../dominio/data";

let proximoIdentificador = 0;

/**
 * Campo de data de negócio (`DATE`, sem fuso).
 *
 * O valor do formulário é a string da API `AAAA-MM-DD` (ou `null`); a exibição é `dd/mm/aaaa`, montada por
 * parsing manual — nunca `new Date("AAAA-MM-DD")`, que deslocaria um dia em fuso negativo.
 */
@Component({
  selector: "app-campo-data",
  standalone: true,
  templateUrl: "./campo-data.component.html",
  styleUrl: "./campo-data.component.css",
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => CampoDataComponent),
      multi: true,
    },
  ],
  host: {
    "[class.campo-data-desabilitado]": "desabilitado",
    "[class.campo-data-invalido]": "invalido || mostrarErro",
    "[class.campo-data-tocado]": "tocado",
  },
})
export class CampoDataComponent implements ControlValueAccessor, AfterViewInit {
  /** Nome acessível do campo (`aria-label`). */
  @Input() rotulo = "Data";
  /** Mensagem de erro dirigida pelo formulário; também liga `aria-invalid`. */
  @Input() erro: string | null = null;
  /** Estado inválido dirigido pelo formulário. */
  @Input() invalido = false;

  @ViewChild("entrada") private entrada?: ElementRef<HTMLInputElement>;

  readonly idErro = `campo-data-erro-${++proximoIdentificador}`;
  /** `id` do input interno para o `<label for>` do formulário hospedeiro. */
  @Input() idCampo = `campo-data-${++proximoIdentificador}`;
  valor: string | null = null;
  desabilitado = false;
  tocado = false;
  erroInterno: string | null = null;

  private aoMudar: (valor: string | null) => void = () => {};
  private aoTocar: () => void = () => {};

  ngAfterViewInit(): void {
    this.desenhar();
  }

  writeValue(valor: string | null | undefined): void {
    // O erro local ("Data inválida.") só vale enquanto a digitação é inválida: qualquer escrita do formulário
    // (reset/cancelar/valor válido) o limpa — inclusive o descarte de valor fora do contrato abaixo, para o campo
    // não ficar vermelho e vazio. A exibição ambígua nunca acontece: o valor fora de `AAAA-MM-DD` é descartado.
    this.valor = typeof valor === "string" && dataApiValida(valor) ? valor : null;
    this.erroInterno = null;
    this.desenhar();
  }

  /** Leva o foco ao input interno (usado pelo formulário para o primeiro campo inválido). */
  focar(): void {
    this.entrada?.nativeElement.focus();
  }

  registerOnChange(fn: (valor: string | null) => void): void {
    this.aoMudar = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.aoTocar = fn;
  }

  setDisabledState(desabilitado: boolean): void {
    this.desabilitado = desabilitado;
  }

  get mensagemErro(): string | null {
    return this.erro || this.erroInterno;
  }

  get mostrarErro(): boolean {
    return !!this.mensagemErro;
  }

  aoDigitar(evento: Event): void {
    const alvo = evento.target as HTMLInputElement;
    const mascarado = mascararData(alvo.value);
    if (alvo.value !== mascarado) alvo.value = mascarado;

    this.erroInterno = null;

    const digitos = mascarado.replace(/\D/g, "");
    if (digitos.length !== 8) {
      this.aplicar(null);
      return;
    }

    this.aplicar(lerDataApi(mascarado));
  }

  aoColar(evento: ClipboardEvent): void {
    const texto = evento.clipboardData?.getData("text")?.trim() ?? "";
    if (!texto) return;

    evento.preventDefault();
    const api = dataApiValida(texto) ? texto : lerDataApi(texto);
    if (!api) {
      this.desenhar();
      return;
    }

    this.erroInterno = null;
    this.aplicar(api);
    this.desenhar();
  }

  aoSair(): void {
    this.tocado = true;
    this.validar();
    this.aoTocar();
  }

  /** `Enter`/`Tab` não mudam o valor; `Enter` confirma o toque e valida como o `blur`. */
  aoConfirmar(): void {
    this.tocado = true;
    this.validar();
    this.aoTocar();
  }

  private validar(): void {
    const texto = this.entrada?.nativeElement.value ?? "";
    const digitos = texto.replace(/\D/g, "");

    if (!digitos) {
      this.erroInterno = null;
      this.aplicar(null);
      this.desenhar();
    } else {
      const api = lerDataApi(texto);
      if (api) {
        this.erroInterno = null;
        this.valor = api;
        this.desenhar();
      } else {
        this.erroInterno = "Data inválida.";
        this.aplicar(null);
      }
    }
  }

  private aplicar(valor: string | null): void {
    this.valor = valor;
    this.aoMudar(valor);
  }

  private desenhar(): void {
    const elemento = this.entrada?.nativeElement;
    if (!elemento) return;

    const texto = this.valor === null ? "" : formatarDataApi(this.valor) ?? "";
    if (elemento.value !== texto) elemento.value = texto;
  }
}
