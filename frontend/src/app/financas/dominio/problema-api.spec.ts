import { HttpErrorResponse } from "@angular/common/http";

import { traduzirErroApi } from "./problema-api";

function erro(status: number, corpo: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo });
}

describe("traduzirErroApi", () => {
  it("400 DADOS_INVALIDOS usa texto pt-BR e mapeia errors[] por campo", () => {
    const resposta = traduzirErroApi(
      erro(400, {
        status: 400,
        title: "Dados inválidos",
        detail: "Confira os campos.",
        message: "Confira os campos.",
        code: "DADOS_INVALIDOS",
        errors: [
          { campo: "valorCentavos", mensagem: "Informe um valor maior que zero." },
          { campo: "data", mensagem: "Data inválida." },
        ],
      }),
    );

    expect(resposta.mensagem).toBe("Confira os dados informados e tente novamente.");
    expect(resposta.campos["valorCentavos"]).toBe("Informe um valor maior que zero.");
    expect(resposta.campos["data"]).toBe("Data inválida.");
  });

  it("422 CHAVE_IDEMPOTENCIA_REUTILIZADA tem texto próprio", () => {
    const resposta = traduzirErroApi(
      erro(422, {
        status: 422,
        message: "Chave de idempotência reutilizada",
        code: "CHAVE_IDEMPOTENCIA_REUTILIZADA",
        errors: [{ campo: "valorCentavos", mensagem: "Valor inválido" }],
      }),
    );

    expect(resposta.mensagem).toBe(
      "Esta ação já foi enviada com outros dados. Recarregue a página e tente novamente.",
    );
    expect(resposta.campos["valorCentavos"]).toBe("Valor inválido");
  });

  it("401 NAO_AUTENTICADO e 409 CONFLITO têm texto próprio", () => {
    expect(traduzirErroApi(erro(401, { code: "NAO_AUTENTICADO", message: "Não autenticado" })).mensagem).toBe(
      "Sua sessão expirou. Entre novamente para continuar.",
    );
    expect(traduzirErroApi(erro(409, { code: "CONFLITO", message: "Conflito" })).mensagem).toBe(
      "Este registro foi alterado por outra pessoa. Recarregue e tente novamente.",
    );
  });

  it("4xx sem code conhecido usa message (compatibilidade)", () => {
    const resposta = traduzirErroApi(
      erro(400, { status: 400, message: "Informe um nome para a conta.", code: "NOME_OBRIGATORIO" }),
    );

    expect(resposta.mensagem).toBe("Informe um nome para a conta.");
    expect(resposta.campos).toEqual({});
  });

  it("4xx sem message cai no texto do status", () => {
    expect(traduzirErroApi(erro(404, null)).mensagem).toBe("Não encontramos o que você procura.");
    expect(traduzirErroApi(erro(403, {})).mensagem).toBe("Você não tem permissão para esta ação.");
    expect(traduzirErroApi(erro(429, {})).mensagem).toBe(
      "Muitas tentativas. Aguarde um instante e tente novamente.",
    );
  });

  it("500 devolve mensagem genérica sem detail, message, errors nem stack trace", () => {
    const resposta = traduzirErroApi(
      erro(500, {
        status: 500,
        title: "Erro interno",
        detail: "SQLState 23505 na tabela lancamentos",
        message: "NullPointerException em LancamentoService",
        code: "ERRO_INTERNO",
        errors: [{ campo: "segredo", mensagem: "stack trace" }],
      }),
    );

    expect(resposta.mensagem).toBe(
      "Não foi possível concluir a ação agora. Tente novamente em alguns instantes.",
    );
    expect(resposta.campos).toEqual({});
    expect(resposta.mensagem).not.toContain("SQL");
    expect(resposta.mensagem).not.toContain("NullPointer");
  });

  it("502 e corpo em texto não vazam o conteúdo do servidor", () => {
    const resposta = traduzirErroApi(erro(502, "Bad Gateway: backend inacessível"));

    expect(resposta.mensagem).toBe(
      "Não foi possível concluir a ação agora. Tente novamente em alguns instantes.",
    );
    expect(resposta.mensagem).not.toContain("Gateway");
    expect(resposta.campos).toEqual({});
  });

  it("status 0 (rede) devolve mensagem de conexão", () => {
    expect(traduzirErroApi(erro(0, new ProgressEvent("error"))).mensagem).toBe(
      "Não foi possível falar com o servidor. Verifique sua conexão e tente novamente.",
    );
  });

  it("ignora errors[] malformado, vazio e chaves de protótipo", () => {
    const resposta = traduzirErroApi(
      erro(400, {
        code: "DADOS_INVALIDOS",
        errors: [
          { campo: "  ", mensagem: "vazio" },
          { campo: "valor", mensagem: "  " },
          { campo: 10, mensagem: "campo numérico" },
          { campo: "__proto__", mensagem: "poluído" },
          { campo: "constructor", mensagem: "poluído" },
          { campo: "valorCentavos", mensagem: " Valor inválido " },
        ],
      }),
    );

    expect(resposta.campos["valorCentavos"]).toBe("Valor inválido");
    expect(resposta.campos[""]).toBeUndefined();
    expect(Object.prototype.hasOwnProperty.call(resposta.campos, "__proto__")).toBeFalse();
    expect(Object.prototype.hasOwnProperty.call(resposta.campos, "constructor")).toBeFalse();
    expect(Object.keys(resposta.campos)).toEqual(["valorCentavos"]);
  });

  it("errors[] que não é lista é ignorado", () => {
    const resposta = traduzirErroApi(erro(400, { code: "DADOS_INVALIDOS", errors: "campo=valor" }));
    expect(resposta.campos).toEqual({});
  });

  it("code com chave de protótipo cai no message do 4xx, nunca no Object.prototype", () => {
    for (const codigo of ["__proto__", "constructor", "toString"]) {
      const resposta = traduzirErroApi(erro(400, { code: codigo, message: "Dados recusados." }));
      expect(resposta.mensagem).withContext(codigo).toBe("Dados recusados.");
    }
  });
});
