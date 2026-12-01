package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.EstouroAritmeticoException;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.model.TipoConta;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioCategoria;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioTipo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * F1-T08 — unidade do serviço de resumo: duas chamadas ao cálculo de saldos (hoje e fim do mês), separação
 * ativa/arquivada (RN-015), fluxos do mês, categorias pela raiz, próximas contas e falha alta em dado
 * incoerente.
 *
 * <p>O banco real fica em {@code ResumoFinanceiroApiTests} (H2) e no PostgreSQL; aqui os colaboradores são
 * mocks para provar a fiação, o custo (quantas chamadas/consultas) e o mês civil.</p>
 */
class ResumoFinanceiroServiceTests {

    private static final long USUARIO = 1L;
    private static final long ESPACO = 10L;
    private static final Moeda BRL = Moeda.BRL;

    private final SaldoFinanceiroService saldos = mock(SaldoFinanceiroService.class);
    private final LancamentoFinanceiroRepository lancamentos = mock(LancamentoFinanceiroRepository.class);
    private final ContaFinanceiraRepository contas = mock(ContaFinanceiraRepository.class);
    private final CategoriaFinanceiraRepository categorias = mock(CategoriaFinanceiraRepository.class);
    private final ContextoEspacoRls contexto = new ContextoEspacoRls(null) {
        @Override
        public void definirUsuario(Long usuarioId) {
        }

        @Override
        public void definirEspaco(Long espacoId) {
        }
    };

    @BeforeEach
    void contasVaziasPorPadrao() {
        // Cada cenário diz quais contas o repositório devolve; o padrão é o espaço vazio.
        when(contas.findByEspacoIdOrderByNomeAsc(ESPACO)).thenReturn(List.of());
    }

    private ResumoFinanceiroService servico() {
        return new ResumoFinanceiroService(saldos, lancamentos, contas, categorias, contexto);
    }

    private static ContaFinanceira conta(long id, String nome, boolean arquivada) {
        ContaFinanceira conta = new ContaFinanceira();
        conta.setId(id);
        conta.setEspacoId(ESPACO);
        conta.setNome(nome);
        conta.setTipo(TipoConta.CORRENTE);
        conta.setMoeda("BRL");
        conta.setDataSaldoInicial(LocalDate.of(2026, 1, 1));
        conta.setArquivadoEm(arquivada ? Instant.parse("2026-11-01T12:00:00Z") : null);
        return conta;
    }

    private static CategoriaFinanceira categoria(long id, String nome, Long pai) {
        CategoriaFinanceira categoria = new CategoriaFinanceira();
        categoria.setId(id);
        categoria.setEspacoId(ESPACO);
        categoria.setNome(nome);
        categoria.setNatureza(NaturezaCategoria.DESPESA);
        categoria.setCategoriaPaiId(pai);
        categoria.setCor("#123456");
        return categoria;
    }

    private static SaldosDoEspaco.SaldoDeConta saldo(ContaFinanceira conta, long realizado, long previsto) {
        return new SaldosDoEspaco.SaldoDeConta(conta, Dinheiro.de(realizado, BRL), Dinheiro.de(previsto, BRL));
    }

    private static SomatorioTipo somatorioTipo(TipoLancamento tipo, Long total) {
        return new SomatorioTipo() {
            @Override
            public TipoLancamento getTipo() {
                return tipo;
            }

            @Override
            public Long getTotal() {
                return total;
            }
        };
    }

    private static SomatorioCategoria somatorioCategoria(Long categoriaId, Long total) {
        return new SomatorioCategoria() {
            @Override
            public Long getCategoriaId() {
                return categoriaId;
            }

            @Override
            public Long getTotal() {
                return total;
            }
        };
    }

    private static LancamentoFinanceiro lancamento(long id, TipoLancamento tipo, String descricao, long valor,
                                                   long contaId, long categoriaId, LocalDate data, String moeda) {
        LancamentoFinanceiro lancamento = new LancamentoFinanceiro();
        lancamento.setId(id);
        lancamento.setEspacoId(ESPACO);
        lancamento.setTipo(tipo);
        lancamento.setDescricao(descricao);
        lancamento.setValorCentavos(valor);
        lancamento.setContaId(contaId);
        lancamento.setCategoriaId(categoriaId);
        lancamento.setData(data);
        lancamento.setMoeda(moeda);
        return lancamento;
    }

