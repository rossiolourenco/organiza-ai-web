import { EventoHistoricoLancamento } from "../models/consulta-lancamentos";
import { camposDoEvento, rotuloOperacao } from "./historico-lancamento";

function evento(parcial: Partial<EventoHistoricoLancamento>): EventoHistoricoLancamento {
  return {
    id: 1,
    ocorridoEm: "2026-11-30T12:00:00Z",
    autorUsuarioId: 7,
    operacao: "ALTERAR",
    antes: null,
    depois: null,
    ...parcial,
  };
}

describe("histórico de lançamento", () => {
  it("rotula as operações conhecidas e mantém uma operação futura como veio", () => {
    expect(rotuloOperacao("CRIAR")).toBe("Criado");
    expect(rotuloOperacao("alterar")).toBe("Alterado");
    expect(rotuloOperacao("EXCLUIR")).toBe("Excluído");
    expect(rotuloOperacao("RESTAURAR")).toBe("RESTAURAR");
  });

  it("na alteração mostra só os campos que mudaram, na ordem visual", () => {
    const campos = camposDoEvento(
      evento({
        antes: {
          descricao: "Almoço",
          valorCentavos: 4290,
          pagoEm: null,
          categoriaId: 34,
          observacao: "Restaurante",
        },
        depois: {
          descricao: "Almoço de equipe",
          valorCentavos: 5990,
          pagoEm: null,
          categoriaId: 34,
          observacao: "Restaurante",
        },
      }),
    );

    expect(campos).toEqual([
      { campo: "descricao", rotulo: "Descrição", antes: "Almoço", depois: "Almoço de equipe" },
      { campo: "valorCentavos", rotulo: "Valor", antes: 4290, depois: 5990 },
    ]);
  });

  it("trata ausente e null como o mesmo 'sem valor' para não poluir a alteração", () => {
    const campos = camposDoEvento(
      evento({
        antes: { descricao: "Almoço", observacao: null },
        depois: { descricao: "Almoço" },
      }),
    );

    expect(campos).toEqual([]);
  });

  it("na criação mostra o snapshot em 'depois' e na exclusão em 'antes'", () => {
    const criado = camposDoEvento(
      evento({
        operacao: "CRIAR",
        depois: { descricao: "Almoço", valorCentavos: 4290, moeda: "BRL", pagoEm: null, observacao: null },
      }),
    );
    const excluido = camposDoEvento(
      evento({
        operacao: "EXCLUIR",
        antes: { descricao: "Almoço", valorCentavos: 4290, moeda: "BRL" },
      }),
    );

    expect(criado).toEqual([
      { campo: "descricao", rotulo: "Descrição", antes: null, depois: "Almoço" },
      { campo: "valorCentavos", rotulo: "Valor", antes: null, depois: 4290 },
      { campo: "moeda", rotulo: "Moeda", antes: null, depois: "BRL" },
    ]);
    expect(excluido).toEqual([
      { campo: "descricao", rotulo: "Descrição", antes: "Almoço", depois: null },
      { campo: "valorCentavos", rotulo: "Valor", antes: 4290, depois: null },
      { campo: "moeda", rotulo: "Moeda", antes: "BRL", depois: null },
    ]);
  });

  it("devolve vazio para evento sem snapshots e ignora metadados técnicos", () => {
    expect(camposDoEvento(evento({}))).toEqual([]);
    expect(
      camposDoEvento(
        evento({
          antes: { versao: 0, id: 71 },
          depois: { versao: 1, id: 71 },
        }),
      ),
    ).toEqual([]);
  });

  it("mostra a direção do ajuste na criação e quando ela muda (F1-T07/D237)", () => {
    const criado = camposDoEvento(
      evento({
        operacao: "CRIAR",
        depois: { tipo: "AJUSTE", direcaoAjuste: "POSITIVO", valorCentavos: 5000 },
      }),
    );
    const alterado = camposDoEvento(
      evento({
        antes: { tipo: "AJUSTE", direcaoAjuste: "POSITIVO" },
        depois: { tipo: "AJUSTE", direcaoAjuste: "NEGATIVO" },
      }),
    );

    expect(criado).toEqual([
      { campo: "tipo", rotulo: "Tipo", antes: null, depois: "AJUSTE" },
      { campo: "direcaoAjuste", rotulo: "Direção do ajuste", antes: null, depois: "POSITIVO" },
      { campo: "valorCentavos", rotulo: "Valor", antes: null, depois: 5000 },
    ]);
    expect(alterado).toEqual([
      { campo: "direcaoAjuste", rotulo: "Direção do ajuste", antes: "POSITIVO", depois: "NEGATIVO" },
    ]);
  });
});
