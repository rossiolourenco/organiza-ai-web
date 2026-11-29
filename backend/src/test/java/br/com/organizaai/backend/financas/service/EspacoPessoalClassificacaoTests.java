package br.com.organizaai.backend.financas.service;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T05 — classificação da falha de integridade na criação do espaço pessoal (RC-03).
 *
 * <p>Só a violação de {@code uk_espacos_dono_usuario} é corrida esperada; FK, CHECK, NOT NULL e a PK de
 * {@code espacos}/{@code espaco_membros} precisam ser relançadas em vez de virarem "espaço criado".</p>
 */
class EspacoPessoalClassificacaoTests {

    private static SQLException sql(String sqlState) {
        return new SQLException("falha de integridade", sqlState);
    }

    private static ConstraintViolationException hibernate(String sqlState, String constraintName) {
        return new ConstraintViolationException("violação de constraint", sql(sqlState), constraintName);
    }

    @Test
    @DisplayName("RC-03 — 23505 com a evidência da constraint (nome ou coluna) é a corrida de criação")
    void unicidadeDoEspacoEhCorrida() {
        assertTrue(EspacoPessoalService.corridaDeCriacao(new DataIntegrityViolationException(
            "unicidade", new SQLException(
                "Unique index or primary key violation: uk_espacos_dono_usuario ON espacos(dono_usuario_id)",
                "23505"))));
    }

    @Test
    @DisplayName("RC-03 — 23505 de constraint desconhecida não é corrida (relança, fail closed)")
    void unicidadeDeConstraintDesconhecidaNaoEhCorrida() {
        assertFalse(EspacoPessoalService.corridaDeCriacao(
            new DataIntegrityViolationException("unicidade", sql("23505"))));
        assertFalse(EspacoPessoalService.corridaDeCriacao(new DataIntegrityViolationException(
            "unicidade", new SQLException("duplicate key value violates unique constraint \"outra_chave\"",
                "23505"))));
    }

    @Test
    @DisplayName("RC-03 — a constraint nomeada uk_espacos_dono_usuario é reconhecida")
    void nomeDaRestricaoEhCorrida() {
        assertTrue(EspacoPessoalService.corridaDeCriacao(new DataIntegrityViolationException(
            "violação", hibernate("23505", "uk_espacos_dono_usuario"))));
    }

    @Test
    @DisplayName("RC-03 — unicidade de outra constraint (PK de espaco_membros) não é corrida")
    void unicidadeDeOutraConstraintNaoEhCorrida() {
        assertFalse(EspacoPessoalService.corridaDeCriacao(new DataIntegrityViolationException(
            "violação", hibernate("23505", "pk_espaco_membros"))));
    }

    @Test
    @DisplayName("RC-03 — FK, CHECK, NOT NULL e falha sem SQLState não são corrida")
    void outrasViolacoesNaoSaoCorrida() {
        assertFalse(EspacoPessoalService.corridaDeCriacao(
            new DataIntegrityViolationException("fk", sql("23503"))));
        assertFalse(EspacoPessoalService.corridaDeCriacao(
            new DataIntegrityViolationException("check", sql("23514"))));
        assertFalse(EspacoPessoalService.corridaDeCriacao(
            new DataIntegrityViolationException("nulo", sql("23502"))));
        assertFalse(EspacoPessoalService.corridaDeCriacao(
            new DataIntegrityViolationException("sem sqlstate")));
    }
}
