package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * F1-T05 — mapa de sinal do lançamento no saldo (RN-012) e recusa de combinação incoerente (fail closed).
 *
 * <p>A compra no cartão não tem tipo até a F2 (RN-013); quando a tarefa dona ampliar {@link TipoLancamento}, o
 * {@code switch} exaustivo quebra a compilação e obriga a decidir o sinal — nenhum tipo novo entra no saldo por
 * acidente.</p>
 */
class SinalLancamentoTests {

    @Test
    @DisplayName("RN-012 — receita soma e despesa subtrai (valor sempre positivo no banco)")
    void receitaEDespesa() {
        assertEquals(1L, SinalLancamento.sinal(TipoLancamento.RECEITA, null));
        assertEquals(-1L, SinalLancamento.sinal(TipoLancamento.DESPESA, null));
    }

    @Test
    @DisplayName("RN-012 — transferência de entrada soma e de saída subtrai")
    void transferenciaPelaDirecao() {
        assertEquals(1L, SinalLancamento.sinal(TipoLancamento.TRANSFERENCIA, DirecaoTransferencia.ENTRADA));
        assertEquals(-1L, SinalLancamento.sinal(TipoLancamento.TRANSFERENCIA, DirecaoTransferencia.SAIDA));
    }

    @Test
    @DisplayName("RN-012 — combinação incoerente falha alto em vez de virar saldo errado")
    void combinacaoIncoerenteFalhaAlto() {
        assertThrows(IllegalStateException.class,
            () -> SinalLancamento.sinal(null, null));
        assertThrows(IllegalStateException.class,
            () -> SinalLancamento.sinal(TipoLancamento.TRANSFERENCIA, null));
        assertThrows(IllegalStateException.class,
            () -> SinalLancamento.sinal(TipoLancamento.RECEITA, DirecaoTransferencia.ENTRADA));
        assertThrows(IllegalStateException.class,
            () -> SinalLancamento.sinal(TipoLancamento.DESPESA, DirecaoTransferencia.SAIDA));
    }

    @Test
    @DisplayName("RN-013 — o mapa cobre só os tipos que afetam saldo de conta hoje (cartão entra na F2)")
    void mapaAtualCobreSomenteOsTiposDeSaldo() {
        // Compra no cartão não existe como tipo; se a F2/T03 acrescentar um tipo, este teste lembra de revisar RN-013.
        assertEquals(3, TipoLancamento.values().length);
    }
}
