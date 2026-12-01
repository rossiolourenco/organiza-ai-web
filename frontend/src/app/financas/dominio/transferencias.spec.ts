import { LancamentoFinanceiro, TipoLancamentoFinanceiro } from "../models/lancamento-financeiro";
import { DirecaoTransferencia } from "../models/transferencia";
import { agruparLancamentos } from "./transferencias";

/**
 * Consolidação das pernas de transferência (F1-T04-web).
 *
 * O foco é o contrato da lista: cada perna aparece uma única vez, o par completo vira uma linha editável e um par
 * incompleto não some nem vira receita/despesa. Nenhum valor é somado (F1-T05).
 */

let proximoId = 1;

function lancamento(
  tipo: TipoLancamentoFinanceiro,
  extra: Partial<LancamentoFinanceiro> = {},
): LancamentoFinanceiro {
  const id = proximoId++;
  return {
    id,
    tipo,
    descricao: `Registro ${id}`,
    valorCentavos: 1000,
    moeda: "BRL",
    data: "2026-11-20",
    pagoEm: null,
    contaId: 12,
    categoriaId: tipo === "TRANSFERENCIA" || tipo === "AJUSTE" ? null : 34,
    grupoTransferenciaId: null,
    direcaoTransferencia: null,
    direcaoAjuste: tipo === "AJUSTE" ? "POSITIVO" : null,
    observacao: null,
    versao: 0,
    criadoEm: "2026-11-20T10:00:00Z",
    atualizadoEm: "2026-11-20T10:00:00Z",
    ...extra,
  };
}

function perna(
  grupoId: string,
  direcao: DirecaoTransferencia,
  extra: Partial<LancamentoFinanceiro> = {},
): LancamentoFinanceiro {
  return lancamento("TRANSFERENCIA", {
    grupoTransferenciaId: grupoId,
    direcaoTransferencia: direcao,
    valorCentavos: 50000,
    pagoEm: "2026-11-20",
    descricao: "Para a poupança",
    contaId: direcao === "SAIDA" ? 12 : 15,
    ...extra,
  });
}

