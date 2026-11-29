package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 — contrato do {@code ContextoEspacoRls} no H2 (RF-06/RF-07, CA7).
 *
 * <p>O H2 não implementa RLS: dentro de uma transação o componente é no-op (nada a definir) e a suíte segue
 * exercitando o filtro do código. Fora de transação — ou com id nulo — ele falha fechado, para um serviço que
 * esqueça o {@code @Transactional} não gravar sem o contexto que a RLS exige em produção.</p>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:contexto_rls;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class ContextoEspacoRlsTests {

    @Autowired
    ContextoEspacoRls contexto;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transacoes;

    @Test
    @DisplayName("RF-07/CA7 — no H2 o componente é no-op dentro de uma transação")
    void noOpNoH2DentroDeTransacao() {
        assertFalse(contexto.suportaRls(), "H2 não suporta RLS");

        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            assertDoesNotThrow(() -> contexto.definirUsuario(1L));
            assertDoesNotThrow(() -> contexto.definirEspaco(2L));
            // A transação continua saudável depois do no-op.
            assertEquals(0, jdbc.queryForObject("select count(*) from espacos", Integer.class));
        });
    }

    @Test
    @DisplayName("RF-07/CA7 — sem transação ativa o contexto falha fechado")
    void semTransacaoFalha() {
        IllegalStateException usuario = assertThrows(IllegalStateException.class,
            () -> contexto.definirUsuario(1L));
        assertTrue(usuario.getMessage().contains("transação"), usuario.getMessage());

        IllegalStateException espaco = assertThrows(IllegalStateException.class,
            () -> contexto.definirEspaco(1L));
        assertTrue(espaco.getMessage().contains("transação"), espaco.getMessage());
    }

    @Test
    @DisplayName("RF-07/CA7 — id nulo é erro de programação, mesmo com transação")
    void idNuloFalha() {
        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            assertThrows(IllegalStateException.class, () -> contexto.definirUsuario(null));
            assertThrows(IllegalStateException.class, () -> contexto.definirEspaco(null));
        });
    }

    @Test
    @DisplayName("RF-06 — o contexto não vaza para a conexão fora da transação (H2 é no-op)")
    void naoVazaEntreTransacoes() {
        new TransactionTemplate(transacoes).executeWithoutResult(status -> contexto.definirEspaco(99L));
        assertEquals(0, jdbc.queryForObject("select count(*) from espacos", Integer.class));
        assertFalse(contexto.suportaRls());
    }
}
