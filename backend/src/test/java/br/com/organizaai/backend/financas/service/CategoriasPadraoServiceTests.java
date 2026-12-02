package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;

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
 * populado; (b) as 36 categorias entram com um único {@code flush} explícito; (c) qualquer violação de
 * integridade — inclusive duplicidade de nome — <b>propaga</b> (fail closed), sem virar "já semeado". O mock
 * lança no {@code save}, que é o caminho real com {@code IDENTITY} (o INSERT acontece na hora, não no flush).</p>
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

    private static DataIntegrityViolationException violacao(String mensagem, String sqlState) {
        return new DataIntegrityViolationException(mensagem, new SQLException(mensagem, sqlState));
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
    @DisplayName("A4 — duplicidade de nome na semeadura propaga (fail closed, sem no-op)")
    void duplicidadeDeNomePropaga() {
        prepararEspacoVazio();
        doThrow(violacao("duplicate key value violates unique constraint "
            + "\"uk_categorias_financeiras_nome\"", "23505"))
            .when(repositorio).save(any(CategoriaFinanceira.class));

        assertThrows(DataIntegrityViolationException.class, () -> servico.criarParaEspaco(7L));
    }

    @Test
    @DisplayName("A4 — chave estrangeira na semeadura propaga (erro de verdade sobe)")
    void chaveEstrangeiraPropaga() {
        prepararEspacoVazio();
        doThrow(violacao("violates foreign key constraint \"fk_categorias_financeiras_espaco_fkey\"", "23503"))
            .when(repositorio).save(any(CategoriaFinanceira.class));

        assertThrows(DataIntegrityViolationException.class, () -> servico.criarParaEspaco(7L));
    }

    @Test
    @DisplayName("A4 — unicidade que não é a de nome (ex.: destino da FK composta) propaga")
    void outraUnicidadePropaga() {
        prepararEspacoVazio();
        doThrow(violacao("duplicate key value violates unique constraint "
            + "\"uk_categorias_financeiras_espaco_id\"", "23505"))
            .when(repositorio).save(any(CategoriaFinanceira.class));

        assertThrows(DataIntegrityViolationException.class, () -> servico.criarParaEspaco(7L));
    }
}
