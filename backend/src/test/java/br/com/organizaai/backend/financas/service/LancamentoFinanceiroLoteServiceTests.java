package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.AcaoLoteLancamentoRequest;
import br.com.organizaai.backend.financas.dto.ItemAcaoLoteRequest;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * F1-T06 — defesa em profundidade do lote fora do bean validation (RF-033).
 *
 * <p>O DTO já recusa lista vazia/maior e item nulo, mas o serviço também precisa falhar com
 * {@code VALOR_INVALIDO} e {@code errors[itens]} se for chamado direto com uma seleção inválida — nunca NPE.
 * O caminho HTTP é provado em {@code LancamentosLoteApiTests}/{@code LancamentosLoteCotaApiTests}.</p>
 */
class LancamentoFinanceiroLoteServiceTests {

    private final LancamentoFinanceiroRepository lancamentos = mock(LancamentoFinanceiroRepository.class);
    private final CategoriaFinanceiraRepository categorias = mock(CategoriaFinanceiraRepository.class);
    private final ContextoEspacoRls contextoRls = mock(ContextoEspacoRls.class);
    private final AuditoriaFinanceiraService auditoria = mock(AuditoriaFinanceiraService.class);
    private final LancamentoFinanceiroLoteService servico = new LancamentoFinanceiroLoteService(
        lancamentos, categorias, contextoRls, auditoria);

    private static AcaoLoteLancamentoRequest pedido(List<ItemAcaoLoteRequest> itens) {
        return new AcaoLoteLancamentoRequest("MARCAR_PAGO", LocalDate.of(2026, 11, 30), null, itens);
    }

    private void assertItensInvalidos(List<ItemAcaoLoteRequest> itens, String mensagem) {
        ValorInvalidoException erro = assertThrows(ValorInvalidoException.class,
            () -> servico.executar(7L, 11L, pedido(itens)));
        assertEquals("VALOR_INVALIDO", erro.codigo());
        assertEquals(400, erro.status());
        assertEquals("itens", erro.campos().getFirst().campo());
        assertEquals(mensagem, erro.campos().getFirst().mensagem());
    }

    @Test
    @DisplayName("RF-033 — item nulo na lista vira VALOR_INVALIDO com errors[itens], sem NPE")
    void itemNuloEhValorInvalido() {
        assertItensInvalidos(Arrays.asList((ItemAcaoLoteRequest) null), "Lançamento obrigatório.");
    }

    @Test
    @DisplayName("RF-033 — lista nula/vazia e acima de 100 são recusadas pelo serviço")
    void listaForaDoContratoEhValorInvalido() {
        assertItensInvalidos(null, "Informe ao menos um lançamento.");
        assertItensInvalidos(Collections.emptyList(), "Informe ao menos um lançamento.");

        ItemAcaoLoteRequest item = new ItemAcaoLoteRequest(1L, 0);
        assertItensInvalidos(Collections.nCopies(101, item),
            "Uma ação em lote aceita no máximo 100 lançamentos.");
    }
}
