import { HttpErrorResponse } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { Subject, of, throwError } from "rxjs";

import { CategoriaFinanceira } from "../../models/categoria-financeira";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { CategoriasFinanceirasComponent } from "./categorias.component";

const moradia: CategoriaFinanceira = {
  id: 12,
  nome: "Moradia",
  natureza: "DESPESA",
  categoriaPaiId: null,
  cor: "#DC2626",
  icone: "home",
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-29T15:04:05Z",
  atualizadoEm: "2026-11-29T15:04:05Z",
};

const aluguel: CategoriaFinanceira = {
  ...moradia,
  id: 13,
  nome: "Aluguel",
  categoriaPaiId: 12,
  cor: null,
  icone: null,
};

const mercadoArquivada: CategoriaFinanceira = {
  ...moradia,
  id: 14,
  nome: "Mercado",
  categoriaPaiId: 12,
  cor: null,
  icone: null,
  arquivada: true,
  arquivadoEm: "2026-11-29T16:00:00Z",
  versao: 2,
};

const salario: CategoriaFinanceira = {
  ...moradia,
  id: 20,
  nome: "Salário",
  natureza: "RECEITA",
  cor: null,
  icone: null,
};

const categorias: CategoriaFinanceira[] = [moradia, aluguel, mercadoArquivada, salario];

function problema(status: number, corpo: Record<string, unknown> = {}): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo, statusText: String(status) });
}

/** Valores parciais do formulário tipado do componente (usado para dirigir a tela sem o DOM). */
interface ValoresFormulario {
  nome?: string;
  natureza?: "RECEITA" | "DESPESA";
  categoriaPaiId?: number | null;
  usarCor?: boolean;
  cor?: string;
  icone?: string;
}

