import {
  MAX_TEXTO_BUSCA,
  chaveDaUrl,
  filtrosAtivos,
  filtrosDoFormulario,
  filtrosParaFormulario,
  filtrosParaUrl,
  lerFiltrosDaUrl,
  normalizarTextoBusca,
  urlForaDaCanonica,
} from "./filtros-lancamentos";

function url(valores: Record<string, string | null>): {
  get: (nome: string) => string | null;
  keys: string[];
} {
  return { get: (nome) => valores[nome] ?? null, keys: Object.keys(valores) };
}

describe("filtros de lançamentos", () => {
  it("lê todos os filtros estruturados da URL", () => {
    const filtros = lerFiltrosDaUrl(
      url({
        de: "2026-11-01",
        ate: "2026-11-30",
        contaId: "12",
        categoriaId: "34",
        status: "PENDENTE",
        tipo: "DESPESA",
        texto: "mercado",
      }),
    );

    expect(filtros).toEqual({
      de: "2026-11-01",
      ate: "2026-11-30",
      contaId: 12,
      categoriaId: 34,
      status: "PENDENTE",
      tipo: "DESPESA",
      texto: null,
    });
  });

  it("ignora valores inválidos e descarta o período inteiro quando de > ate (mesma regra da borda)", () => {
    expect(
      lerFiltrosDaUrl(
        url({
          de: "2026-12-01",
          ate: "2026-11-01",
          contaId: "0",
          categoriaId: "1.5",
          status: "X",
          tipo: "X",
          texto: "ignorado",
        }),
      ),
    ).toEqual({ de: null, ate: null, contaId: null, categoriaId: null, status: null, tipo: null, texto: null });

    expect(lerFiltrosDaUrl(url({ contaId: "1e3", categoriaId: "-1" })).contaId).toBeNull();
    expect(lerFiltrosDaUrl(url({ contaId: "1e3", categoriaId: "-1" })).categoriaId).toBeNull();

    expect(lerFiltrosDaUrl(url({ de: "2026-02-30", ate: "2026-11-01" }))).toEqual({
      de: null,
      ate: "2026-11-01",
      contaId: null,
      categoriaId: null,
      status: null,
      tipo: null,
      texto: null,
    });
  });

  it("aceita AJUSTE como tipo válido na URL e na serialização (F1-T07/D237)", () => {
    const filtros = lerFiltrosDaUrl(url({ tipo: "AJUSTE" }));

    expect(filtros.tipo).toBe("AJUSTE");
    expect(filtrosParaUrl(filtros)).toEqual({ tipo: "AJUSTE" });
    expect(filtrosAtivos(filtros)).toBeTrue();
  });

  it("só põe os filtros estruturados na URL e nunca o texto de busca", () => {
    const filtros = {
      de: "2026-11-01",
      ate: null,
      contaId: 12,
      categoriaId: null,
      status: "PAGO" as const,
      tipo: "TRANSFERENCIA" as const,
      texto: "mercado",
    };

    expect(filtrosParaUrl(filtros)).toEqual({
      de: "2026-11-01",
      contaId: "12",
      status: "PAGO",
      tipo: "TRANSFERENCIA",
    });
    expect(chaveDaUrl(filtros)).toBe("contaId=12&de=2026-11-01&status=PAGO&tipo=TRANSFERENCIA");
    expect(chaveDaUrl({ ...filtros, texto: "outro texto" })).toBe(chaveDaUrl(filtros));
  });

  it("compara a URL com a forma canônica para normalizar uma vez na abertura (D196/W4)", () => {
    const filtros = {
      de: "2026-11-01",
      ate: null,
      contaId: 12,
      categoriaId: null,
      status: "PAGO" as const,
      tipo: null,
      texto: null,
    };

    expect(
      urlForaDaCanonica(
        url({ de: "2026-11-01", contaId: "12", status: "PAGO" }),
        filtros,
      ),
    ).toBeFalse();

    // Valor inválido descartado pela leitura.
    expect(urlForaDaCanonica(url({ contaId: "0" }), filtros)).toBeTrue();
    // Texto de busca nunca deve permanecer na URL.
    expect(urlForaDaCanonica(url({ de: "2026-11-01", contaId: "12", status: "PAGO", texto: "mercado" }), filtros))
      .toBeTrue();
    // Chave desconhecida também é removida pela normalização.
    expect(urlForaDaCanonica(url({ de: "2026-11-01", contaId: "12", status: "PAGO", extra: "1" }), filtros))
      .toBeTrue();
    // Forma canônica parcial não é aceita como completa.
    expect(urlForaDaCanonica(url({ de: "2026-11-01" }), filtros)).toBeTrue();
  });

  it("reconhece filtros ativos inclusive o texto em memória", () => {
    const vazio = {
      de: null,
      ate: null,
      contaId: null,
      categoriaId: null,
      status: null,
      tipo: null,
      texto: null,
    };

    expect(filtrosAtivos(vazio)).toBeFalse();
    expect(filtrosAtivos({ ...vazio, texto: "  " })).toBeFalse();
    expect(filtrosAtivos({ ...vazio, texto: "almoço" })).toBeTrue();
    expect(filtrosAtivos({ ...vazio, tipo: "RECEITA" })).toBeTrue();
  });

  it("normaliza NFC/trim do texto e recusa vazio ou acima do teto", () => {
    expect(normalizarTextoBusca("  Almoço  ")).toBe("Almoço");
    expect(normalizarTextoBusca("Almoc\u0327o")).toBe("Almoço".normalize("NFC"));
    expect(normalizarTextoBusca("")).toBeNull();
    expect(normalizarTextoBusca("   ")).toBeNull();
    expect(normalizarTextoBusca("a".repeat(MAX_TEXTO_BUSCA + 1))).toBeNull();
  });

  it("converte formulário ↔ filtros preservando o texto como string no formulário", () => {
    const filtros = filtrosDoFormulario({
      de: "2026-11-01",
      ate: null,
      contaId: 12,
      categoriaId: null,
      status: "PENDENTE",
      tipo: "DESPESA",
      texto: "  Almoço  ",
    });
    expect(filtros.texto).toBe("Almoço");

    expect(filtrosParaFormulario(filtros)).toEqual({
      de: "2026-11-01",
      ate: null,
      contaId: 12,
      categoriaId: null,
      status: "PENDENTE",
      tipo: "DESPESA",
      texto: "Almoço",
    });
  });
});
