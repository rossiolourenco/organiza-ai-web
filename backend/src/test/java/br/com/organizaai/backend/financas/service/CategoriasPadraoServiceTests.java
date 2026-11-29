package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * F1-T02/RF-021 — semeadura do conjunto padrão sem banco.
 *
 * <p>Cobre as garantias que o teste HTTP não alcança: (a) a guarda por contagem não grava nada num espaço já
 * populado; (b) as 36 categorias entram em lote com um único {@code flush}; (c) se o guard for vencido por um
 * chamador futuro, a violação de unicidade de nome é tratada como "já semeado" (no-op); (d) outras violações
 * (FK, unicidade que não é a de nome) sobem — a semeadura não mascara erro.</p>
 */
class CategoriasPadraoServiceTests {

    private final CategoriaFinanceiraRepository repositorio = mock(CategoriaFinanceiraRepository.class);
    private final CategoriasPadraoService servico = new CategoriasPadraoService(repositorio);

    private void prepararEspacoVazio() {
        AtomicLong ids = new AtomicLong();
        when(repositorio.countByEspacoId(7L)).thenReturn(0L);
        doAnswer(invocacao -> {
            CategoriaFinanceira categoria = invocacao.getArgument(0);
            categoria.setId(ids.incrementAndGet());
            return categoria;
        }).when(repositorio).save(any(CategoriaFinanceira.class));
    }

    @Test
    @DisplayName("RF-021 — espaço já populado não recebe semeadura (guarda por contagem)")
    void guardaPorContagemNaoGrava() {
        when(repositorio.countByEspacoId(7L)).thenReturn(3L);

        servico.criarParaEspaco(7L);

        verify(repositorio, never()).save(any());
        verify(repositorio, never()).flush();
    }

    @Test
    @DisplayName("RF-021 — 36 categorias salvas em lote com um único flush")
    void semeaEmLoteComUmFlush() {
        prepararEspacoVazio();

        servico.criarParaEspaco(7L);

        verify(repositorio, times((int) CategoriasPadrao.total())).save(any(CategoriaFinanceira.class));
        verify(repositorio, times(1)).flush();
    }

    @Test
    @DisplayName("A4 — unicidade de nome vencida por outro chamador é 'já semeado' (no-op)")
    void unicidadeDeNomeViraNoOp() {
        prepararEspacoVazio();
        doThrow(new DataIntegrityViolationException("duplicada",
            new SQLException("duplicate key value violates unique constraint "
                + "\"uk_categorias_financeiras_nome\"", "23505")))
            .when(repositorio).flush();

        assertDoesNotThrow(() -> servico.criarParaEspaco(7L));
    }

    @Test
    @DisplayName("A4 — chave estrangeira na semeadura NÃO vira no-op (erro de verdade sobe)")
    void chaveEstrangeiraSobe() {
        prepararEspacoVazio();
        doThrow(new DataIntegrityViolationException("fk",
            new SQLException("violates foreign key constraint \"fk_categorias_financeiras_espaco_fkey\"",
                "23503")))
            .when(repositorio).flush();

        assertThrows(DataIntegrityViolationException.class, () -> servico.criarParaEspaco(7L));
    }

    @Test
    @DisplayName("A4 — unicidade que não é a de nome (ex.: destino da FK composta) sobe")
    void outraUnicidadeSobe() {
        prepararEspacoVazio();
        doThrow(new DataIntegrityViolationException("unica",
            new SQLException("duplicate key value violates unique constraint "
                + "\"uk_categorias_financeiras_espaco_id\"", "23505")))
            .when(repositorio).flush();

        assertThrows(DataIntegrityViolationException.class, () -> servico.criarParaEspaco(7L));
    }
}
