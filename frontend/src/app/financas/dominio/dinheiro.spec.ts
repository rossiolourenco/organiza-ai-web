import { formatarCentavos, lerCentavos, moedaValida, normalizarMoeda } from "./dinheiro";

describe("formatarCentavos", () => {
  it("formata zero, um centavo e milhares em pt-BR", () => {
    expect(formatarCentavos(0)).toBe("R$ 0,00");
    expect(formatarCentavos(1)).toBe("R$ 0,01");
    expect(formatarCentavos(123456)).toBe("R$ 1.234,56");
    expect(formatarCentavos(1234567)).toBe("R$ 12.345,67");
  });

  it("formata valores negativos com o sinal antes do símbolo", () => {
    expect(formatarCentavos(-1)).toBe("-R$ 0,01");
    expect(formatarCentavos(-123456)).toBe("-R$ 1.234,56");
  });

  it("formata outra moeda com o símbolo do pt-BR", () => {
    expect(formatarCentavos(123456, "USD")).toBe("US$ 1.234,56");
    expect(formatarCentavos(123456, "EUR")).toBe("€ 1.234,56");
    expect(formatarCentavos(1, "USD")).toBe("US$ 0,01");
  });

  it("preserva os centavos no limite seguro de number (sem ponto flutuante)", () => {
    const maximo = Number.MAX_SAFE_INTEGER;
    expect(formatarCentavos(maximo)).toBe("R$ 90.071.992.547.409,91");
    expect(formatarCentavos(-maximo)).toBe("-R$ 90.071.992.547.409,91");
    expect(formatarCentavos(9007199254740991 - 1)).toContain(",90");
  });

  it("ida e volta em 1.000 valores pseudoaleatórios (seed fixa)", () => {
    let semente = 20261129;
    const proximo = (): number => {
      semente = (semente * 1103515245 + 12345) % 2147483648;
      return semente;
    };

    for (let i = 0; i < 1000; i += 1) {
      const valor = proximo() * 1000 + (proximo() % 100);
      const formatado = formatarCentavos(valor);
      expect(lerCentavos(formatado))
        .withContext(`valor ${valor} formatado como ${formatado}`)
        .toBe(valor);
    }
  });

  it("ida e volta no limite seguro de centavos", () => {
    const valores = [Number.MAX_SAFE_INTEGER, Number.MAX_SAFE_INTEGER - 1, 2 ** 53 - 101];
    for (const valor of valores) {
      expect(lerCentavos(formatarCentavos(valor))).withContext(`valor ${valor}`).toBe(valor);
    }
  });

  it("recusa centavos não inteiros, fora do intervalo seguro e moeda inválida", () => {
    expect(() => formatarCentavos(1.5)).toThrowError(RangeError);
    expect(() => formatarCentavos(Number.MAX_SAFE_INTEGER + 2)).toThrowError(RangeError);
    expect(() => formatarCentavos(Number.NaN)).toThrowError(RangeError);
    expect(() => formatarCentavos(0, "brl")).toThrowError(TypeError);
    expect(() => formatarCentavos(0, "REAL")).toThrowError(TypeError);
  });

  it("recusa moeda cuja escala não é 2 casas (JPY/KWD exibiriam centavos inexistentes)", () => {
    expect(() => formatarCentavos(1, "JPY")).toThrowError(TypeError);
    expect(() => formatarCentavos(1, "KWD")).toThrowError(TypeError);
    expect(moedaValida("BRL")).toBeTrue();
    expect(moedaValida("USD")).toBeTrue();
    expect(moedaValida("JPY")).toBeFalse();
    expect(moedaValida("brl")).toBeFalse();
    expect(moedaValida("R$")).toBeFalse();
  });

  it("normaliza a moeda da borda e cai em BRL quando ausente/inválida", () => {
    expect(normalizarMoeda("brl")).toBe("BRL");
    expect(normalizarMoeda(" usd ")).toBe("USD");
    expect(normalizarMoeda("JPY")).toBe("BRL");
    expect(normalizarMoeda("")).toBe("BRL");
    expect(normalizarMoeda("R$")).toBe("BRL");
    expect(normalizarMoeda(null)).toBe("BRL");
  });
});

describe("lerCentavos", () => {
  it("aceita os formatos da RN-002 e o prefixo R$", () => {
    expect(lerCentavos("1.234,56")).toBe(123456);
    expect(lerCentavos("1234,56")).toBe(123456);
    expect(lerCentavos("1234")).toBe(123400);
    expect(lerCentavos("R$ 1.234,56")).toBe(123456);
    expect(lerCentavos("R$1234,56")).toBe(123456);
    expect(lerCentavos("1234.56")).toBe(123456);
  });

  it("aceita o símbolo da moeda informada (US$ no campo USD; R$ no campo BRL)", () => {
    expect(lerCentavos("US$ 1.234,56", "USD")).toBe(123456);
    expect(lerCentavos("US$ 1.234,56", "usd")).toBe(123456);
    expect(lerCentavos("1.234,56", "USD")).toBe(123456);
    expect(lerCentavos("R$ 1.234,56", "BRL")).toBe(123456);
    expect(lerCentavos("R$ 1.234,56", "USD")).toBeNull();
    expect(lerCentavos("US$ 1.234,56", "BRL")).toBeNull();
  });

  it("trata dígitos puros como reais inteiros (1234 vira R$ 1.234,00)", () => {
    expect(lerCentavos("1234")).toBe(123400);
    expect(lerCentavos("0")).toBe(0);
    expect(lerCentavos("1234567890123")).toBe(123456789012300);
    expect(lerCentavos("123456789012345")).toBeNull();
  });

  it("tolera espaços, NBSP e zeros à esquerda", () => {
    expect(lerCentavos("  R$ 1.234,56  ")).toBe(123456);
    expect(lerCentavos("R$\u00a01234,56")).toBe(123456);
    expect(lerCentavos("000123")).toBe(12300);
  });

  it("interpreta o ponto sem vírgula como milhar pt-BR, salvo a forma decimal da RN-002", () => {
    expect(lerCentavos("1.234")).toBe(123400);
    expect(lerCentavos("1.234.567")).toBe(123456700);
    expect(lerCentavos("12.34")).toBe(1234);
    expect(lerCentavos("1.23")).toBe(123);
  });

  it("aceita zero e frações de um ou dois dígitos", () => {
    expect(lerCentavos("0")).toBe(0);
    expect(lerCentavos("0,00")).toBe(0);
    expect(lerCentavos("0,01")).toBe(1);
    expect(lerCentavos("1,5")).toBe(150);
    expect(lerCentavos("1.234,5")).toBe(123450);
  });

  it("recusa letras, vazio, sinal, mais de 2 casas e milhar malformado", () => {
    const invalidos = [
      "",
      "   ",
      "abc",
      "12a",
      "1,234",
      "1.234,567",
      "1.2345,67",
      "12.34.56",
      "1 234,56",
      "1,23,45",
      "12,",
      ",12",
      "-1,00",
      "+1,00",
      "R$",
    ];
    for (const invalido of invalidos) {
      expect(lerCentavos(invalido)).withContext(`texto "${invalido}"`).toBeNull();
    }
  });

  it("recusa texto nulo e valor acima do intervalo seguro", () => {
    expect(lerCentavos(null)).toBeNull();
    expect(lerCentavos(undefined)).toBeNull();
    expect(lerCentavos("90.071.992.547.410,00")).toBeNull();
    expect(lerCentavos("90.071.992.547.409,91")).toBe(Number.MAX_SAFE_INTEGER);
  });
});