describe("agruparLancamentos", () => {
  beforeEach(() => {
    proximoId = 1;
  });

  it("mantém o ajuste de saldo como uma linha própria, sem consolidar com transferência (F1-T07)", () => {
    const ajuste = lancamento("AJUSTE", { descricao: "Correção do saldo", direcaoAjuste: "NEGATIVO" });

    const linhas = agruparLancamentos([ajuste]);

    expect(linhas.length).toBe(1);
    expect(linhas[0].tipo).toBe("LANCAMENTO");
    expect(linhas[0].tipo === "LANCAMENTO" && linhas[0].lancamento.direcaoAjuste).toBe("NEGATIVO");
  });

  it("mantém lançamentos simples e consolida o par na posição da primeira perna (RF-03/D134)", () => {
    const salario = lancamento("RECEITA", { descricao: "Salário" });
    const saida = perna("grupo-1", "SAIDA");
    const entrada = perna("grupo-1", "ENTRADA");
    const almoco = lancamento("DESPESA", { descricao: "Almoço" });

    const linhas = agruparLancamentos([salario, entrada, saida, almoco]);

    expect(linhas.map((linha) => (linha.tipo === "LANCAMENTO" ? linha.lancamento.descricao : "TRANSFERÊNCIA")))
      .toEqual(["Salário", "TRANSFERÊNCIA", "Almoço"]);
    const transferencia = linhas[1];
    if (transferencia?.tipo !== "TRANSFERENCIA") throw new Error("Linha de transferência esperada.");
    expect(transferencia.transferencia).toEqual(
      jasmine.objectContaining({
        chave: "grupo-1",
        grupoId: "grupo-1",
        contaOrigemId: 12,
        contaDestinoId: 15,
        valorCentavos: 50000,
        moeda: "BRL",
        data: "2026-11-20",
        pagoEm: "2026-11-20",
        descricao: "Para a poupança",
        versao: 0,
        estado: "completa",
      }),
    );
  });

  it("consome as duas pernas mesmo separadas por outros lançamentos", () => {
    const saida = perna("grupo-2", "SAIDA");
    const entrada = perna("grupo-2", "ENTRADA");

    const linhas = agruparLancamentos([saida, lancamento("DESPESA"), entrada]);

    expect(linhas.length).toBe(2);
    expect(linhas.filter((linha) => linha.tipo === "TRANSFERENCIA").length).toBe(1);
  });

  it("marca como parcial a perna sem par, sem tratá-la como receita/despesa", () => {
    const saida = perna("grupo-3", "SAIDA", { valorCentavos: 700 });

    const linhas = agruparLancamentos([saida]);

    expect(linhas.length).toBe(1);
    const linha = linhas[0];
    if (linha?.tipo !== "TRANSFERENCIA") throw new Error("Linha de transferência esperada.");
    expect(linha.transferencia.estado).toBe("parcial");
    expect(linha.transferencia.contaOrigemId).toBe(12);
    expect(linha.transferencia.contaDestinoId).toBeNull();
    expect(linha.transferencia.valorCentavos).toBe(700);

    const semGrupo = lancamento("TRANSFERENCIA", { grupoTransferenciaId: null, direcaoTransferencia: "ENTRADA" });
    const outra = agruparLancamentos([semGrupo])[0];
    if (outra?.tipo !== "TRANSFERENCIA") throw new Error("Linha de transferência esperada.");
    expect(outra.transferencia.grupoId).toBeNull();
    expect(outra.transferencia.estado).toBe("parcial");
    expect(outra.transferencia.chave).toBe(`perna-${semGrupo.id}`);
  });

  it("marca como divergente o par com versões diferentes", () => {
    const saida = perna("grupo-4", "SAIDA", { versao: 2 });
    const entrada = perna("grupo-4", "ENTRADA", { versao: 3 });

    const divergente = agruparLancamentos([saida, entrada])[0];
    if (divergente?.tipo !== "TRANSFERENCIA") throw new Error("Linha de transferência esperada.");
    expect(divergente.transferencia.estado).toBe("divergente");
  });

  it("marca como divergente o par com perna repetida", () => {
    const saida = perna("grupo-5", "SAIDA", { versao: 2 });
    const entrada = perna("grupo-5", "ENTRADA", { versao: 2 });

    const repetida = agruparLancamentos([saida, entrada, perna("grupo-5", "SAIDA", { versao: 2 })])[0];
    if (repetida?.tipo !== "TRANSFERENCIA") throw new Error("Linha de transferência esperada.");
    expect(repetida.transferencia.estado).toBe("divergente");
  });

  it("cada perna aparece exatamente uma vez com grupos e lançamentos aleatórios (propriedade)", () => {
    for (let rodada = 0; rodada < 200; rodada++) {
      const registros: LancamentoFinanceiro[] = [];
      const totalGrupos = Math.floor(Math.random() * 5);
      const totalSimples = Math.floor(Math.random() * 5);

      for (let grupo = 0; grupo < totalGrupos; grupo++) {
        const grupoId = `grupo-${rodada}-${grupo}`;
        registros.push(perna(grupoId, "SAIDA"));
        registros.push(perna(grupoId, "ENTRADA"));
      }
      for (let simples = 0; simples < totalSimples; simples++) {
        registros.push(lancamento(simples % 2 === 0 ? "RECEITA" : "DESPESA"));
      }

      // A ordem do servidor não importa para a unicidade; embaralha sem perder registros.
      registros.sort(() => Math.random() - 0.5);
      const linhas = agruparLancamentos(registros);

      expect(linhas.length).toBe(totalGrupos + totalSimples);
      const idsNasLinhas = linhas.flatMap((linha) =>
        linha.tipo === "LANCAMENTO" ? [linha.lancamento.id] : [],
      );
      expect(new Set(idsNasLinhas).size).toBe(totalSimples);
      expect(linhas.filter((linha) => linha.tipo === "TRANSFERENCIA").length).toBe(totalGrupos);
      expect(linhas.filter((linha) => linha.tipo === "TRANSFERENCIA").every((linha) =>
        linha.tipo === "TRANSFERENCIA" && linha.transferencia.estado === "completa",
      )).toBeTrue();
    }
  });
});
