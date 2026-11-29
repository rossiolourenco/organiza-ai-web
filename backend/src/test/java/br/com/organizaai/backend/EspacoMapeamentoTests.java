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

import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * F0-T05 — guarda a paridade de tipo entre {@code espacos} (entidade JPA) e a migration V006 sem precisar de
 * Docker: o {@code ddl-auto=validate} do gate {@code --postgres} compara o tipo JDBC esperado pelo Hibernate com
 * o do banco e reprova {@code VARCHAR} × {@code bpchar} ou {@code INTEGER} × {@code int2}.
 *
 * <p>Se alguém trocar {@code @JdbcTypeCode} por {@code columnDefinition} ou remover a anotação, este teste falha
 * antes do deploy.</p>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_mapeamento;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class EspacoMapeamentoTests {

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
}
