import {
  dataApiValida,
  dataHojeApi,
  formatarDataApi,
  formatarDataHoraApi,
  lerDataApi,
  mascararData,
} from "./data";

describe("dataApiValida", () => {
  it("aceita datas existentes, inclusive 29 de fevereiro bissexto", () => {
    expect(dataApiValida("2026-01-01")).toBeTrue();
    expect(dataApiValida("2026-12-31")).toBeTrue();
    expect(dataApiValida("2024-02-29")).toBeTrue();
    expect(dataApiValida("2000-02-29")).toBeTrue();
    expect(dataApiValida("2026-04-30")).toBeTrue();
  });

  it("recusa dia, mês e ano inexistentes", () => {
    const invalidos = [
      "2026-02-29",
      "1900-02-29",
      "2026-02-30",
      "2026-04-31",
      "2026-13-01",
      "2026-00-10",
      "2026-01-00",
      "0000-01-01",
      "2026-1-01",
      "01/01/2026",
      "",
      null,
      undefined,
    ];
    for (const invalido of invalidos) {
      expect(dataApiValida(invalido)).withContext(`data ${String(invalido)}`).toBeFalse();
    }
  });
});

describe("formatarDataApi", () => {
  it("exibe dd/mm/aaaa sem deslocar o fuso", () => {
    expect(formatarDataApi("2026-01-01")).toBe("01/01/2026");
    expect(formatarDataApi("2026-11-20")).toBe("20/11/2026");
    expect(formatarDataApi("2026-12-31")).toBe("31/12/2026");
    expect(formatarDataApi("2024-02-29")).toBe("29/02/2024");
  });

  it("preserva o dia em todos os meses do ano (sem Date/toUTC)", () => {
    for (let mes = 1; mes <= 12; mes += 1) {
      const mesTexto = String(mes).padStart(2, "0");
      const api = `2026-${mesTexto}-01`;
      expect(formatarDataApi(api)).withContext(api).toBe(`01/${mesTexto}/2026`);
    }
  });

  it("devolve null para formato diferente ou data impossível", () => {
    expect(formatarDataApi("2026-02-29")).toBeNull();
    expect(formatarDataApi("31/12/2026")).toBeNull();
    expect(formatarDataApi("")).toBeNull();
    expect(formatarDataApi(null)).toBeNull();
  });
});

describe("lerDataApi", () => {
  it("converte dd/mm/aaaa para o formato da API", () => {
    expect(lerDataApi("01/01/2026")).toBe("2026-01-01");
    expect(lerDataApi("31/12/2026")).toBe("2026-12-31");
    expect(lerDataApi("29/02/2024")).toBe("2024-02-29");
  });

  it("aceita dia e mês com um dígito e espaços nas pontas", () => {
    expect(lerDataApi("1/2/2026")).toBe("2026-02-01");
    expect(lerDataApi(" 31/12/2026 ")).toBe("2026-12-31");
  });

  it("recusa datas impossíveis e formato diferente", () => {
    const invalidos = ["31/02/2026", "29/02/2026", "31/04/2026", "32/01/2026", "01/13/2026", "1/2", "2026-01-01", ""];
    for (const invalido of invalidos) {
      expect(lerDataApi(invalido)).withContext(`data ${invalido}`).toBeNull();
    }
  });

  it("é o inverso de formatarDataApi", () => {
    const datas = ["2026-01-01", "2024-02-29", "2026-10-18", "2026-12-31"];
    for (const data of datas) {
      expect(lerDataApi(formatarDataApi(data))).withContext(data).toBe(data);
    }
  });
});

describe("dataHojeApi", () => {
  it("devolve a data civil local em AAAA-MM-DD, sem passar por UTC", () => {
    expect(dataHojeApi(new Date(2026, 0, 5))).toBe("2026-01-05");
    expect(dataHojeApi(new Date(2026, 10, 29, 23, 59, 59))).toBe("2026-11-29");
    expect(dataHojeApi(new Date(2024, 1, 29, 0, 0, 1))).toBe("2024-02-29");
  });

  it("usa o calendário do aparelho quando não recebe data", () => {
    const agora = new Date();
    const esperado = `${String(agora.getFullYear()).padStart(4, "0")}-${String(agora.getMonth() + 1).padStart(2, "0")}-${String(agora.getDate()).padStart(2, "0")}`;

    expect(dataHojeApi()).toBe(esperado);
  });
});

describe("formatarDataHoraApi", () => {
  it("formata um instante ISO no fuso do aparelho com data e hora", () => {
    const instante = new Date(2026, 10, 30, 14, 5).toISOString();
    const formatado = formatarDataHoraApi(instante);

    expect(formatado).not.toBeNull();
    expect(formatado).toContain("30/11/2026");
    expect(formatado).toContain("14:05");
  });

  it("devolve null para vazio, não-string e instante inválido", () => {
    expect(formatarDataHoraApi("")).toBeNull();
    expect(formatarDataHoraApi("   ")).toBeNull();
    expect(formatarDataHoraApi("2026-11-30")).toBeNull();
    expect(formatarDataHoraApi("não é data")).toBeNull();
    expect(formatarDataHoraApi(null)).toBeNull();
    expect(formatarDataHoraApi(undefined)).toBeNull();
  });
});

describe("mascararData", () => {
  it("aplica a máscara dd/mm/aaaa progressivamente", () => {
    expect(mascararData("")).toBe("");
    expect(mascararData("0")).toBe("0");
    expect(mascararData("01")).toBe("01");
    expect(mascararData("010")).toBe("01/0");
    expect(mascararData("0102")).toBe("01/02");
    expect(mascararData("01022")).toBe("01/02/2");
    expect(mascararData("01022026")).toBe("01/02/2026");
  });

  it("descarta não dígitos, limita a 8 dígitos e reprocessa texto já mascarado", () => {
    expect(mascararData("01/02/2026")).toBe("01/02/2026");
    expect(mascararData("010220269999")).toBe("01/02/2026");
    expect(mascararData("a0b1c0d2e2f0g2h6")).toBe("01/02/2026");
    expect(mascararData(null)).toBe("");
  });
});
