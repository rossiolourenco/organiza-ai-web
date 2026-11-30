package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Retrato de lançamento para a trilha {@code auditoria_financeira} (ADR-0008, F1-T03/F1-T04/F1-T07).
 *
 * <p>Só campos simples e serializáveis (sem entidade/associação); datas viram texto ISO para o snapshot não
 * depender do módulo de data do Jackson. Compartilhado pelos serviços de lançamentos, transferências e ajuste para
 * que as duas pernas (e o ajuste) tenham exatamente o mesmo formato de antes/depois (D122).</p>
 */
final class RetratoLancamento {

    private RetratoLancamento() {
    }

    static Map<String, Object> de(LancamentoFinanceiro lancamento) {
        Map<String, Object> retrato = new LinkedHashMap<>();
        retrato.put("id", lancamento.getId());
        retrato.put("tipo", lancamento.getTipo() == null ? null : lancamento.getTipo().name());
        retrato.put("descricao", lancamento.getDescricao());
        retrato.put("valorCentavos", lancamento.getValorCentavos());
        retrato.put("moeda", lancamento.getMoeda());
        retrato.put("data", lancamento.getData() == null ? null : lancamento.getData().toString());
        retrato.put("pagoEm", lancamento.getPagoEm() == null ? null : lancamento.getPagoEm().toString());
        retrato.put("contaId", lancamento.getContaId());
        retrato.put("categoriaId", lancamento.getCategoriaId());
        retrato.put("grupoTransferenciaId", lancamento.getGrupoTransferenciaId() == null
            ? null : lancamento.getGrupoTransferenciaId().toString());
        retrato.put("direcaoTransferencia", lancamento.getDirecaoTransferencia() == null
            ? null : lancamento.getDirecaoTransferencia().name());
        retrato.put("direcaoAjuste", lancamento.getDirecaoAjuste() == null
            ? null : lancamento.getDirecaoAjuste().name());
        retrato.put("observacao", lancamento.getObservacao());
        retrato.put("versao", lancamento.getVersao());
        return retrato;
    }
}
