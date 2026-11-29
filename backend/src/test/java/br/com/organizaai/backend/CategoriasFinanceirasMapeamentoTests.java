package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02 — paridade de tipos de {@code categorias_financeiras} sem Docker, nos dois lados (padrão do
 * {@code ContasFinanceirasMapeamentoTests}):
 *
 * <ol>
 *   <li><b>Mapeamento:</b> o metamodelo do Hibernate expõe o tipo JDBC que o {@code ddl-auto=validate} espera —
 *       trocar um tipo reprova aqui (no PostgreSQL seria {@code wrong column type}).</li>
 *   <li><b>DDL:</b> a V010 declara os mesmos tipos, o CHECK e as FKs do modelo (inclusive a FK composta
 *       espaço/pai) — mudar só um dos lados reprova. O índice parcial e a FK composta não são criados pelo
 *       Hibernate no H2 (limitações conhecidas); a guarda é estática e o comportamento real é provado no
 *       PostgreSQL. O CHECK de auto-referência é espelhado no mapeamento.</li>
 * </ol>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:categorias_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class CategoriasFinanceirasMapeamentoTests {

    private static final Path V010 = Path.of("..", "database", "migrations", "V010__financas_categorias.sql");

    @Autowired
    SessionFactory sessionFactory;

    static int tipoJdbc(EntityMappingType entidade, String atributo) {
        AttributeMapping mapeamento = entidade.findAttributeMapping(atributo);
        assertNotNull(mapeamento, "atributo ausente no mapeamento: " + atributo);
        return mapeamento.getJdbcMapping(0).getJdbcType().getJdbcTypeCode();
    }

    static EntityMappingType categoria(SessionFactory fabrica) {
        return fabrica.unwrap(SessionFactoryImplementor.class)
            .getRuntimeMetamodels().getMappingMetamodel().getEntityDescriptor(CategoriaFinanceira.class);
    }

    @Test
    @DisplayName("RC-01 — categorias_financeiras expõe TIMESTAMPTZ, BIGINT, VARCHAR e INTEGER no mapeamento")
    void tiposDoModeloPreservadosNoMapeamento() {
        EntityMappingType categoria = categoria(sessionFactory);

        assertEquals(Types.BIGINT, tipoJdbc(categoria, "espacoId"), "espaco_id é BIGINT");
        assertEquals(Types.BIGINT, tipoJdbc(categoria, "categoriaPaiId"), "categoria_pai_id é BIGINT");
        assertEquals(Types.VARCHAR, tipoJdbc(categoria, "nome"));
        assertEquals(Types.VARCHAR, tipoJdbc(categoria, "natureza"), "natureza é VARCHAR(10) com CHECK");
        assertEquals(Types.VARCHAR, tipoJdbc(categoria, "cor"));
        assertEquals(Types.VARCHAR, tipoJdbc(categoria, "icone"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(categoria, "arquivadoEm"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(categoria, "criadoEm"));
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(categoria, "atualizadoEm"));
        assertEquals(Types.INTEGER, tipoJdbc(categoria, "versao"), "versao é INTEGER (RN-103)");
    }

    @Test
    @DisplayName("RC-01 — a V010 declara os mesmos tipos, o CHECK da natureza e as FKs do modelo")
    void ddlDaV010DeclaraOsTiposDoModelo() throws IOException {
        assertTrue(Files.isRegularFile(V010), "migration ausente: " + V010.toAbsolutePath());
        String ddl = Files.readString(V010, StandardCharsets.UTF_8)
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS CATEGORIAS_FINANCEIRAS"), "tabela da V010");
        assertTrue(ddl.contains("ESPACO_ID BIGINT NOT NULL"));
        assertTrue(ddl.contains("CATEGORIA_PAI_ID BIGINT,"));
        assertTrue(ddl.contains("NOME VARCHAR(60) NOT NULL"));
        assertTrue(ddl.contains("NATUREZA VARCHAR(10) NOT NULL CHECK (NATUREZA IN "
            + "('RECEITA', 'DESPESA'))"), "CHECK da natureza");
        assertTrue(ddl.contains("COR VARCHAR(7)"));
        assertTrue(ddl.contains("ICONE VARCHAR(40)"));
        assertTrue(ddl.contains("ARQUIVADO_EM TIMESTAMP WITH TIME ZONE"));
        assertTrue(ddl.contains("CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL"));
        assertTrue(ddl.contains("VERSAO INTEGER NOT NULL DEFAULT 0"));
        assertTrue(ddl.contains("FK_CATEGORIAS_FINANCEIRAS_ESPACO_FKEY FOREIGN KEY (ESPACO_ID)"
            + " REFERENCES ESPACOS(ID) ON DELETE CASCADE"));
        assertTrue(ddl.contains("FK_CATEGORIAS_FINANCEIRAS_PAI_FKEY FOREIGN KEY (CATEGORIA_PAI_ID)"
            + " REFERENCES CATEGORIAS_FINANCEIRAS(ID) ON DELETE RESTRICT"), "FK do pai sem cascata silenciosa");
        assertTrue(ddl.contains("FK_CATEGORIAS_FINANCEIRAS_PAI_ESPACO_FKEY FOREIGN KEY (ESPACO_ID,"
            + " CATEGORIA_PAI_ID) REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "FK composta exige pai do mesmo espaço");
        assertTrue(ddl.contains("CK_CATEGORIAS_FINANCEIRAS_PAI_PROPRIO CHECK (CATEGORIA_PAI_ID IS NULL OR"
            + " CATEGORIA_PAI_ID <> ID)"), "CHECK de auto-referência");
        assertTrue(ddl.contains("UK_CATEGORIAS_FINANCEIRAS_ESPACO_ID UNIQUE (ESPACO_ID, ID)"),
            "destino da FK composta");
        assertTrue(ddl.contains("IDX_CATEGORIAS_FINANCEIRAS_ESPACO ON CATEGORIAS_FINANCEIRAS(ESPACO_ID,"
            + " NATUREZA, CATEGORIA_PAI_ID, NOME)"), "índice começa por espaco_id");
        assertTrue(ddl.contains("IDX_CATEGORIAS_FINANCEIRAS_PAI ON CATEGORIAS_FINANCEIRAS(ESPACO_ID,"
            + " CATEGORIA_PAI_ID)"), "índice de apoio da FK autorreferente");
    }
}
