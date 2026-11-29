package br.com.organizaai.backend.financas.service;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02 — classificação das violações de integridade sem depender de substring genérica.
 *
 * <p>Antes, qualquer mensagem contendo {@code categoria_pai_id} ou {@code fk_} virava "chave estrangeira" e
 * {@code uk_categorias_financeiras} em texto virava "duplicada". Agora a classificação exige o SQLState certo
 * ({@code 23503}/{@code 23505}) <b>e</b> o nome da restrição ({@code *_fkey} ou os nomes exatos de unicidade de
 * nome), como o PostgreSQL e o H2 reportam. Um erro parecido com outro nome sobe — nunca vira 404/409 por
 * engano.</p>
 */
class CategoriaFinanceiraDeteccaoTests {

    static DataIntegrityViolationException falha(String mensagem, String sqlState) {
        return new DataIntegrityViolationException(mensagem, new SQLException(mensagem, sqlState));
    }

    @Test
    @DisplayName("23505 + uk_categorias_financeiras_nome/raiz é duplicidade (H2 e PostgreSQL)")
    void unicidadeDeNomeEhDuplicidade() {
        assertTrue(CategoriaFinanceiraService.duplicadaPorNome(falha(
            "Unique index or primary key violation: \"PUBLIC.UK_CATEGORIAS_FINANCEIRAS_NOME_INDEX_8 ON "
                + "PUBLIC.CATEGORIAS_FINANCEIRAS(ESPACO_ID, CATEGORIA_PAI_ID, NOME, NATUREZA)\"", "23505")));
        assertTrue(CategoriaFinanceiraService.duplicadaPorNome(falha(
            "ERROR: duplicate key value violates unique constraint \"uk_categorias_financeiras_raiz\"", "23505")));
        assertTrue(CategoriaFinanceiraService.duplicadaPorNome(new DataIntegrityViolationException(
            "constraint violation",
            new ConstraintViolationException("constraint violation",
                new SQLException("constraint violation", "23505"), "uk_categorias_financeiras_nome"))));
    }

    @Test
    @DisplayName("23505 de outra restrição (ou texto parecido sem o nome) NÃO é duplicidade")
    void outraUnicidadeNaoEhDuplicidade() {
        assertFalse(CategoriaFinanceiraService.duplicadaPorNome(falha(
            "duplicate key value violates unique constraint \"uk_categorias_financeiras_espaco_id\"", "23505")),
            "o único (espaco_id, id) da FK composta não é nome duplicado");
        assertFalse(CategoriaFinanceiraService.duplicadaPorNome(falha(
            "erro genérico citando categoria_pai_id e uk_categorias_financeiras sem nome de constraint", "23505")),
            "texto não é prova; exige o nome da restrição");
        assertFalse(CategoriaFinanceiraService.duplicadaPorNome(falha(
            "duplicate key value violates unique constraint \"uk_categorias_financeiras_nome\"", null)),
            "sem SQLState 23505 não é unicidade");
    }

    @Test
    @DisplayName("23503 + constraint *_fkey é chave estrangeira")
    void chaveEstrangeiraExigeNomeFkey() {
        assertTrue(CategoriaFinanceiraService.chaveEstrangeira(falha(
            "ERROR: insert or update on table \"categorias_financeiras\" violates foreign key constraint "
                + "\"fk_categorias_financeiras_pai_espaco_fkey\"", "23503")));
        assertTrue(CategoriaFinanceiraService.chaveEstrangeira(new DataIntegrityViolationException(
            "constraint violation",
            new ConstraintViolationException("constraint violation",
                new SQLException("constraint violation", "23503"),
                "fk_categorias_financeiras_espaco_fkey"))));
    }

    @Test
    @DisplayName("23503 sem nome *_fkey (ou texto parecido) NÃO é chave estrangeira")
    void outraViolacaoNaoEhChaveEstrangeira() {
        assertFalse(CategoriaFinanceiraService.chaveEstrangeira(falha(
            "erro citando categoria_pai_id e fk_ sem o nome da constraint", "23503")),
            "substring genérica não basta");
        assertFalse(CategoriaFinanceiraService.chaveEstrangeira(falha(
            "violates foreign key constraint \"outra_constraint\"", "23503")),
            "nome sem o sufixo _fkey não é reconhecido");
        assertFalse(CategoriaFinanceiraService.chaveEstrangeira(falha(
            "violates foreign key constraint \"fk_categorias_financeiras_pai_fkey\"", "23505")),
            "SQLState errado não é chave estrangeira");
        assertFalse(CategoriaFinanceiraService.chaveEstrangeira(falha(
            "violates foreign key constraint \"fk_categorias_financeiras_pai_fkey\"", null)));
    }
}
