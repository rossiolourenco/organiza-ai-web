package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.mapping.AttributeMapping;
import org.hibernate.metamodel.mapping.EntityMappingType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03 — paridade de tipos de {@code lancamentos} sem Docker, nos dois lados (padrão dos mapeamentos de
 * contas/categorias):
 *
 * <ol>
 *   <li><b>Mapeamento:</b> o metamodelo do Hibernate expõe o tipo JDBC que o {@code ddl-auto=validate} espera —
 *       trocar um tipo reprova aqui (no PostgreSQL seria {@code wrong column type}).</li>
 *   <li><b>DDL:</b> a V011 declara os mesmos tipos, os CHECKs e as FKs compostas do modelo (espaço em cascata,
 *       conta/categoria do mesmo espaço {@code RESTRICT}); mudar só um dos lados reprova. O DDL é lido sem
 *       comentários (helper de {@code LancamentosBaseTests}). As FKs compostas não são criadas pelo Hibernate no
 *       H2 (limitação conhecida); o CHECK é espelhado no mapeamento e o comportamento real é provado no
 *       PostgreSQL.</li>
 * </ol>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class LancamentosFinanceirosMapeamentoTests {

    @Autowired
    SessionFactory sessionFactory;

    static int tipoJdbc(EntityMappingType entidade, String atributo) {
        AttributeMapping mapeamento = entidade.findAttributeMapping(atributo);
        assertNotNull(mapeamento, "atributo ausente no mapeamento: " + atributo);
        return mapeamento.getJdbcMapping(0).getJdbcType().getJdbcTypeCode();
    }

    static EntityMappingType lancamento(SessionFactory fabrica) {
        return fabrica.unwrap(SessionFactoryImplementor.class)
            .getRuntimeMetamodels().getMappingMetamodel().getEntityDescriptor(LancamentoFinanceiro.class);
    }

    @Test
    @DisplayName("RC-01 — lancamentos expõe BIGINT, VARCHAR, CHAR, DATE, TIMESTAMPTZ e INTEGER no mapeamento")
    void tiposDoModeloPreservadosNoMapeamento() {
        EntityMappingType lancamento = lancamento(sessionFactory);

        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "espacoId"), "espaco_id é BIGINT");
        assertEquals(Types.VARCHAR, tipoJdbc(lancamento, "tipo"), "tipo é VARCHAR(20) com CHECK");
        assertEquals(Types.VARCHAR, tipoJdbc(lancamento, "descricao"));
        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "valorCentavos"), "valor_centavos é BIGINT");
        assertEquals(Types.CHAR, tipoJdbc(lancamento, "moeda"), "moeda é CHAR(3)");
        assertEquals(Types.DATE, tipoJdbc(lancamento, "data"), "data é DATE (sem fuso)");
        assertEquals(Types.DATE, tipoJdbc(lancamento, "pagoEm"), "pago_em é DATE");
        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "contaId"), "conta_id é BIGINT");
        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "categoriaId"), "categoria_id é BIGINT");
        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "criadoPor"));
        assertEquals(Types.BIGINT, tipoJdbc(lancamento, "atualizadoPor"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(lancamento, "criadoEm"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(lancamento, "atualizadoEm"));
        assertEquals(Types.INTEGER, tipoJdbc(lancamento, "versao"), "versao é INTEGER (RN-103)");
    }

    @Test
    @DisplayName("RC-01/RC-02 — a V011 declara os mesmos tipos, CHECKs, FKs compostas e índices do modelo")
    void ddlDaV011DeclaraOsTiposDoModelo() throws IOException {
        String ddl = LancamentosBaseTests.sql();

        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS LANCAMENTOS"), "tabela da V011");
        assertTrue(ddl.contains("ESPACO_ID BIGINT NOT NULL"));
        assertTrue(ddl.contains("TIPO VARCHAR(20) NOT NULL"));
        assertTrue(ddl.contains("DESCRICAO VARCHAR(200) NOT NULL"));
        assertTrue(ddl.contains("VALOR_CENTAVOS BIGINT NOT NULL"));
        assertTrue(ddl.contains("MOEDA CHAR(3) NOT NULL"));
        assertTrue(ddl.contains("DATA DATE NOT NULL"));
        assertTrue(ddl.contains("PAGO_EM DATE"));
        assertTrue(ddl.contains("CONTA_ID BIGINT"));
        assertTrue(ddl.contains("CATEGORIA_ID BIGINT"));
        assertTrue(ddl.contains("OBSERVACAO TEXT"));
        assertTrue(ddl.contains("CRIADO_POR BIGINT"));
        assertTrue(ddl.contains("ATUALIZADO_POR BIGINT"));
        assertTrue(ddl.contains("CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("VERSAO INTEGER NOT NULL DEFAULT 0"));
        assertTrue(ddl.contains("CHECK (TIPO IN ('RECEITA', 'DESPESA'))"), "CHECK do tipo");
        assertTrue(ddl.contains("CHECK (VALOR_CENTAVOS > 0)"), "valor positivo (RN-012)");
        assertTrue(ddl.contains("FK_LANCAMENTOS_ESPACO_FKEY FOREIGN KEY (ESPACO_ID)"
            + " REFERENCES ESPACOS(ID) ON DELETE CASCADE"), "o lançamento sai com o espaço");
        assertTrue(ddl.contains("FK_LANCAMENTOS_CONTA_ESPACO_FKEY FOREIGN KEY (ESPACO_ID, CONTA_ID)"
            + " REFERENCES CONTAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "FK composta exige conta do mesmo espaço e preserva histórico");
        assertTrue(ddl.contains("FK_LANCAMENTOS_CATEGORIA_ESPACO_FKEY FOREIGN KEY (ESPACO_ID, CATEGORIA_ID)"
            + " REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "FK composta exige categoria do mesmo espaço e preserva histórico");
        assertTrue(ddl.contains("UK_CONTAS_FINANCEIRAS_ESPACO_ID UNIQUE (ESPACO_ID, ID)"),
            "destino da FK composta de conta");
        assertTrue(ddl.contains("IDX_LANCAMENTOS_ESPACO_DATA ON LANCAMENTOS(ESPACO_ID, DATA DESC, ID DESC)"),
            "índice da lista começa por espaco_id");
        assertTrue(ddl.contains("IDX_LANCAMENTOS_CONTA_DATA ON LANCAMENTOS(ESPACO_ID, CONTA_ID, DATA)"));
        assertTrue(ddl.contains("IDX_LANCAMENTOS_CATEGORIA_DATA ON LANCAMENTOS(ESPACO_ID, CATEGORIA_ID, DATA)"));
        assertFalse(ddl.contains("IDX_AUDITORIA_FINANCEIRA_OCORRIDO"),
            "sem índice global: o expurgo usa o (espaco_id, ocorrido_em) da V008");
    }
}
