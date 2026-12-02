package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T04 — paridade de tipos de {@code lancamentos} depois da V012 sem Docker (mesmo padrão dos mapeamentos de
 * contas/categorias/lançamentos):
 *
 * <ol>
 *   <li><b>Mapeamento:</b> o metamodelo do Hibernate expõe o tipo JDBC esperado pelo {@code ddl-auto=validate} —
 *       trocar o tipo de {@code grupo_transferencia_id} (UUID) ou de {@code direcao_transferencia} (VARCHAR)
 *       reprova aqui (no PostgreSQL seria {@code wrong column type}).</li>
 *   <li><b>DDL:</b> a V012 declara as colunas, amplia o CHECK do tipo e adiciona as constraints/índice único do
 *       par. As constraints não são criadas pelo Hibernate no H2 (ele só espelha os CHECKs); o comportamento real
 *       é provado no PostgreSQL.</li>
 * </ol>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class TransferenciasMapeamentoTests {

    @Autowired
    SessionFactory sessionFactory;

    @Test
    @DisplayName("RC-01 — lancamentos expõe UUID em grupo_transferencia_id e VARCHAR em direcao_transferencia")
    void tiposDoParNoMapeamento() {
        var lancamento = LancamentosFinanceirosMapeamentoTests.lancamento(sessionFactory);

        assertEquals(Types.OTHER,
            LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "grupoTransferenciaId"),
            "grupo_transferencia_id é UUID");
        assertEquals(Types.VARCHAR,
            LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "direcaoTransferencia"),
            "direcao_transferencia é VARCHAR(7)");
        assertEquals(Types.VARCHAR,
            LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "tipo"),
            "tipo continua VARCHAR(20)");
        // A entidade precisa continuar mapeando os campos da V011 sem regressão.
        assertEquals(Types.BIGINT, LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "valorCentavos"));
        assertEquals(Types.CHAR, LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "moeda"));
        assertEquals(Types.INTEGER, LancamentosFinanceirosMapeamentoTests.tipoJdbc(lancamento, "versao"));
    }

    @Test
    @DisplayName("RC-01/RC-02 — a V012 declara as colunas, o CHECK do tipo, as constraints e o índice único do par")
    void ddlDaV012DeclaraOPar() throws IOException {
        org.hibernate.metamodel.mapping.EntityMappingType lancamento =
            LancamentosFinanceirosMapeamentoTests.lancamento(sessionFactory);
        assertTrue(lancamento.findAttributeMapping("grupoTransferenciaId") != null);
        assertTrue(lancamento.findAttributeMapping("direcaoTransferencia") != null);

        String ddl = TransferenciasBaseTests.sql();

        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ADD COLUMN IF NOT EXISTS GRUPO_TRANSFERENCIA_ID UUID"));
        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ADD COLUMN IF NOT EXISTS DIRECAO_TRANSFERENCIA"
            + " VARCHAR(7)"));
        assertTrue(ddl.contains("DROP CONSTRAINT IF EXISTS CK_LANCAMENTOS_TIPO"));
        assertTrue(ddl.contains("CHECK (TIPO IN ('RECEITA', 'DESPESA', 'TRANSFERENCIA'))"),
            "o CHECK do tipo é ampliado para TRANSFERENCIA");
        assertTrue(ddl.contains("CK_LANCAMENTOS_TRANSFERENCIA_OBRIGATORIA"));
        assertTrue(ddl.contains("GRUPO_TRANSFERENCIA_ID IS NOT NULL"));
        assertTrue(ddl.contains("DIRECAO_TRANSFERENCIA IS NOT NULL"));
        assertTrue(ddl.contains("CATEGORIA_ID IS NULL"), "transferência sem categoria (RN-022)");
        assertTrue(ddl.contains("CK_LANCAMENTOS_TRANSFERENCIA_EXCLUSIVA"));
        assertTrue(ddl.contains("CK_LANCAMENTOS_DIRECAO_TRANSFERENCIA"));
        assertTrue(ddl.contains("DIRECAO_TRANSFERENCIA IN ('SAIDA', 'ENTRADA')"));
        assertTrue(ddl.contains("CREATE UNIQUE INDEX IF NOT EXISTS UK_LANCAMENTOS_TRANSFERENCIA_PERNA"));
        assertTrue(ddl.contains("(ESPACO_ID, GRUPO_TRANSFERENCIA_ID, DIRECAO_TRANSFERENCIA)"));
        assertTrue(ddl.contains("WHERE GRUPO_TRANSFERENCIA_ID IS NOT NULL"));
        assertFalse(ddl.contains("CREATE TABLE"), "a V012 não cria tabela");
        assertFalse(ddl.contains("CREATE POLICY"), "as 4 políticas da V011 filtram a linha inteira");
        assertFalse(ddl.contains("BYPASSRLS"));
        assertFalse(ddl.contains("GRANT "), "o GRANT de tabela da V011 cobre as colunas novas");
    }
}