    @Test
    @DisplayName("RF-060/RN-015 — ativas no total, arquivadas no bloco separado, previsto só das ativas e duas chamadas de saldo")
    void resumoCompleto() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        LocalDate fim = LocalDate.of(2026, 11, 30);
        ContaFinanceira corrente = conta(1L, "Corrente", false);
        ContaFinanceira antiga = conta(2L, "Antiga", true);
        ContaFinanceira poupanca = conta(3L, "Poupanca", false);
        SaldosDoEspaco hojeSaldos = new SaldosDoEspaco(hoje, hoje, BRL,
            List.of(saldo(corrente, 120000, 90000), saldo(antiga, 21000, 21000),
                saldo(poupanca, 5000, 4000)),
            Dinheiro.de(146000, BRL), Dinheiro.de(115000, BRL));
        SaldosDoEspaco fimSaldos = new SaldosDoEspaco(hoje, fim, BRL,
            List.of(saldo(corrente, 130000, 115000), saldo(antiga, 21000, 21000),
                saldo(poupanca, 5000, 3000)),
            Dinheiro.de(156000, BRL), Dinheiro.de(139000, BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(hojeSaldos);
        when(saldos.calcular(USUARIO, ESPACO, fim, true)).thenReturn(fimSaldos);

        when(lancamentos.somarPorTipoNoPeriodo(ESPACO, LocalDate.of(2026, 11, 1), fim,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA)))
            .thenReturn(List.of(somatorioTipo(TipoLancamento.RECEITA, 30000L),
                somatorioTipo(TipoLancamento.DESPESA, 15000L)));
        when(contas.findByEspacoIdOrderByNomeAsc(ESPACO)).thenReturn(List.of(corrente, antiga, poupanca));
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of(
            categoria(7L, "Moradia", null), categoria(8L, "Aluguel", 7L), categoria(9L, "Alimentação", null)));
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(ESPACO, LocalDate.of(2026, 11, 1), fim,
            TipoLancamento.DESPESA))
            .thenReturn(List.of(somatorioCategoria(8L, 10000L), somatorioCategoria(9L, 5000L)));
        when(lancamentos.proximasPendentes(ESPACO, hoje,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA), PageRequest.of(0, 10)))
            .thenReturn(List.of(lancamento(91L, TipoLancamento.DESPESA, "Aluguel", 5000, 1L, 8L,
                LocalDate.of(2026, 11, 30), "BRL")));

        ResumoDoEspaco resumo = servico().calcular(USUARIO, ESPACO);

        assertEquals(hoje, resumo.hoje());
        assertEquals(LocalDate.of(2026, 11, 1), resumo.mesInicio());
        assertEquals(fim, resumo.mesFim());
        assertEquals(BRL, resumo.moeda());
        assertEquals(125000, resumo.saldoTotal().centavos(),
            "120000 da Corrente + 5000 da Poupanca, das contas e não do total do mock (146000)");
        assertEquals(21000, resumo.saldoArquivadas().centavos(), "arquivada fora do total (RN-015)");
        assertEquals(118000, resumo.saldoPrevistoFimMes().centavos(),
            "previsto do fim do mês só das ativas: 115000 + 3000");
        assertEquals(30000, resumo.receitasMes().centavos());
        assertEquals(15000, resumo.despesasMes().centavos());
        assertEquals(15000, resumo.resultadoMes().centavos());
        assertEquals(2, resumo.despesasPorCategoria().size());
        assertEquals(7L, resumo.despesasPorCategoria().getFirst().categoriaId());
        assertEquals(10000, resumo.despesasPorCategoria().getFirst().total().centavos());
        assertEquals(5000, resumo.despesasPorCategoria().get(1).total().centavos());
        assertEquals(1, resumo.proximasContas().size());
        ResumoDoEspaco.ProximaConta proxima = resumo.proximasContas().getFirst();
        assertEquals(91L, proxima.id());
        assertEquals(TipoLancamento.DESPESA, proxima.tipo());
        assertEquals("Aluguel", proxima.descricao());
        assertEquals(5000, proxima.valorCentavos());
        assertEquals("Corrente", proxima.contaNome());
        assertEquals("Aluguel", proxima.categoriaNome());

        verify(saldos).calcular(USUARIO, ESPACO, null, true);
        verify(saldos).calcular(USUARIO, ESPACO, fim, true);
        verify(lancamentos).somarPorTipoNoPeriodo(ESPACO, LocalDate.of(2026, 11, 1), fim,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA));
        verify(lancamentos).somarDespesasPorCategoriaNoPeriodo(ESPACO, LocalDate.of(2026, 11, 1), fim,
            TipoLancamento.DESPESA);
        verify(lancamentos).proximasPendentes(ESPACO, hoje,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA), PageRequest.of(0, 10));
        verify(contas).findByEspacoIdOrderByNomeAsc(ESPACO);
        verify(categorias).findByEspacoId(ESPACO);
        InOrder depoisDosLancamentos = inOrder(lancamentos, categorias, contas);
        depoisDosLancamentos.verify(lancamentos).somarPorTipoNoPeriodo(ESPACO,
            LocalDate.of(2026, 11, 1), fim, List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA));
        depoisDosLancamentos.verify(lancamentos).somarDespesasPorCategoriaNoPeriodo(ESPACO,
            LocalDate.of(2026, 11, 1), fim, TipoLancamento.DESPESA);
        depoisDosLancamentos.verify(lancamentos).proximasPendentes(ESPACO, hoje,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA), PageRequest.of(0, 10));
        depoisDosLancamentos.verify(categorias).findByEspacoId(ESPACO);
        depoisDosLancamentos.verify(contas).findByEspacoIdOrderByNomeAsc(ESPACO);
    }

    @Test
    @DisplayName("CA-performance — no último dia do mês o cálculo de saldo é reaproveitado (uma chamada)")
    void ultimoDiaDoMesReaproveitaOSaldo() {
        LocalDate hoje = LocalDate.of(2026, 11, 30);
        ContaFinanceira corrente = conta(1L, "Corrente", false);
        SaldosDoEspaco saldosHoje = new SaldosDoEspaco(hoje, hoje, BRL,
            List.of(saldo(corrente, 120000, 115000)), Dinheiro.de(120000, BRL), Dinheiro.de(115000, BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(saldosHoje);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of());
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of());

        ResumoDoEspaco resumo = servico().calcular(USUARIO, ESPACO);

        assertEquals(120000, resumo.saldoTotal().centavos());
        assertEquals(115000, resumo.saldoPrevistoFimMes().centavos(),
            "previsto do próprio último dia vem da mesma chamada");
        verify(saldos, times(1)).calcular(USUARIO, ESPACO, null, true);
        verify(saldos, never()).calcular(USUARIO, ESPACO, hoje, true);
    }

    @Test
    @DisplayName("CA1/RN-080 — espaço vazio: datas do servidor, moeda do espaço e tudo zero")
    void espacoVazio() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        SaldosDoEspaco vazio = new SaldosDoEspaco(hoje, hoje, BRL, List.of(),
            Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(vazio);
        when(saldos.calcular(USUARIO, ESPACO, LocalDate.of(2026, 11, 30), true)).thenReturn(vazio);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of());
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of());

        ResumoDoEspaco resumo = servico().calcular(USUARIO, ESPACO);

        assertEquals(LocalDate.of(2026, 11, 1), resumo.mesInicio());
        assertEquals(LocalDate.of(2026, 11, 30), resumo.mesFim());
        assertEquals(0, resumo.saldoTotal().centavos());
        assertEquals(0, resumo.saldoArquivadas().centavos());
        assertEquals(0, resumo.saldoPrevistoFimMes().centavos());
        assertEquals(0, resumo.receitasMes().centavos());
        assertEquals(0, resumo.despesasMes().centavos());
        assertEquals(0, resumo.resultadoMes().centavos());
        assertTrue(resumo.despesasPorCategoria().isEmpty());
        assertTrue(resumo.proximasContas().isEmpty());
    }

    @Test
    @DisplayName("CA-limite — 29/02/2028 é o fim do mês bissexto e o saldo do dia é reaproveitado")
    void fevereiroBissexto() {
        LocalDate hoje = LocalDate.of(2028, 2, 29);
        SaldosDoEspaco vazio = new SaldosDoEspaco(hoje, hoje, BRL, List.of(),
            Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(vazio);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of());
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of());

        ResumoDoEspaco resumo = servico().calcular(USUARIO, ESPACO);

        assertEquals(LocalDate.of(2028, 2, 1), resumo.mesInicio());
        assertEquals(LocalDate.of(2028, 2, 29), resumo.mesFim());
        verify(saldos, times(1)).calcular(USUARIO, ESPACO, null, true);
    }

    @Test
    @DisplayName("D165 — estouro ao somar o saldo das contas vira 500 e preserva o estouro suprimido")
    void estouroDeSaldoViraFalhaAlta() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        ContaFinanceira a = conta(1L, "A", false);
        ContaFinanceira b = conta(2L, "B", false);
        SaldosDoEspaco hojeSaldos = new SaldosDoEspaco(hoje, hoje, BRL,
            List.of(saldo(a, Long.MAX_VALUE, 0), saldo(b, 1, 0)), Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(hojeSaldos);

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> servico().calcular(USUARIO, ESPACO));

        assertTrue(falha.getSuppressed().length == 1);
        assertInstanceOf(EstouroAritmeticoException.class, falha.getSuppressed()[0]);
    }

    @Test
    @DisplayName("RNF — categoria fora da árvore e agregado sem total falham alto, nunca somam errado")
    void dadoIncoerenteFalhaAlto() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        SaldosDoEspaco vazio = new SaldosDoEspaco(hoje, hoje, BRL, List.of(),
            Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(vazio);
        when(saldos.calcular(USUARIO, ESPACO, LocalDate.of(2026, 11, 30), true)).thenReturn(vazio);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of(categoria(7L, "Moradia", null)));
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of(somatorioCategoria(99L, 100L)));
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> servico().calcular(USUARIO, ESPACO));

        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of(somatorioTipo(TipoLancamento.RECEITA, null)));
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> servico().calcular(USUARIO, ESPACO));
    }

    @Test
    @DisplayName("RNF — próxima conta apontando para conta/categoria ausente ou moeda divergente falha alto")
    void proximaContaIncoerenteFalhaAlto() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        ContaFinanceira conta = conta(1L, "Corrente", false);
        SaldosDoEspaco saldosHoje = new SaldosDoEspaco(hoje, hoje, BRL,
            List.of(saldo(conta, 0, 0)), Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(saldosHoje);
        when(saldos.calcular(USUARIO, ESPACO, LocalDate.of(2026, 11, 30), true)).thenReturn(saldosHoje);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of(categoria(7L, "Moradia", null)));
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of(
            lancamento(91L, TipoLancamento.DESPESA, "Aluguel", 5000, 99L, 7L,
                LocalDate.of(2026, 11, 30), "BRL")));

        assertThrows(IllegalStateException.class, () -> servico().calcular(USUARIO, ESPACO));
    }

    @Test
    @DisplayName("Corrida benigna — conta/categoria criadas depois dos saldos resolvem nas próximas contas")
    void proximaContaCriadaDepoisDosSaldosResolveNome() {
        LocalDate hoje = LocalDate.of(2026, 11, 29);
        LocalDate fim = LocalDate.of(2026, 11, 30);
        ContaFinanceira corrente = conta(1L, "Corrente", false);
        ContaFinanceira nova = conta(2L, "Conta nova", false);
        SaldosDoEspaco hojeSaldos = new SaldosDoEspaco(hoje, hoje, BRL,
            List.of(saldo(corrente, 0, 0)), Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        SaldosDoEspaco fimSaldos = new SaldosDoEspaco(hoje, fim, BRL,
            List.of(saldo(corrente, 0, 0)), Dinheiro.zero(BRL), Dinheiro.zero(BRL));
        when(saldos.calcular(USUARIO, ESPACO, null, true)).thenReturn(hojeSaldos);
        when(saldos.calcular(USUARIO, ESPACO, fim, true)).thenReturn(fimSaldos);
        when(lancamentos.somarPorTipoNoPeriodo(any(), any(), any(), any())).thenReturn(List.of());
        when(lancamentos.somarDespesasPorCategoriaNoPeriodo(any(), any(), any(), any()))
            .thenReturn(List.of());
        when(lancamentos.proximasPendentes(any(), any(), any(), any())).thenReturn(List.of(
            lancamento(92L, TipoLancamento.DESPESA, "Aluguel novo", 1500, 2L, 7L,
                LocalDate.of(2026, 11, 30), "BRL")));
        // O lançamento veio de outra requisição: a conta 2 e a categoria 7 não estavam no cálculo de
        // saldos inicial, mas já existem (FK RESTRICT) quando os mapas são lidos depois das consultas.
        when(categorias.findByEspacoId(ESPACO)).thenReturn(List.of(categoria(7L, "Moradia", null)));
        when(contas.findByEspacoIdOrderByNomeAsc(ESPACO)).thenReturn(List.of(corrente, nova));

        ResumoDoEspaco resumo = servico().calcular(USUARIO, ESPACO);

        assertEquals(0, resumo.saldoTotal().centavos(),
            "a conta nova não estava no cálculo de saldos e não entra no total");
        assertEquals(1, resumo.proximasContas().size());
        ResumoDoEspaco.ProximaConta proxima = resumo.proximasContas().getFirst();
        assertEquals(92L, proxima.id());
        assertEquals("Conta nova", proxima.contaNome(), "conta criada depois do cálculo de saldos");
        assertEquals("Moradia", proxima.categoriaNome(), "categoria criada depois do cálculo de saldos");

        InOrder ordem = inOrder(lancamentos, categorias, contas);
        ordem.verify(lancamentos).proximasPendentes(ESPACO, hoje,
            List.of(TipoLancamento.RECEITA, TipoLancamento.DESPESA), PageRequest.of(0, 10));
        ordem.verify(categorias).findByEspacoId(ESPACO);
        ordem.verify(contas).findByEspacoIdOrderByNomeAsc(ESPACO);
    }
}
