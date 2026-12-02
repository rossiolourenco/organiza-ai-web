package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dto.TransferenciaResponse;
import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T04 — visão da unidade de transferência na borda ({@link TransferenciaResponse}).
 *
 * <p>As pernas são atualizadas juntas; o {@code versao} da resposta é o das duas. Um par com versões divergentes é
 * estado impossível (falha alto) e não pode ser mascarado por {@code Math.max}: a {@code versao} devolvida seria de
 * uma perna só e o {@code PUT} seguinte ficaria em 409 eterno.</p>
 */
class TransferenciaResponseTests {

    private static final UUID GRUPO = UUID.fromString("6f1a7c52-3d1f-4b5e-8a11-9c8d7e6f5a40");

    private static LancamentoFinanceiro perna(DirecaoTransferencia direcao, long contaId, Integer versao) {
        LancamentoFinanceiro perna = new LancamentoFinanceiro();
        perna.setEspacoId(7L);
        perna.setTipo(TipoLancamento.TRANSFERENCIA);
        perna.setGrupoTransferenciaId(GRUPO);
        perna.setDirecaoTransferencia(direcao);
        perna.setContaId(contaId);
        perna.setValorCentavos(1234);
        perna.setMoeda("BRL");
        perna.setData(LocalDate.of(2026, 12, 5));
        perna.setPagoEm(LocalDate.of(2026, 12, 6));
        perna.setDescricao("Transferência");
        perna.setVersao(versao);
        return perna;
    }

    @Test
    @DisplayName("RN-020/RN-103 — o par com a mesma versão devolve a unidade com origem/destino e a versão das pernas")
    void parValidoUsaAVersaoDasDuasPernas() {
        TransferenciaResponse resposta = TransferenciaResponse.de(List.of(
            perna(DirecaoTransferencia.SAIDA, 1L, 3),
            perna(DirecaoTransferencia.ENTRADA, 2L, 3)));

        assertEquals(GRUPO, resposta.grupoId());
        assertEquals(1L, resposta.contaOrigemId());
        assertEquals(2L, resposta.contaDestinoId());
        assertEquals(1234, resposta.valorCentavos());
        assertEquals(3, resposta.versao(), "versão única do par");
    }

    @Test
    @DisplayName("RN-103 — versões divergentes falham alto em vez de esconder o par inconsistente com Math.max")
    void parComVersoesDivergentesFalhaAlto() {
        IllegalStateException erro = assertThrows(IllegalStateException.class, () -> TransferenciaResponse.de(List.of(
            perna(DirecaoTransferencia.SAIDA, 1L, 3),
            perna(DirecaoTransferencia.ENTRADA, 2L, 4))));

        assertTrue(erro.getMessage().contains("mesma versão"), erro.getMessage());
    }

    @Test
    @DisplayName("RN-103 — perna sem versão também é estado impossível e falha alto")
    void parSemVersaoFalhaAlto() {
        assertThrows(IllegalStateException.class, () -> TransferenciaResponse.de(List.of(
            perna(DirecaoTransferencia.SAIDA, 1L, null),
            perna(DirecaoTransferencia.ENTRADA, 2L, null))));
    }
}