describe("CategoriasFinanceirasComponent", () => {
  let fixture: ComponentFixture<CategoriasFinanceirasComponent>;
  let componente: CategoriasFinanceirasComponent;
  let listar: jasmine.Spy;
  let criar: jasmine.Spy;
  let atualizar: jasmine.Spy;
  let arquivarSpy: jasmine.Spy;
  let desarquivarSpy: jasmine.Spy;
  let excluirSpy: jasmine.Spy;

  async function montar(catalogo: CategoriaFinanceira[] = categorias): Promise<void> {
    listar = jasmine.createSpy("listar").and.returnValue(of(catalogo));
    criar = jasmine.createSpy("criar").and.returnValue(of(moradia));
    atualizar = jasmine.createSpy("atualizar").and.returnValue(of(moradia));
    arquivarSpy = jasmine.createSpy("arquivar").and.returnValue(of({ ...aluguel, arquivada: true }));
    desarquivarSpy = jasmine.createSpy("desarquivar").and.returnValue(of(aluguel));
    excluirSpy = jasmine.createSpy("excluir").and.returnValue(of(undefined));

    await TestBed.configureTestingModule({
      imports: [CategoriasFinanceirasComponent],
      providers: [
        provideRouter([]),
        {
          provide: CategoriaFinanceiraService,
          useValue: {
            listar,
            criar,
            atualizar,
            arquivar: arquivarSpy,
            desarquivar: desarquivarSpy,
            excluir: excluirSpy,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CategoriasFinanceirasComponent);
    componente = fixture.componentInstance;
    fixture.detectChanges();
    fixture.detectChanges();
  }

  function elemento(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function texto(): string {
    return elemento().textContent ?? "";
  }

  function item(id: number): HTMLElement {
    const encontrado = elemento().querySelector(`#categoria-item-${id}`);
    if (!encontrado) throw new Error(`Item da categoria ${id} não encontrado.`);
    return encontrado as HTMLElement;
  }

  /** Botões da própria categoria (a raiz não "herda" os botões das filhas). */
  function acoesDoItem(id: number): HTMLButtonElement[] {
    const alvo = item(id).querySelector(".categoria-linha") ?? item(id);
    return Array.from(alvo.querySelectorAll("button")) as HTMLButtonElement[];
  }

  function botaoDoItem(id: number, rotulo: string): HTMLButtonElement {
    const encontrado = acoesDoItem(id).find((botao) => (botao.textContent ?? "").trim() === rotulo);
    if (!encontrado) throw new Error(`Botão "${rotulo}" não encontrado na categoria ${id}.`);
    return encontrado;
  }

  function clicar(id: number, rotulo: string): void {
    botaoDoItem(id, rotulo).click();
    fixture.detectChanges();
  }

  function enviar(): void {
    (elemento().querySelector("form") as HTMLFormElement).dispatchEvent(new Event("submit"));
    fixture.detectChanges();
  }

  function preencher(valores: ValoresFormulario): void {
    componente.form.patchValue(valores);
    fixture.detectChanges();
  }

  it("lista as categorias do espaço em dois níveis, agrupadas por natureza (RF-03, RN-070)", async () => {
    await montar();

    expect(listar).toHaveBeenCalledOnceWith(true);
    expect(texto()).toContain("Moradia");
    expect(texto()).toContain("Salário");
    expect(texto()).toContain("Arquivada");

    const titulos = Array.from(elemento().querySelectorAll(".lista-titulo")).map((item) =>
      (item.textContent ?? "").trim(),
    );
    expect(titulos).toEqual(["Despesa", "Receita"]);

    const subcategorias = elemento().querySelector('ul[aria-label="Subcategorias de Moradia"]');
    expect(subcategorias?.querySelector("#categoria-item-13")).not.toBeNull();
    expect(subcategorias?.querySelector("#categoria-item-14")).not.toBeNull();
  });

  it("resume ativas e arquivadas com plural em pt-BR", async () => {
    await montar();

    expect(texto()).toContain("3 ativas · 1 arquivada");
  });

  it("mostra as arquivadas por padrão e esconde quando o filtro é desmarcado (D60/D64)", async () => {
    await montar();

    const filtro = elemento().querySelector<HTMLInputElement>("#categoria-mostrar-arquivadas");
    expect(filtro?.checked).toBeTrue();
    expect(texto()).toContain("Mercado");

    filtro!.checked = false;
    filtro!.dispatchEvent(new Event("change"));
    fixture.detectChanges();

    expect(texto()).not.toContain("Mercado");
    expect(texto()).toContain("Aluguel");
  });

  it("conta todas as subcategorias da raiz, inclusive as arquivadas escondidas pelo filtro (RC-05)", async () => {
    const transporte: CategoriaFinanceira = { ...moradia, id: 30, nome: "Transporte", cor: null, icone: null };
    const combustivel: CategoriaFinanceira = { ...aluguel, id: 31, nome: "Combustível", categoriaPaiId: 30 };
    const estacionamento: CategoriaFinanceira = { ...aluguel, id: 32, nome: "Estacionamento", categoriaPaiId: 30 };
    await montar([moradia, aluguel, mercadoArquivada, salario, transporte, combustivel, estacionamento]);

    const meta = (id: number): string =>
      (item(id).querySelector(".categoria-meta")?.textContent ?? "").trim();

    expect(meta(12)).toBe("1 ativa · 1 arquivada");
    expect(meta(30)).toBe("2 subcategorias");

    const filtro = elemento().querySelector<HTMLInputElement>("#categoria-mostrar-arquivadas")!;
    filtro.checked = false;
    filtro.dispatchEvent(new Event("change"));
    fixture.detectChanges();

    // A filha arquivada sai da árvore, mas continua contada: é ela que bloqueia excluir/arquivar a raiz (RC-05).
    expect(item(12).querySelector("#categoria-item-14")).toBeNull();
    expect(meta(12)).toBe("1 ativa · 1 arquivada");
    expect(meta(30)).toBe("2 subcategorias");
  });

  it("cria uma categoria raiz com Idempotency-Key e recarrega a lista (RF-05)", async () => {
    await montar();
    preencher({ nome: "Mercado", usarCor: false });

    enviar();

    expect(criar.calls.count()).toBe(1);
    expect(criar.calls.argsFor(0)[0]).toEqual({
      nome: "Mercado",
      natureza: "DESPESA",
      categoriaPaiId: null,
      cor: null,
      icone: null,
    });
    expect(typeof criar.calls.argsFor(0)[1]).toBe("string");
    expect((criar.calls.argsFor(0)[1] as string).length).toBeGreaterThan(0);
    expect(componente.feedback).toBe("Categoria criada.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("leva o foco ao título do formulário quando o salvamento termina e a lista recarrega (WCAG 2.4.3)", async () => {
    await montar();
    const campoNome = elemento().querySelector("#categoria-nome") as HTMLInputElement;
    campoNome.focus();
    preencher({ nome: "Mercado", usarCor: false });

    enviar();

    const titulo = elemento().querySelector("#titulo-form-categoria") as HTMLElement;
    expect(componente.feedback).toBe("Categoria criada.");
    expect(titulo.getAttribute("tabindex")).toBe("-1");
    expect(document.activeElement).toBe(titulo);
  });

  it("reusa a chave na retentativa do mesmo payload e renova quando os dados mudam (D29)", async () => {
    await montar();
    preencher({ nome: "Mercado", usarCor: false });
    criar.and.returnValue(throwError(() => problema(500)));

    enviar();
    enviar();

    expect(criar.calls.count()).toBe(2);
    expect(criar.calls.argsFor(1)[1]).toBe(criar.calls.argsFor(0)[1]);

    preencher({ nome: "Feira" });
    criar.and.returnValue(of(moradia));
    enviar();

    expect(criar.calls.count()).toBe(3);
    expect(criar.calls.argsFor(2)[1]).not.toBe(criar.calls.argsFor(0)[1]);
  });

  it("cria subcategoria a partir do atalho da raiz, herdando a natureza (RF-10)", async () => {
    await montar();
    clicar(12, "Adicionar subcategoria");

    expect(componente.form.controls.categoriaPaiId.value).toBe(12);
    expect(componente.form.controls.natureza.value).toBe("DESPESA");
    expect(document.activeElement).toBe(elemento().querySelector("#categoria-nome") as HTMLInputElement);

    preencher({ nome: "Condomínio", usarCor: false, icone: "home" });
    enviar();

    expect(criar.calls.argsFor(0)[0]).toEqual({
      nome: "Condomínio",
      natureza: "DESPESA",
      categoriaPaiId: 12,
      cor: null,
      icone: "home",
    });
  });

  it("edita nome/cor/ícone com a versão lida e sem natureza nem pai no corpo (RN-103, D63)", async () => {
    await montar();
    clicar(13, "Editar");

    expect(componente.categoriaEditando?.id).toBe(13);
    expect(componente.form.controls.nome.value).toBe("Aluguel");

    preencher({ nome: "Aluguel e condomínio", icone: "home" });
    enviar();

    expect(atualizar.calls.argsFor(0)[0]).toBe(13);
    expect(atualizar.calls.argsFor(0)[1]).toEqual({
      nome: "Aluguel e condomínio",
      cor: null,
      icone: "home",
      versao: 0,
    });
    expect(componente.feedback).toBe("Categoria atualizada.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("explica o 409 de nome duplicado quando o nome está reservado por arquivada (D64)", async () => {
    await montar();
    clicar(12, "Adicionar subcategoria");
    preencher({ nome: "Mercado", usarCor: false });
    criar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CATEGORIA_DUPLICADA",
          message: "Já existe uma categoria com esse nome neste nível.",
          errors: [{ campo: "nome", mensagem: "Já existe uma categoria com esse nome neste nível." }],
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("Já existe uma categoria com esse nome neste nível.");
    expect(texto()).toContain("O nome está reservado por uma categoria arquivada neste nível");
    expect(componente.form.controls.nome.value).toBe("Mercado");
  });

  it("mostra o 409 de duplicidade sem o aviso de arquivada quando não há nome reservado (RF-11)", async () => {
    await montar();
    preencher({ nome: "Feira", usarCor: false });
    criar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CATEGORIA_DUPLICADA",
          message: "Já existe uma categoria com esse nome neste nível.",
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("Já existe uma categoria com esse nome neste nível.");
    expect(texto()).not.toContain("reservado por uma categoria arquivada");
  });

  it("não acrescenta o aviso de arquivada a um 409 sem message do servidor (D64)", async () => {
    await montar();
    clicar(12, "Adicionar subcategoria");
    preencher({ nome: "Mercado", usarCor: false });
    criar.and.returnValue(throwError(() => problema(409, { code: "CATEGORIA_DUPLICADA" })));

    enviar();

    // Sem `message`, o texto é o fallback de 409 (concorrência) e não fala de duplicidade: o sufixo contradiria.
    expect(texto()).toContain("Este registro foi alterado por outra pessoa. Recarregue e tente novamente.");
    expect(texto()).not.toContain("reservado por uma categoria arquivada");
    expect(componente.form.controls.nome.value).toBe("Mercado");
  });

  it("em conflito de versão mostra a mensagem, sai da edição e recarrega (RN-103, D32)", async () => {
    await montar();
    clicar(13, "Editar");
    atualizar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "A categoria foi alterada por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("A categoria foi alterada por outra sessão. Recarregue e tente novamente.");
    expect(componente.categoriaEditando).toBeNull();
    expect(componente.form.controls.nome.value).toBe("");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("mostra o 422 de nível e os erros de campo do Problem Details (RC-03/RC-04)", async () => {
    await montar();
    preencher({ nome: "Neta" });
    criar.and.returnValue(
      throwError(() =>
        problema(422, {
          code: "NIVEL_CATEGORIA_INVALIDO",
          message: "Uma categoria pode ter no máximo dois níveis.",
          errors: [{ campo: "nome", mensagem: "Confira o nome." }],
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("Uma categoria pode ter no máximo dois níveis.");
    expect(texto()).toContain("Confira o nome.");
  });

  it("não envia formulário inválido e explica o que falta (D38)", async () => {
    await montar();
    preencher({ nome: "" });

    enviar();

    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Confira os campos destacados.");
    expect(texto()).toContain("Informe o nome da categoria.");
    expect(document.activeElement).toBe(elemento().querySelector("#categoria-nome") as HTMLInputElement);
  });

  it("ao arquivar raiz com subcategoria ativa mostra o 409 e recarrega (RF-08, RC-05)", async () => {
    await montar();
    arquivarSpy.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CATEGORIA_COM_SUBCATEGORIAS",
          message: "Exclua ou arquive as subcategorias antes.",
        }),
      ),
    );

    clicar(12, "Arquivar");

    expect(texto()).toContain("Exclua ou arquive as subcategorias antes.");
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("arquiva e desarquiva pela ação explícita, sem editar arquivada (RF-08)", async () => {
    await montar();
    expect(acoesDoItem(14).map((botao) => (botao.textContent ?? "").trim())).not.toContain("Editar");

    componente.editar(mercadoArquivada);
    expect(componente.categoriaEditando).toBeNull();

    clicar(13, "Arquivar");

    expect(arquivarSpy).toHaveBeenCalledOnceWith(13);
    expect(componente.feedback).toBe("Categoria arquivada.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("exclui com confirmação e leva o foco ao título da lista (RF-07, WCAG 2.4.3)", async () => {
    await montar();

    clicar(13, "Excluir");
    const confirmar = botaoDoItem(13, "Confirmar");
    expect(document.activeElement).toBe(confirmar);

    clicar(13, "Confirmar");

    expect(excluirSpy).toHaveBeenCalledOnceWith(13);
    expect(componente.feedback).toBe("Categoria excluída.");
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-categorias") as HTMLElement);
  });

  it("cancela a exclusão com Escape e devolve o foco ao Excluir da categoria (D40)", async () => {
    await montar();
    clicar(13, "Excluir");

    const cancelar = botaoDoItem(13, "Cancelar");
    expect(cancelar.getAttribute("aria-label")).toBe("Cancelar exclusão de Aluguel");
    cancelar.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    fixture.detectChanges();

    expect(componente.confirmandoExclusao).toBeNull();
    expect(document.activeElement).toBe(botaoDoItem(13, "Excluir"));

    // Escape também no contêiner da linha (o foco pode estar em qualquer ponto da linha durante a confirmação).
    clicar(12, "Excluir");
    const linhaDaRaiz = item(12).querySelector(".categoria-linha");
    linhaDaRaiz?.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
    fixture.detectChanges();

    expect(componente.confirmandoExclusao).toBeNull();
    expect(document.activeElement).toBe(botaoDoItem(12, "Excluir"));
  });

  it("em 404 ao excluir mostra a mensagem e recarrega (RF-07)", async () => {
    await montar();
    excluirSpy.and.returnValue(
      throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Categoria não encontrada." })),
    );

    clicar(13, "Excluir");
    clicar(13, "Confirmar");

    expect(texto()).toContain("Categoria não encontrada.");
    expect(componente.confirmandoExclusao).toBeNull();
    expect(componente.ocupado).toBeFalse();
    // O "Confirmar" saiu do DOM e a linha pode nem existir mais: o foco vai ao título da lista, como no sucesso.
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-categorias") as HTMLElement);
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("explica o 409 de categoria com lançamentos do servidor e recarrega (F1-T03, RF-10)", async () => {
    await montar();
    excluirSpy.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CATEGORIA_COM_LANCAMENTOS",
          message: "Esta categoria tem lançamentos. Arquive-a para manter o histórico.",
        }),
      ),
    );

    clicar(13, "Excluir");
    clicar(13, "Confirmar");

    expect(texto()).toContain("Esta categoria tem lançamentos. Arquive-a para manter o histórico.");
    expect(componente.confirmandoExclusao).toBeNull();
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("bloqueia as ações enquanto uma escrita está em voo (D38)", async () => {
    await montar();
    const resposta = new Subject<CategoriaFinanceira>();
    arquivarSpy.and.returnValue(resposta);

    clicar(13, "Arquivar");

    expect(componente.ocupado).toBeTrue();
    expect(botaoDoItem(13, "Arquivar").disabled).toBeTrue();
    expect(botaoDoItem(12, "Arquivar").disabled).toBeTrue();

    resposta.next({ ...aluguel, arquivada: true });
    resposta.complete();
    fixture.detectChanges();

    expect(componente.ocupado).toBeFalse();
  });

  it("bloqueia editar e enviar até a recarga pós-escrita terminar (D38/D42)", async () => {
    await montar();
    const recarga = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(recarga);

    clicar(13, "Arquivar");

    const enviarFormulario = elemento().querySelector("form button[type=submit]") as HTMLButtonElement;
    expect(componente.ocupado).toBeFalse();
    expect(componente.carregando).toBeTrue();
    expect(componente.acoesBloqueadas).toBeTrue();
    expect(enviarFormulario.disabled).toBeTrue();
    // A lista dá lugar ao "Carregando" e nenhum "Editar" sobra; chamar a ação por código também não passa.
    expect(elemento().querySelector("#categoria-item-12")).toBeNull();
    componente.editar(moradia);
    expect(componente.categoriaEditando).toBeNull();

    recarga.next(categorias);
    recarga.complete();
    fixture.detectChanges();

    expect(componente.carregando).toBeFalse();
    expect(componente.acoesBloqueadas).toBeFalse();
    expect(enviarFormulario.disabled).toBeFalse();
    clicar(12, "Editar");
    expect(componente.categoriaEditando?.id).toBe(12);
  });

  it("em 401 descarta o formulário e a chave pendente, sem persistir nada (W4)", async () => {
    await montar();
    preencher({ nome: "Mercado", usarCor: false });
    criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO", message: "Sessão expirada." })));

    enviar();

    expect(componente.form.controls.nome.value).toBe("");
    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");

    criar.and.returnValue(of(moradia));
    preencher({ nome: "Mercado", usarCor: false });
    enviar();

    expect(criar.calls.count()).toBe(2);
    expect(criar.calls.argsFor(1)[1]).not.toBe(criar.calls.argsFor(0)[1]);
  });

  it("mostra erro de carga e recarrega ao tentar de novo", async () => {
    listar = jasmine.createSpy("listar").and.returnValue(throwError(() => problema(500)));
    criar = jasmine.createSpy("criar");
    atualizar = jasmine.createSpy("atualizar");
    arquivarSpy = jasmine.createSpy("arquivar");
    desarquivarSpy = jasmine.createSpy("desarquivar");
    excluirSpy = jasmine.createSpy("excluir");

    await TestBed.configureTestingModule({
      imports: [CategoriasFinanceirasComponent],
      providers: [
        provideRouter([]),
        {
          provide: CategoriaFinanceiraService,
          useValue: {
            listar,
            criar,
            atualizar,
            arquivar: arquivarSpy,
            desarquivar: desarquivarSpy,
            excluir: excluirSpy,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CategoriasFinanceirasComponent);
    componente = fixture.componentInstance;
    fixture.detectChanges();
    fixture.detectChanges();

    expect(componente.erroDeCarga).toBeTrue();
    expect(texto()).toContain("Não foi possível carregar as categorias.");

    listar.and.returnValue(of(categorias));
    const tentar = Array.from(elemento().querySelectorAll("button")).find(
      (botao) => (botao.textContent ?? "").trim() === "Tentar novamente",
    ) as HTMLButtonElement;
    tentar.click();
    fixture.detectChanges();

    expect(componente.erroDeCarga).toBeFalse();
    expect(texto()).toContain("Moradia");
  });

  it("mostra o estado vazio quando o espaço ainda não tem categoria", async () => {
    await montar([]);

    expect(texto()).toContain("Nenhuma categoria ainda. Crie a primeira ao lado.");
    expect(texto()).toContain("0 ativas · 0 arquivadas");
  });
});
