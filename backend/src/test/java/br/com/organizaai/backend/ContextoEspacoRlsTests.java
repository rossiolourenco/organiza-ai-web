package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.model.Papel;
import br.com.organizaai.backend.model.StatusConta;
import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 — contrato do {@code ContextoEspacoRls} no H2 (RF-06/RF-07, CA7).
 *
 * <p>O H2 não implementa RLS: dentro de uma transação as variáveis de sessão são no-op, mas os guards de
 * programação continuam valendo — transação ativa, usuário definido antes do espaço e associação do usuário ao
 * espaço (a mesma checagem que, no PostgreSQL, roda junto com as políticas). O guard existe para um serviço que
 * esqueça o {@code @Transactional} ou receba um id errado não gravar sem o contexto que a RLS exige.</p>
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
    VerificacaoUsuarioRls verificacao;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UsuarioRepository usuarios;

    @Autowired
    EspacoPessoalService espacos;

    @Autowired
    PlatformTransactionManager transacoes;

    record Espaco(long usuarioId, long espacoId) {
    }

    /** Usuário novo com espaço próprio e vínculo DONO (usa os próprios serviços, commit imediato). */
    Espaco espacoNovo() {
        Usuario novo = new Usuario();
        novo.setNome("DEMO RLS");
        novo.setEmail(UUID.randomUUID() + "@rls.invalid");
        novo.setSenha("hash-sem-uso");
        novo.setPapel(Papel.USER);
        novo.setStatus(StatusConta.ATIVO);
        Usuario salvo = usuarios.save(novo);
        long espacoId = espacos.garantirPessoal(salvo.getId()).getId();
        return new Espaco(salvo.getId(), espacoId);
    }

    @Test
    @DisplayName("RF-07/CA7 — no H2 as variáveis de sessão são no-op dentro de uma transação")
    void noOpNoH2DentroDeTransacao() {
        assertFalse(contexto.suportaRls(), "H2 não suporta RLS");
        Espaco espaco = espacoNovo();

        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            assertDoesNotThrow(() -> contexto.definirUsuario(espaco.usuarioId()));
            assertDoesNotThrow(() -> contexto.definirEspaco(espaco.espacoId()));
            // A transação continua saudável depois do no-op.
            assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
                Integer.class, espaco.espacoId()));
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

        IllegalStateException transferencia = assertThrows(IllegalStateException.class,
            () -> contexto.definirTransferenciaDePosse(1L));
        assertTrue(transferencia.getMessage().contains("transação"), transferencia.getMessage());
    }

    @Test
    @DisplayName("RF-07/CA7 — id nulo é erro de programação, mesmo com transação")
    void idNuloFalha() {
        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            assertThrows(IllegalStateException.class, () -> contexto.definirUsuario(null));
            assertThrows(IllegalStateException.class, () -> contexto.definirEspaco(null));
            assertThrows(IllegalStateException.class, () -> contexto.definirTransferenciaDePosse(null));
        });
    }

    @Test
    @DisplayName("A2/CA7 — definirEspaco exige definirUsuario antes")
    void definirEspacoSemUsuarioFalha() {
        Espaco espaco = espacoNovo();
        IllegalStateException falha = new TransactionTemplate(transacoes).execute(status -> assertThrows(
            IllegalStateException.class, () -> contexto.definirEspaco(espaco.espacoId())));
        assertTrue(falha.getMessage().contains("definirUsuario"), falha.getMessage());
    }

    @Test
    @DisplayName("A2/CA7 — definirEspaco recusa espaço de outro usuário (associação)")
    void definirEspacoDeOutroUsuarioFalha() {
        Espaco dono = espacoNovo();
        Espaco outro = espacoNovo();

        IllegalStateException falha = new TransactionTemplate(transacoes).execute(status -> {
            contexto.definirUsuario(dono.usuarioId());
            return assertThrows(IllegalStateException.class,
                () -> contexto.definirEspaco(outro.espacoId()));
        });
        assertTrue(falha.getMessage().contains("não tem acesso"), falha.getMessage());
    }

    @Test
    @DisplayName("A2/CA7 — definirEspaco recusa espaço inexistente")
    void definirEspacoInexistenteFalha() {
        Espaco dono = espacoNovo();
        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            contexto.definirUsuario(dono.usuarioId());
            assertThrows(IllegalStateException.class, () -> contexto.definirEspaco(999_999_999L));
        });
    }

    @Test
    @DisplayName("A1/CA7 — a verificação de usuário restrito é no-op no H2")
    void verificacaoDeUsuarioRestritoEhNoOpNoH2() {
        assertDoesNotThrow(() -> verificacao.verificar());
    }
}
