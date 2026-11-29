package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.Espaco;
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
 * F0-T05 — guarda a paridade de tipo de {@code espacos} sem precisar de Docker, nos dois lados:
 *
 * <ol>
 *   <li><b>Mapeamento:</b> o metamodelo do Hibernate expõe o tipo JDBC que o {@code ddl-auto=validate} espera —
 *       trocar {@code @JdbcTypeCode} por {@code VARCHAR}/{@code INTEGER} reprova aqui (o PostgreSQL diria
 *       {@code wrong column type} contra {@code bpchar}/{@code int2}).</li>
 *   <li><b>DDL:</b> a V006 declara os mesmos tipos — mudar só um dos lados também reprova.</li>
 * </ol>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class EspacoMapeamentoTests {

    private static final Path V006 = Path.of("..", "database", "migrations", "V006__financas_base.sql");

    @Autowired
    SessionFactory sessionFactory;

    static int tipoJdbc(EntityMappingType entidade, String atributo) {
        AttributeMapping mapeamento = entidade.findAttributeMapping(atributo);
        assertNotNull(mapeamento, "atributo ausente no mapeamento: " + atributo);
        return mapeamento.getJdbcMapping(0).getJdbcType().getJdbcTypeCode();
    }

    @Test
    @DisplayName("RF-01/RC-09 — espacos expõe CHAR(3), SMALLINT, TIMESTAMP WITH TIME ZONE e BIGINT")
    void tiposDoModeloPreservadosNoMapeamento() {
        EntityMappingType espaco = sessionFactory.unwrap(SessionFactoryImplementor.class)
            .getRuntimeMetamodels().getMappingMetamodel().getEntityDescriptor(Espaco.class);

        assertEquals(Types.CHAR, tipoJdbc(espaco, "moedaPadrao"),
            "moeda_padrao é CHAR(3) no MODELO-DE-DADOS (bpchar no PostgreSQL)");
        assertEquals(Types.SMALLINT, tipoJdbc(espaco, "diaInicioMes"),
            "dia_inicio_mes é SMALLINT no MODELO-DE-DADOS (int2 no PostgreSQL)");
        assertEquals(Types.TIMESTAMP_WITH_TIMEZONE, tipoJdbc(espaco, "criadoEm"),
            "criado_em é TIMESTAMPTZ/Instant");
        assertEquals(Types.BIGINT, tipoJdbc(espaco, "donoUsuarioId"),
            "dono_usuario_id é BIGINT");
    }

    @Test
    @DisplayName("RF-01/RC-09 — a V006 declara os mesmos tipos que o mapeamento")
    void ddlDaV006DeclaraOsTiposDoModelo() throws IOException {
        assertTrue(Files.isRegularFile(V006), "migration ausente: " + V006.toAbsolutePath());
        String ddl = Files.readString(V006, StandardCharsets.UTF_8)
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("MOEDA_PADRAO CHAR(3)"), "V006: moeda_padrao deve ser CHAR(3)");
        assertTrue(ddl.contains("DIA_INICIO_MES SMALLINT"), "V006: dia_inicio_mes deve ser SMALLINT");
        assertTrue(ddl.contains("FUSO VARCHAR(40)"), "V006: fuso deve ser VARCHAR(40)");
        assertTrue(ddl.contains("CRIADO_EM TIMESTAMP WITH TIME ZONE"),
            "V006: criado_em deve ser TIMESTAMP WITH TIME ZONE");
        assertTrue(ddl.contains("DONO_USUARIO_ID BIGINT"), "V006: dono_usuario_id deve ser BIGINT");
    }
}
