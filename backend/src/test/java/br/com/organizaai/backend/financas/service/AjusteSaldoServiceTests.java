package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.AjusteNaoEncontradoException;
import br.com.organizaai.backend.financas.dominio.ContaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.AjusteSaldoAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.AjusteSaldoCriacaoRequest;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoConta;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * F1-T07 — unidade do serviço de ajuste: defesa em profundidade da borda (direção/valor/observação), 404
 * indistinguível para recurso de outro espaço/não-ajuste e a trilha fica fora do caminho de erro.
 */
class AjusteSaldoServiceTests {

    private static final long ESPACO = 10L;
    private static final long USUARIO = 1L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LancamentoFinanceiroRepository lancamentos = mock(LancamentoFinanceiroRepository.class);
    private final ContaFinanceiraRepository contas = mock(ContaFinanceiraRepository.class);
    private final AuditoriaFinanceiraService auditoria = mock(AuditoriaFinanceiraService.class);
    private final ContextoEspacoRls contexto = new ContextoEspacoRls(null) {
        @Override
        public void definirUsuario(Long usuarioId) {
        }

        @Override
        public void definirEspaco(Long espacoId) {
        }
    };

    private AjusteSaldoService servico() {
        return new AjusteSaldoService(lancamentos, contas, contexto, auditoria);
    }

    private AjusteSaldoCriacaoRequest requisicao(String direcao, long valorCentavos, long contaId) {
        return new AjusteSaldoCriacaoRequest(direcao, JSON.getNodeFactory().numberNode(valorCentavos),
            LocalDate.of(2026, 12, 5), null, contaId, "Ajuste", null, null);
    }

    @Test
    @DisplayName("RN-012 — direção inválida falha no serviço (400) sem consultar o banco")
    void direcaoInvalidaFalhaNoServico() {
        ValorInvalidoException falha = assertThrows(ValorInvalidoException.class,
            () -> servico().criar(USUARIO, ESPACO, requisicao("LATERAL", 100, 1L)));
        assertEquals("direcao", falha.campos().getFirst().campo());
        verifyNoInteractions(contas, lancamentos);
    }

    @Test
    @DisplayName("RN-001 — valor inválido falha no serviço (400) com o campo valorCentavos")
    void valorInvalidoFalhaNoServico() {
        when(contas.findByIdAndEspacoId(1L, ESPACO)).thenReturn(Optional.of(conta(1L)));

        ValorInvalidoException falha = assertThrows(ValorInvalidoException.class,
            () -> servico().criar(USUARIO, ESPACO, requisicao("POSITIVO", 0, 1L)));
        assertEquals("valorCentavos", falha.campos().getFirst().campo());
    }

    private static ContaFinanceira conta(long id) {
        ContaFinanceira conta = new ContaFinanceira();
        conta.setId(id);
        conta.setEspacoId(ESPACO);
        conta.setNome("Corrente");
        conta.setTipo(TipoConta.CORRENTE);
        conta.setSaldoInicialCentavos(0);
        conta.setDataSaldoInicial(LocalDate.of(2026, 1, 1));
        conta.setMoeda("BRL");
        return conta;
    }

    @Test
    @DisplayName("ADR-0005 — conta de outro espaço/inexistente é 404 indistinguível")
    void contaDeOutroEspacoEh404() {
        when(contas.findByIdAndEspacoId(1L, ESPACO)).thenReturn(Optional.empty());

        assertThrows(ContaNaoEncontradaException.class,
            () -> servico().criar(USUARIO, ESPACO, requisicao("POSITIVO", 100, 1L)));
        verifyNoInteractions(lancamentos);
    }

    @Test
    @DisplayName("F1-T07 — editar/excluir um id que não é AJUSTE (lançamento/transferência) é 404")
    void idDeNaoAjusteEh404() {
        LancamentoFinanceiro despesa = new LancamentoFinanceiro();
        despesa.setId(5L);
        despesa.setTipo(TipoLancamento.DESPESA);
        when(lancamentos.findByIdAndEspacoId(5L, ESPACO)).thenReturn(Optional.of(despesa));

        assertThrows(AjusteNaoEncontradoException.class,
            () -> servico().excluir(USUARIO, ESPACO, 5L));
        assertThrows(AjusteNaoEncontradoException.class,
            () -> servico().atualizar(USUARIO, ESPACO, 5L,
                new AjusteSaldoAtualizacaoRequest("POSITIVO", JSON.getNodeFactory().numberNode(100),
                    LocalDate.of(2026, 12, 5), null, 1L, "Ajuste", null, null, 0)));
        verifyNoInteractions(auditoria);
    }

    @Test
    @DisplayName("F1-T07 — um lançamento/transferência não vira ajuste pela rota de ajuste (carregar exige tipo AJUSTE)")
    void tipoAjusteExigido() {
        LancamentoFinanceiro receita = new LancamentoFinanceiro();
        receita.setId(7L);
        receita.setTipo(TipoLancamento.RECEITA);
        when(lancamentos.findByIdAndEspacoId(7L, ESPACO)).thenReturn(Optional.of(receita));

        assertThrows(AjusteNaoEncontradoException.class,
            () -> servico().excluir(USUARIO, ESPACO, 7L));
    }
}
