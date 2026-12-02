package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.EstouroAritmeticoException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.DirecaoAjuste;
import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.TipoConta;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioLancamento;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * F1-T05 — unidade do serviço de saldos: "hoje" no fuso do espaço (RN-080), composição das somas agregadas com o
 * sinal de RN-012, escolha das contas pela RN-015 e as consultas com a âncora/data certas (RN-010/011/014).
 *
 * <p>O banco de verdade é coberto por {@code SaldosFinanceirosApiTests} (H2) e
 * {@code PostgresIntegrationTests} (PostgreSQL); aqui os colaboradores são mocks para provar a fiação e o fuso
 * com relógio fixo.</p>
 */
class SaldoFinanceiroServiceTests {

    private static final Instant INSTANTE = Instant.parse("2026-11-29T02:30:00Z");
    private static final long ESPACO = 10L;
    private static final long USUARIO = 1L;

    private final ContaFinanceiraRepository contas = mock(ContaFinanceiraRepository.class);
    private final LancamentoFinanceiroRepository lancamentos = mock(LancamentoFinanceiroRepository.class);
    private final EspacoRepository espacos = mock(EspacoRepository.class);
    private final ContextoEspacoRls contexto = new ContextoEspacoRls(null) {
        @Override
        public void definirUsuario(Long usuarioId) {
        }

        @Override
        public void definirEspaco(Long espacoId) {
        }
    };

