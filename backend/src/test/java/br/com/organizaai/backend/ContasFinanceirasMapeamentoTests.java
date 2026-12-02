package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.ContaFinanceira;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01 — paridade de tipos de {@code contas_financeiras} sem Docker, nos dois lados (padrão do
 * {@code EspacoMapeamentoTests}):
 *
 * <ol>
 *   <li><b>Mapeamento:</b> o metamodelo do Hibernate expõe o tipo JDBC que o {@code ddl-auto=validate} espera —
 *       trocar {@code @JdbcTypeCode(CHAR)} por {@code VARCHAR} reprova aqui (no PostgreSQL seria
 *       {@code wrong column type} contra {@code bpchar}).</li>
 *   <li><b>DDL:</b> a V009 declara os mesmos tipos e as constraints do modelo — mudar só um dos lados reprova.</li>
 * </ol>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:contas_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class ContasFinanceirasMapeamentoTests {

    private static final Path V009 = Path.of("..", "database", "migrations", "V009__financas_contas.sql");

    @Autowired
    SessionFactory sessionFactory;

    static int tipoJdbc(EntityMappingType entidade, String atributo) {
        AttributeMapping mapeamento = entidade.findAttributeMapping(atributo);
        assertNotNull(mapeamento, "atributo ausente no mapeamento: " + atributo);
        return mapeamento.getJdbcMapping(0).getJdbcType().getJdbcTypeCode();
    }

    static EntityMappingType conta(SessionFactory fabrica) {
        return fabrica.unwrap(SessionFactoryImplementor.class)
            .getRuntimeMetamodels().getMappingMetamodel().getEntityDescriptor(ContaFinanceira.class);
    }

    @Test
    @DisplayName("RC-01 — contas_financeiras expõe CHAR(3), DATE, TIMESTAMPTZ, BIGINT e INTEGER no mapeamento")
    void tiposDoModeloPreservadosNoMapeamento() {
        EntityMappingType conta = conta(sessionFactory);

        assertEquals(Types.CHAR, tipoJdbc(conta, "moeda"),
            "moeda é CHAR(3) no MODELO-DE-DADOS (bpchar no PostgreSQL)");
        assertEquals(Types.VARCHAR, tipoJdbc(conta, "tipo"), "tipo é VARCHAR(20) com CHECK");
        assertEquals(Types.BIGINT, tipoJdbc(conta, "saldoInicialCentavos"),
            "saldo_inicial_centavos é BIGINT (centavos, ADR-0003)");
        assertEquals(Types.DATE, tipoJdbc(conta, "dataSaldoInicial"),
            "data_saldo_inicial é DATE sem fuso (RN-010)");
        assertEquals(Types.VARCHAR, tipoJdbc(conta, "cor"));
        assertEquals(Types.VARCHAR, tipoJdbc(conta, "icone"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(conta, "arquivadoEm"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(conta, "criadoEm"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(conta, "atualizadoEm"));
        assertEquals(Types.INTEGER, tipoJdbc(conta, "versao"), "versao é INTEGER (RN-103)");
        assertEquals(Types.BIGINT, tipoJdbc(conta, "espacoId"), "espaco_id é BIGINT");
    }

    @Test
    @DisplayName("RC-01 — a V009 declara os mesmos tipos, o CHECK do tipo e a FK em cascata")
    void ddlDaV009DeclaraOsTiposDoModelo() throws IOException {
        assertTrue(Files.isRegularFile(V009), "migration ausente: " + V009.toAbsolutePath());
        String ddl = Files.readString(V009, StandardCharsets.UTF_8)
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS CONTAS_FINANCEIRAS"), "tabela da V009");
        assertTrue(ddl.contains("ESPACO_ID BIGINT NOT NULL REFERENCES ESPACOS(ID) ON DELETE CASCADE"));
        assertTrue(ddl.contains("NOME VARCHAR(80) NOT NULL"));
        assertTrue(ddl.contains("TIPO VARCHAR(20) NOT NULL CHECK (TIPO IN "
            + "('CORRENTE', 'POUPANCA', 'CARTEIRA', 'INVESTIMENTO', 'OUTRA'))"), "CHECK do tipo");
        assertTrue(ddl.contains("SALDO_INICIAL_CENTAVOS BIGINT NOT NULL"));
        assertFalse(ddl.contains("CHECK (SALDO_INICIAL_CENTAVOS >= 0)"),
            "saldo inicial pode ser negativo (RN-010)");
        assertTrue(ddl.contains("DATA_SALDO_INICIAL DATE NOT NULL"));
        assertTrue(ddl.contains("MOEDA CHAR(3) NOT NULL DEFAULT 'BRL'"), "moeda CHAR(3)");
        assertTrue(ddl.contains("COR VARCHAR(7)"));
        assertTrue(ddl.contains("ICONE VARCHAR(40)"));
        assertTrue(ddl.contains("ARQUIVADO_EM TIMESTAMP WITH TIME ZONE"));
        assertTrue(ddl.contains("CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("VERSAO INTEGER NOT NULL DEFAULT 0"));
        assertTrue(ddl.contains("IDX_CONTAS_FINANCEIRAS_ESPACO ON CONTAS_FINANCEIRAS(ESPACO_ID,"
            + " ARQUIVADO_EM, NOME)"), "índice começa por espaco_id e cobre a lista padrão");
    }
}