    private SaldoFinanceiroService servico() {
        return new SaldoFinanceiroService(contas, lancamentos, espacos, contexto,
            Clock.fixed(INSTANTE, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("RN-080 — 'hoje' é o dia no fuso do espaço, não UTC (São Paulo × Tóquio com o mesmo instante)")
    void hojeNoFusoDoEspaco() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "America/Sao_Paulo")));
        when(espacos.findById(11L)).thenReturn(Optional.of(espaco(11L, "Asia/Tokyo")));
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(any())).thenReturn(List.of());

        SaldoFinanceiroService servico = servico();

        SaldosDoEspaco saoPaulo = servico.calcular(USUARIO, ESPACO, null, false);
        assertEquals(LocalDate.of(2026, 11, 28), saoPaulo.hoje(),
            "02:30Z é 23:30 do dia 28 em São Paulo");
        assertEquals(saoPaulo.hoje(), saoPaulo.data(), "sem data pedida, a referência é o hoje do espaço");

        SaldosDoEspaco toquio = servico.calcular(USUARIO, 11L, null, false);
        assertEquals(LocalDate.of(2026, 11, 29), toquio.hoje(),
            "02:30Z é 11:30 do dia 29 em Tóquio — o mesmo instante, outro dia de negócio");
    }

    @Test
    @DisplayName("RN-010/RN-011/RN-012 — realizado e previsto compõem as somas agregadas com o sinal do lançamento")
    void composicaoDasSomasAgregadas() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Corrente", 100000, false);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));

        LocalDate inicio = LocalDate.of(2026, 1, 1);
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        LocalDate referencia = LocalDate.of(2026, 12, 31);
        SomatorioLancamento receitaPaga = somatorio(TipoLancamento.RECEITA, null, 30000);
        SomatorioLancamento despesaPaga = somatorio(TipoLancamento.DESPESA, null, 10000);
        SomatorioLancamento saidaTransferencia = somatorio(TipoLancamento.TRANSFERENCIA,
            DirecaoTransferencia.SAIDA, 7000);
        SomatorioLancamento despesaPendente = somatorio(TipoLancamento.DESPESA, null, 5000);
        when(lancamentos.somarPagosPorTipo(ESPACO, 1L, inicio, referencia))
            .thenReturn(List.of(receitaPaga, despesaPaga));
        when(lancamentos.somarPagosPorTipo(ESPACO, 1L, inicio, hoje))
            .thenReturn(List.of(receitaPaga, saidaTransferencia));
        when(lancamentos.somarPendentesPorTipo(ESPACO, 1L, inicio, referencia))
            .thenReturn(List.of(despesaPendente));

        SaldosDoEspaco saldos = servico().calcular(USUARIO, ESPACO, referencia, false);

        // realizado = 100000 + (30000 - 10000); previsto = 100000 + (30000 - 7000) - 5000
        assertEquals(120000, saldos.contas().getFirst().realizado().centavos());
        assertEquals(118000, saldos.contas().getFirst().previsto().centavos());
        assertEquals(120000, saldos.totalRealizado().centavos());
        assertEquals(118000, saldos.totalPrevisto().centavos());
        assertEquals("BRL", saldos.moeda().codigo());

        verify(lancamentos).somarPagosPorTipo(ESPACO, 1L, inicio, referencia);
        verify(lancamentos).somarPagosPorTipo(ESPACO, 1L, inicio, hoje);
        verify(lancamentos).somarPendentesPorTipo(ESPACO, 1L, inicio, referencia);
    }

    @Test
    @DisplayName("RN-012/F1-T07 — o ajuste positivo soma e o negativo subtrai no saldo realizado (agrupado por direção)")
    void ajusteNoSaldo() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Corrente", 100000, false);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));

        LocalDate inicio = LocalDate.of(2026, 1, 1);
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        LocalDate referencia = LocalDate.of(2026, 12, 31);
        SomatorioLancamento ajustePositivo = somatorioAjuste(DirecaoAjuste.POSITIVO, 5000);
        SomatorioLancamento ajusteNegativo = somatorioAjuste(DirecaoAjuste.NEGATIVO, 2000);
        when(lancamentos.somarPagosPorTipo(ESPACO, 1L, inicio, referencia))
            .thenReturn(List.of(ajustePositivo, ajusteNegativo));
        when(lancamentos.somarPagosPorTipo(ESPACO, 1L, inicio, hoje))
            .thenReturn(List.of(ajustePositivo, ajusteNegativo));
        when(lancamentos.somarPendentesPorTipo(ESPACO, 1L, inicio, referencia)).thenReturn(List.of());

        SaldosDoEspaco saldos = servico().calcular(USUARIO, ESPACO, referencia, false);

        // realizado = 100000 + 5000 - 2000; previsto idem (sem pendentes)
        assertEquals(103000, saldos.contas().getFirst().realizado().centavos());
        assertEquals(103000, saldos.contas().getFirst().previsto().centavos());
    }

    @Test
    @DisplayName("RN-010/RN-011 — com a data pedida igual a hoje, o realizado é consultado uma única vez")
    void dataIgualHojeReaproveitaConsulta() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Corrente", 0, false);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));
        when(lancamentos.somarPagosPorTipo(any(), any(), any(), any())).thenReturn(List.of());
        when(lancamentos.somarPendentesPorTipo(any(), any(), any(), any())).thenReturn(List.of());

        servico().calcular(USUARIO, ESPACO, null, false);

        verify(lancamentos, times(1)).somarPagosPorTipo(any(), any(), any(), any());
        verify(lancamentos, times(1)).somarPendentesPorTipo(any(), any(), any(), any());
    }

    @Test
    @DisplayName("RN-015 — arquivada fica fora da lista e do total por padrão e entra com incluirArquivadas")
    void arquivadasForaDoTotalPorPadrao() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira ativa = conta(1L, "Corrente", 1000, false);
        ContaFinanceira arquivada = conta(2L, "Antiga", 2000, true);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(ativa));
        when(contas.findByEspacoIdOrderByNomeAsc(ESPACO)).thenReturn(List.of(ativa, arquivada));
        when(lancamentos.somarPagosPorTipo(any(), any(), any(), any())).thenReturn(List.of());
        when(lancamentos.somarPendentesPorTipo(any(), any(), any(), any())).thenReturn(List.of());

        SaldoFinanceiroService servico = servico();
        SaldosDoEspaco padrao = servico.calcular(USUARIO, ESPACO, null, false);
        assertEquals(1, padrao.contas().size());
        assertEquals(1000, padrao.totalRealizado().centavos(), "arquivada não soma (RN-015)");
        verify(contas, never()).findByEspacoIdOrderByNomeAsc(ESPACO);

        SaldosDoEspaco comArquivadas = servico.calcular(USUARIO, ESPACO, null, true);
        assertEquals(2, comArquivadas.contas().size());
        assertEquals(3000, comArquivadas.totalRealizado().centavos(),
            "pedidas explicitamente, as arquivadas somam no total");
    }

    @Test
    @DisplayName("RN-080 — data fora de 0001–9999 é erro de entrada (defesa em profundidade da borda)")
    void dataForaDoIntervalo() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));

        assertThrows(ValorInvalidoException.class,
            () -> servico().calcular(USUARIO, ESPACO, LocalDate.of(10000, 1, 1), false));
    }

    @Test
    @DisplayName("RN-080 — fuso inválido no espaço falha alto em vez de calcular 'hoje' no fuso errado")
    void fusoInvalidoFalhaAlto() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "Marte/Olympus")));

        assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, null, false));
    }

    @Test
    @DisplayName("RN-001/D160 — moeda corrompida no banco falha alto (dado inválido), nunca vira 400 de entrada")
    void moedaInvalidaFalhaAlto() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Corrente", 0, false);
        conta.setMoeda("XPTO");
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));

        assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, null, false), "moeda da conta");

        Espaco espacoComMoedaRuim = espaco(ESPACO, "UTC");
        espacoComMoedaRuim.setMoedaPadrao("XPTO");
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espacoComMoedaRuim));

        assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, null, false), "moeda do espaço");
    }

    @Test
    @DisplayName("RN-005/D161 — conta em moeda diferente da do espaço falha alto antes da consulta (nunca 422)")
    void moedaDaContaDiferenteDoEspacoFalhaAlto() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Dolar", 0, false);
        conta.setMoeda("USD");
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, null, false));

        assertTrue(falha.getMessage().contains("USD"), "o contexto do dado corrompido fica no log");
        assertTrue(falha.getMessage().contains("BRL"), "as duas moedas aparecem no contexto");
        verifyNoInteractions(lancamentos);
    }

    @Test
    @DisplayName("RN-014/D161 — conta sem data de saldo inicial falha alto antes de consultar lançamentos")
    void dataSaldoInicialNulaFalhaAlto() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "Corrente", 0, false);
        conta.setDataSaldoInicial(null);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, null, false));

        assertTrue(falha.getMessage().contains("saldo inicial"));
        verifyNoInteractions(lancamentos);
    }

    @Test
    @DisplayName("D161/D165 — estouro aritmético de valor gravado na leitura falha alto (500), nunca 422")
    void estouroDeValorGravadoFalhaAlto() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        ContaFinanceira conta = conta(1L, "No limite", Long.MAX_VALUE, false);
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of(conta));
        SomatorioLancamento receitaPaga = somatorio(TipoLancamento.RECEITA, null, 1);
        when(lancamentos.somarPagosPorTipo(any(), any(), any(), any())).thenReturn(List.of(receitaPaga));
        when(lancamentos.somarPendentesPorTipo(any(), any(), any(), any())).thenReturn(List.of());

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO, LocalDate.of(2026, 12, 31), false));

        assertNull(falha.getCause(),
            "ErroDominio como causa faria o Spring casar o handler de domínio (422) em vez do 500");
        assertEquals(1, falha.getSuppressed().length,
            "o erro original fica no log como suprimido, para o suporte achar o valor gravado");
        assertTrue(falha.getSuppressed()[0] instanceof EstouroAritmeticoException);
        assertTrue(falha.getMessage().contains("Estouro aritmético"),
            "o contexto do dado fora do intervalo vai para o log, não para o cliente");
    }

    @Test
    @DisplayName("RN-010 — espaço sem conta devolve lista vazia e totais zero na moeda do espaço")
    void espacoSemConta() {
        when(espacos.findById(ESPACO)).thenReturn(Optional.of(espaco(ESPACO, "UTC")));
        when(contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(ESPACO)).thenReturn(List.of());

        SaldosDoEspaco saldos = servico().calcular(USUARIO, ESPACO, null, false);

        assertEquals(List.of(), saldos.contas());
        assertEquals(0, saldos.totalRealizado().centavos());
        assertEquals(0, saldos.totalPrevisto().centavos());
    }

    // ---------------------------------------------------------------- apoio

    private static Espaco espaco(long id, String fuso) {
        Espaco espaco = new Espaco();
        espaco.setId(id);
        espaco.setNome("Espaço pessoal");
        espaco.setDonoUsuarioId(USUARIO);
        espaco.setMoedaPadrao("BRL");
        espaco.setFuso(fuso);
        return espaco;
    }

    private static ContaFinanceira conta(long id, String nome, long saldoInicialCentavos, boolean arquivada) {
        ContaFinanceira conta = new ContaFinanceira();
        conta.setId(id);
        conta.setEspacoId(ESPACO);
        conta.setNome(nome);
        conta.setTipo(TipoConta.CORRENTE);
        conta.setSaldoInicialCentavos(saldoInicialCentavos);
        conta.setDataSaldoInicial(LocalDate.of(2026, 1, 1));
        conta.setMoeda("BRL");
        if (arquivada) {
            conta.setArquivadoEm(Instant.parse("2026-11-01T00:00:00Z"));
        }
        return conta;
    }

    private static SomatorioLancamento somatorio(TipoLancamento tipo, DirecaoTransferencia direcao, long total) {
        SomatorioLancamento somatorio = mock(SomatorioLancamento.class);
        when(somatorio.getTipo()).thenReturn(tipo);
        when(somatorio.getDirecao()).thenReturn(direcao);
        when(somatorio.getDirecaoAjuste()).thenReturn(null);
        when(somatorio.getTotal()).thenReturn(total);
        return somatorio;
    }

    private static SomatorioLancamento somatorioAjuste(DirecaoAjuste direcaoAjuste, long total) {
        SomatorioLancamento somatorio = mock(SomatorioLancamento.class);
        when(somatorio.getTipo()).thenReturn(TipoLancamento.AJUSTE);
        when(somatorio.getDirecao()).thenReturn(null);
        when(somatorio.getDirecaoAjuste()).thenReturn(direcaoAjuste);
        when(somatorio.getTotal()).thenReturn(total);
        return somatorio;
    }
}
