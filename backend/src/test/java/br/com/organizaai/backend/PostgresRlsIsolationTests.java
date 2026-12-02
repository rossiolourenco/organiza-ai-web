package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 — isolamento por Row-Level Security com PostgreSQL 17 real (RF-09, CA1–CA6, RC-01..RC-06).
 *
 * <p>Classe-base abstrata: o container e o contexto Spring ficam em {@link PostgresIntegrationTests}, que a
 * estende, para os testes rodarem no gate {@code --postgres} (que filtra por essa classe) e não só na suíte
 * completa. Cada método aqui é herdado e executado com o container já no ar.</p>
 *
 * <p>O ponto central é conectar <b>como o usuário da aplicação</b> (`organiza_ai_app`: `NOSUPERUSER`,
 * `NOBYPASSRLS`, não dono das tabelas) — se o teste usasse o dono do container (superusuário), a RLS seria
 * ignorada e o teste não provaria nada. As fixtures são gravadas com a conexão administrativa do container
 * (superusuário, que ignora as políticas); as asserções rodam sempre com o usuário da aplicação, em transação
 * desfeita no fim de cada cenário.</p>
 */
abstract class PostgresRlsIsolationTests {

    static final String USUARIO_APP = "organiza_ai_app";
    static final String SENHA_APP = "senha-de-teste-rls";
    static final String USUARIO_ADMIN = "organizaai";
    static final String SENHA_ADMIN = "organizaai";

    /** URL JDBC do container; implementada pela classe concreta que o possui. */
    abstract String urlJdbc();

    @Test
    @DisplayName("CA1/RC-06 — o usuário da aplicação não é dono nem tem BYPASSRLS, e o FORCE está ligado")
    void usuarioDaAplicacaoNaoBypassaRls() throws Exception {
        emTransacao(app -> {
            assertEquals(USUARIO_APP, texto(app, "select current_user"));
            assertFalse(booleano(app, "select rolbypassrls from pg_roles where rolname = current_user"),
                "a aplicação não pode ter BYPASSRLS");
            assertFalse(booleano(app, "select rolsuper from pg_roles where rolname = current_user"),
                "a aplicação não pode ser superusuária");
            java.util.Map<String, Integer> politicasPorTabela = java.util.Map.of(
                "espacos", 4, "espaco_membros", 4, "auditoria_financeira", 3, "chaves_idempotencia", 3,
                "contas_financeiras", 4, "categorias_financeiras", 4, "lancamentos", 4);
            assertEquals(new java.util.HashSet<>(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS),
                politicasPorTabela.keySet(),
                "a lista única da verificação de startup precisa cobrir as mesmas tabelas do teste");
            for (String tabela : VerificacaoUsuarioRls.TABELAS_FINANCEIRAS) {
                int politicasEsperadas = politicasPorTabela.get(tabela);
                assertNotEquals(USUARIO_APP, texto(app,
                    "select pg_get_userbyid(relowner) from pg_class where relname = '" + tabela + "'"),
                    "a aplicação não pode ser dona da tabela (o dono escaparia da política)");
                assertTrue(booleano(app,
                    "select relrowsecurity from pg_class where relname = '" + tabela + "'"),
                    "RLS ligada em " + tabela);
                assertTrue(booleano(app,
                    "select relforcerowsecurity from pg_class where relname = '" + tabela + "'"),
                    "FORCE ROW LEVEL SECURITY em " + tabela);
                assertEquals(politicasEsperadas, numero(app,
                    "select count(*) from pg_policies where schemaname = 'public' and tablename = '"
                        + tabela + "'"), "políticas da " + tabela);
            }
        });
    }

    @Test
    @DisplayName("CA2/RC-01 — sem contexto de sessão o usuário da aplicação não lê nada")
    void semContextoNaoLeNada() throws Exception {
        emTransacao(app -> {
            for (String tabela : VerificacaoUsuarioRls.TABELAS_FINANCEIRAS) {
                assertEquals(0, numero(app, "select count(*) from " + tabela),
                    "sem contexto não há leitura em " + tabela);
            }
        });
    }

    @Test
    @DisplayName("CA3 — com o próprio espaço no contexto, lê o próprio, não o alheio, e atualiza o próprio")
    void contextoDoProprioEspacoLeSoOProprio() throws Exception {
        Fixtures f = fixtures();
        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());

            assertEquals(1, numero(app, "select count(*) from espacos"));
            assertEquals(f.espacoA(), numero(app, "select id from espacos"));
            assertEquals(0, numero(app, "select count(*) from espacos where id = " + f.espacoB()),
                "espaço de outro usuário não é visível mesmo com o id explícito");
            assertEquals(1, numero(app, "select count(*) from espaco_membros"),
                "só os vínculos do espaço em contexto");
            assertEquals(1, executar(app,
                "update espacos set nome = 'Renomeado no teste' where id = " + f.espacoA()),
                "escrita no próprio espaço é permitida");
            assertEquals(0, executar(app,
                "update espacos set nome = 'Invasão' where id = " + f.espacoB()),
                "escrita em espaço alheio não afeta nenhuma linha");
        });
    }

    @Test
    @DisplayName("CA4/RC-01 — com o contexto de outro espaço, o espaço alheio não é lido nem escrito")
    void contextoDeOutroEspacoNaoLeNemEscreveOAlheio() throws Exception {
        Fixtures f = fixtures();
        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoB());

            assertEquals(0, numero(app, "select count(*) from espacos where id = " + f.espacoB()),
                "o espaço de outra pessoa não é visível pelo app.espaco_id — nem a configuração");
            assertEquals(0, executar(app,
                "update espacos set nome = 'Invasão' where id = " + f.espacoB()));
            // O próprio espaço continua visível pelo bootstrap (dono), independente do app.espaco_id.
            assertEquals(1, numero(app, "select count(*) from espacos where id = " + f.espacoA()));
            assertEquals(0, numero(app,
                "select count(*) from espaco_membros where espaco_id = " + f.espacoB()
                    + " and usuario_id = " + f.usuarioA()),
                "nenhum vínculo do usuário no espaço alheio");
            assertEquals(0, numero(app,
                "select count(*) from espacos where dono_usuario_id = " + f.usuarioB()));
        });
    }

    @Test
    @DisplayName("CA5/RC-03 — bootstrap: com o usuário no contexto, criar e ler o próprio espaço funciona")
    void bootstrapDoProprioEspacoFunciona() throws Exception {
        Fixtures f = fixtures();
        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioC());
            assertEquals(0, numero(app, "select count(*) from espacos"),
                "usuário ainda sem espaço não vê nenhum");

            long novo = inserirEspaco(app, "Espaço do bootstrap", f.usuarioC());
            assertEquals(1, numero(app, "select count(*) from espacos where dono_usuario_id = " + f.usuarioC()));
            assertEquals(novo, numero(app, "select id from espacos"));

            definir(app, "app.espaco_id", novo);
            executar(app, "insert into espaco_membros(espaco_id, usuario_id, papel) values ("
                + novo + ", " + f.usuarioC() + ", 'DONO')");
            assertEquals(1, numero(app, "select count(*) from espaco_membros where espaco_id = " + novo));
        });
    }

    @Test
    @DisplayName("CA6/RC-03 — criar espaço em nome de outro usuário é recusado pela política")
    void insercaoDeEspacoEmNomeDeOutroFalha() throws Exception {
        Fixtures f = fixtures();
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                SQLException falha = assertThrows(SQLException.class,
                    () -> inserirEspaco(app, "Em nome de outro", f.usuarioB()));
                assertTrue(falha.getSQLState().startsWith("42501"),
                    "violação de política RLS, não outro erro: " + falha.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("CA6/RC-05 — inserir vínculo em espaço alheio é recusado pela política")
    void insercaoDeVinculoEmEspacoAlheioFalha() throws Exception {
        Fixtures f = fixtures();
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException falha = assertThrows(SQLException.class,
                    () -> executar(app, "insert into espaco_membros(espaco_id, usuario_id, papel) values ("
                        + f.espacoB() + ", " + f.usuarioA() + ", 'DONO')"));
                assertTrue(falha.getSQLState().startsWith("42501"),
                    "violação de política RLS, não outro erro: " + falha.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("A2 — auto-vínculo DONO em espaço alheio é recusado mesmo com o contexto errado")
    void autoVinculoEmEspacoAlheioFalha() throws Exception {
        Fixtures f = fixtures();
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoB());
                // O WITH CHECK exige que o espaço em contexto seja do próprio usuário: contexto errado não
                // transforma o atacante em DONO de espaço alheio.
                SQLException falha = assertThrows(SQLException.class,
                    () -> executar(app, "insert into espaco_membros(espaco_id, usuario_id, papel) values ("
                        + f.espacoB() + ", " + f.usuarioA() + ", 'DONO')"));
                assertTrue(falha.getSQLState().startsWith("42501"),
                    "violação de política RLS, não outro erro: " + falha.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("A2 — vínculo em nome de outro usuário é recusado pela política")
    void vinculoEmNomeDeOutroUsuarioFalha() throws Exception {
        Fixtures f = fixtures();
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoB());
                SQLException falha = assertThrows(SQLException.class,
                    () -> executar(app, "insert into espaco_membros(espaco_id, usuario_id, papel) values ("
                        + f.espacoB() + ", " + f.usuarioB() + ", 'DONO')"));
                assertTrue(falha.getSQLState().startsWith("42501"),
                    "violação de política RLS, não outro erro: " + falha.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("M1/M3 — membro não apaga nem toma a posse do espaço")
    void membroNaoApagaNemAssumeEspacoAlheio() throws Exception {
        Fixtures f = fixtures();
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            vinculo(admin, f.espacoB(), f.usuarioA(), "LEITOR");
        }
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoB());
                assertEquals(0, executar(app, "delete from espacos where id = " + f.espacoB()),
                    "somente o dono apaga o espaço");
                assertEquals(0, executar(app, "update espacos set dono_usuario_id = " + f.usuarioA()
                    + " where id = " + f.espacoB()), "somente o dono altera o espaço");
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("M1/M3/RC — troca de dono exige a marca do próprio espaço em app.transferencia_posse")
    void transferenciaDePosseExigeMarca() throws Exception {
        Fixtures f = fixtures();
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException semMarca = assertThrows(SQLException.class,
                    () -> executar(app, "update espacos set dono_usuario_id = " + f.usuarioC()
                        + " where id = " + f.espacoA()));
                assertTrue(semMarca.getSQLState().startsWith("42501"),
                    "sem a marca de transferência o novo dono é recusado: " + semMarca.getSQLState());

                // A transação ficou abortada pela violação: recomeça antes da próxima tentativa.
                app.rollback();
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                // Marca de OUTRO espaço (o bug do M1 quando o UPDATE é adiado): também recusada.
                definir(app, "app.transferencia_posse", f.espacoB());
                SQLException marcaErrada = assertThrows(SQLException.class,
                    () -> executar(app, "update espacos set dono_usuario_id = " + f.usuarioC()
                        + " where id = " + f.espacoA()));
                assertTrue(marcaErrada.getSQLState().startsWith("42501"),
                    "marca de outro espaço não autoriza a troca: " + marcaErrada.getSQLState());

                app.rollback();
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                definir(app, "app.transferencia_posse", f.espacoA());
                assertEquals(1, executar(app, "update espacos set dono_usuario_id = " + f.usuarioC()
                    + " where id = " + f.espacoA()), "com a marca do próprio espaço a posse é transferida");
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("F0-T07/RN-100 — a chave de idempotência é única por espaço e só existe no espaço em contexto")
    void chavesIdempotenciaPorEspaco() throws Exception {
        Fixtures f = fixtures();
        String hash = "a".repeat(64);
        String resposta = "'{\"status\":201,\"corpo\":null}'";

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, executar(app,
                "insert into chaves_idempotencia(espaco_id, chave, hash_requisicao, resposta) values ("
                    + f.espacoA() + ", 'chave-teste-1', '" + hash + "', " + resposta + ")"));
            assertEquals(1, numero(app, "select count(*) from chaves_idempotencia"));
            assertEquals(0, numero(app, "select count(*) from chaves_idempotencia where espaco_id = "
                + f.espacoB()), "chave de outro espaço não é visível");
            assertEquals(1, executar(app,
                "delete from chaves_idempotencia where chave = 'chave-teste-1'"),
                "o expurgo de 24 h roda no contexto do espaço");
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            SQLException alheia = assertThrows(SQLException.class, () -> executar(app,
                "insert into chaves_idempotencia(espaco_id, chave, hash_requisicao, resposta) values ("
                    + f.espacoB() + ", 'chave-teste-2', '" + hash + "', " + resposta + ")"));
            assertTrue(alheia.getSQLState().startsWith("42501"),
                "gravar chave em espaço alheio é violação de política: " + alheia.getSQLState());
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            executar(app, "insert into chaves_idempotencia(espaco_id, chave, hash_requisicao, resposta) values ("
                + f.espacoA() + ", 'chave-teste-3', '" + hash + "', " + resposta + ")");
            SQLException duplicada = assertThrows(SQLException.class, () -> executar(app,
                "insert into chaves_idempotencia(espaco_id, chave, hash_requisicao, resposta) values ("
                    + f.espacoA() + ", 'chave-teste-3', '" + hash + "', " + resposta + ")"));
            assertEquals("23505", duplicada.getSQLState(),
                "a chave primária (espaco_id, chave) decide a corrida");
        });
    }

    @Test
    @DisplayName("F0-T07/ADR-0008 — auditoria_financeira é append-only e o ator é sempre o usuário do contexto")
    void trilhaAppendOnlyPorEspaco() throws Exception {
        Fixtures f = fixtures();

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertTrue(booleano(app,
                "select has_table_privilege(current_user, 'auditoria_financeira', 'SELECT')"));
            assertTrue(booleano(app,
                "select has_table_privilege(current_user, 'auditoria_financeira', 'INSERT')"));
            assertFalse(booleano(app,
                "select has_table_privilege(current_user, 'auditoria_financeira', 'UPDATE')"),
                "a trilha não pode ser alterada pela aplicação em nível de tabela");
            assertTrue(booleano(app,
                "select has_column_privilege(current_user, 'auditoria_financeira', 'ip', 'UPDATE')"),
                "a exceção de PII permite anular ip");
            assertTrue(booleano(app,
                "select has_column_privilege(current_user, 'auditoria_financeira', 'user_agent', 'UPDATE')"),
                "a exceção de PII permite anular user_agent");
            assertFalse(booleano(app,
                "select has_column_privilege(current_user, 'auditoria_financeira', 'entidade', 'UPDATE')"),
                "nenhuma outra coluna da trilha é atualizável");
            assertFalse(booleano(app,
                "select has_table_privilege(current_user, 'auditoria_financeira', 'DELETE')"),
                "a trilha não pode ser apagada pela aplicação");
            assertFalse(booleano(app,
                "select has_table_privilege(current_user, 'auditoria_financeira', 'TRUNCATE')"),
                "TRUNCATE não passa pela RLS e apagaria todos os espaços");

            assertEquals(1, executar(app,
                "insert into auditoria_financeira(espaco_id, ator_usuario_id, entidade, entidade_id, "
                    + "operacao) values (" + f.espacoA() + ", " + f.usuarioA()
                    + ", 'LANCAMENTO', 1, 'CRIAR')"));
            assertEquals(1, numero(app, "select count(*) from auditoria_financeira"));
            assertEquals(0, numero(app,
                "select count(*) from auditoria_financeira where espaco_id = " + f.espacoB()));

            SQLException alteracao = assertThrows(SQLException.class, () -> executar(app,
                "update auditoria_financeira set entidade = 'X' where espaco_id = " + f.espacoA()));
            assertTrue(alteracao.getSQLState().startsWith("42501"),
                "UPDATE na trilha é negado: " + alteracao.getSQLState());
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            SQLException exclusao = assertThrows(SQLException.class, () -> executar(app,
                "delete from auditoria_financeira where espaco_id = " + f.espacoA()));
            assertTrue(exclusao.getSQLState().startsWith("42501"),
                "DELETE na trilha é negado: " + exclusao.getSQLState());
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            SQLException atorAlheio = assertThrows(SQLException.class, () -> executar(app,
                "insert into auditoria_financeira(espaco_id, ator_usuario_id, entidade, entidade_id, "
                    + "operacao) values (" + f.espacoA() + ", " + f.usuarioB()
                    + ", 'LANCAMENTO', 1, 'CRIAR')"));
            assertTrue(atorAlheio.getSQLState().startsWith("42501"),
                "a trilha não aceita ator de outro usuário: " + atorAlheio.getSQLState());
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            SQLException semAtor = assertThrows(SQLException.class, () -> executar(app,
                "insert into auditoria_financeira(espaco_id, entidade, entidade_id, operacao) values ("
                    + f.espacoA() + ", 'LANCAMENTO', 1, 'CRIAR')"));
            assertTrue(semAtor.getSQLState().startsWith("42501"),
                "linha de trilha sem ator é recusada (job da Fase 2 terá política própria): "
                    + semAtor.getSQLState());
        });
    }

    @Test
    @DisplayName("F1-T01 — contas_financeiras: leitura/escrita só no espaço em contexto (FORCE + política)")
    void contasFinanceirasPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long contaA;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta A");
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, numero(app, "select count(*) from contas_financeiras"));
            assertEquals(contaA, numero(app, "select id from contas_financeiras"));
            assertEquals(0, numero(app, "select count(*) from contas_financeiras where espaco_id = "
                + f.espacoB()), "conta de outro espaço não é visível mesmo com o id explícito");
            assertEquals(1, executar(app,
                "update contas_financeiras set nome = 'Renomeada no teste' where id = " + contaA),
                "escrita na própria conta é permitida");
            assertEquals(0, executar(app,
                "update contas_financeiras set nome = 'Invasão' where espaco_id = " + f.espacoB()),
                "escrita em conta de outro espaço não afeta nenhuma linha");
        });

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException alheia = assertThrows(SQLException.class,
                    () -> inserirConta(app, f.espacoB(), "Conta em espaço alheio"));
                assertTrue(alheia.getSQLState().startsWith("42501"),
                    "inserir conta em espaço alheio é violação de política: " + alheia.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("F1-T02 — categorias_financeiras: leitura/escrita só no espaço em contexto (FORCE + política)")
    void categoriasFinanceirasPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long raizA;
        long filhaA;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            raizA = inserirCategoria(admin, f.espacoA(), null, "Raiz A", "DESPESA");
            filhaA = inserirCategoria(admin, f.espacoA(), raizA, "Filha A", "DESPESA");
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(2, numero(app, "select count(*) from categorias_financeiras"));
            assertEquals(raizA, numero(app, "select id from categorias_financeiras where categoria_pai_id is null"));
            assertEquals(0, numero(app, "select count(*) from categorias_financeiras where espaco_id = "
                + f.espacoB()), "categoria de outro espaço não é visível mesmo com o id explícito");
            assertEquals(1, executar(app,
                "update categorias_financeiras set nome = 'Raiz renomeada' where id = " + raizA),
                "escrita na própria categoria é permitida");
            assertEquals(0, executar(app,
                "update categorias_financeiras set nome = 'Invasão' where espaco_id = " + f.espacoB()),
                "escrita em categoria de outro espaço não afeta nenhuma linha");
            assertEquals(0, executar(app,
                "delete from categorias_financeiras where espaco_id = " + f.espacoB()),
                "exclusão em categoria de outro espaço não afeta nenhuma linha");
        });

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException alheia = assertThrows(SQLException.class,
                    () -> inserirCategoria(app, f.espacoB(), null, "Raiz em espaço alheio", "DESPESA"));
                assertTrue(alheia.getSQLState().startsWith("42501"),
                    "inserir categoria em espaço alheio é violação de política: " + alheia.getSQLState());
            } finally {
                app.rollback();
            }
        }

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException duplicada = assertThrows(SQLException.class,
                    () -> inserirCategoria(app, f.espacoA(), null, "Raiz A", "DESPESA"));
                assertEquals("23505", duplicada.getSQLState(),
                    "o índice parcial da V010 recusa duas raízes com o mesmo nome/natureza");
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("F1-T03 — lancamentos: leitura/escrita só no espaço em contexto (FORCE + política)")
    void lancamentosFinanceirosPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long contaA;
        long categoriaA;
        long lancamentoA;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta A");
            categoriaA = inserirCategoria(admin, f.espacoA(), null, "Categoria A", "DESPESA");
            lancamentoA = inserirLancamento(admin, f.espacoA(), contaA, categoriaA, "Lançamento A");
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, numero(app, "select count(*) from lancamentos"));
            assertEquals(lancamentoA, numero(app, "select id from lancamentos"));
            assertEquals(0, numero(app, "select count(*) from lancamentos where espaco_id = " + f.espacoB()),
                "lançamento de outro espaço não é visível mesmo com o id explícito");
            assertEquals(1, executar(app,
                "update lancamentos set descricao = 'Editado no teste' where id = " + lancamentoA),
                "escrita no próprio lançamento é permitida");
            assertEquals(0, executar(app,
                "update lancamentos set descricao = 'Invasão' where espaco_id = " + f.espacoB()),
                "escrita em lançamento de outro espaço não afeta nenhuma linha");
            assertEquals(0, executar(app,
                "delete from lancamentos where espaco_id = " + f.espacoB()),
                "exclusão em lançamento de outro espaço não afeta nenhuma linha");
        });

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException alheia = assertThrows(SQLException.class,
                    () -> inserirLancamento(app, f.espacoB(), contaA, categoriaA, "Lançamento em espaço alheio"));
                assertTrue(alheia.getSQLState().startsWith("42501"),
                    "inserir lançamento em espaço alheio é violação de política: " + alheia.getSQLState());
            } finally {
                app.rollback();
            }
        }

        // Autoria técnica: o lançamento não pode nascer nem ser atribuído a outro usuário (defesa em
        // profundidade da trilha; o serviço sempre grava o usuário autenticado).
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException criadoPorAlheio = assertThrows(SQLException.class,
                    () -> inserirLancamento(app, f.espacoA(), contaA, categoriaA, "Autor alheio", f.usuarioB()));
                assertTrue(criadoPorAlheio.getSQLState().startsWith("42501"),
                    "criado_por de outro usuário é violação de política: " + criadoPorAlheio.getSQLState());
            } finally {
                app.rollback();
            }
        }

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException atualizadoPorAlheio = assertThrows(SQLException.class, () -> executar(app,
                    "update lancamentos set descricao = 'Autoria trocada', atualizado_por = " + f.usuarioB()
                        + " where id = " + lancamentoA));
                assertTrue(atualizadoPorAlheio.getSQLState().startsWith("42501"),
                    "atualizado_por de outro usuário é violação de política: "
                        + atualizadoPorAlheio.getSQLState());
            } finally {
                app.rollback();
            }
        }

        // A4: as DUAS colunas de autoria são exigidas nas DUAS operações. O INSERT não pode assinar a criação
        // com atualizado_por alheio e o UPDATE não pode trocar criado_por para outro usuário.
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException insertAtualizadoAlheio = assertThrows(SQLException.class,
                    () -> inserirLancamento(app, f.espacoA(), contaA, categoriaA, "Insert com atualizador alheio",
                        f.usuarioA(), f.usuarioB()));
                assertTrue(insertAtualizadoAlheio.getSQLState().startsWith("42501"),
                    "atualizado_por de outro usuário no INSERT é violação de política: "
                        + insertAtualizadoAlheio.getSQLState());
            } finally {
                app.rollback();
            }
        }

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException updateCriadoAlheio = assertThrows(SQLException.class, () -> executar(app,
                    "update lancamentos set descricao = 'Criador trocado', criado_por = " + f.usuarioB()
                        + " where id = " + lancamentoA));
                assertTrue(updateCriadoAlheio.getSQLState().startsWith("42501"),
                    "criado_por de outro usuário no UPDATE é violação de política: "
                        + updateCriadoAlheio.getSQLState());
            } finally {
                app.rollback();
            }
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            long proprio = inserirLancamento(app, f.espacoA(), contaA, categoriaA,
                "Assinado pelo próprio usuário", f.usuarioA(), f.usuarioA());
            assertEquals(f.usuarioA(), numero(app,
                "select criado_por from lancamentos where id = " + proprio));
            assertEquals(f.usuarioA(), numero(app,
                "select atualizado_por from lancamentos where id = " + proprio),
                "as duas colunas podem receber o usuário do contexto");
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, executar(app, "update lancamentos set atualizado_por = " + f.usuarioA()
                + " where id = " + lancamentoA), "o próprio usuário do contexto pode assinar a edição");
            assertEquals(f.usuarioA(), numero(app, "select atualizado_por from lancamentos where id = "
                + lancamentoA));
        });
    }

    @Test
    @DisplayName("F1-T04 — transferências: o par de A não é lido nem alterado no contexto de B (FORCE + política)")
    void transferenciasPorEspaco() throws Exception {
        Fixtures f = fixtures();
        UUID grupo = UUID.randomUUID();
        long contaA1;
        long contaA2;
        long contaB;
        long categoriaA;
        long saida;
        long entrada;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA1 = inserirConta(admin, f.espacoA(), "Conta A1");
            contaA2 = inserirConta(admin, f.espacoA(), "Conta A2");
            contaB = inserirConta(admin, f.espacoB(), "Conta B");
            categoriaA = inserirCategoria(admin, f.espacoA(), null, "Categoria A", "DESPESA");
            saida = inserirPernaTransferencia(admin, f.espacoA(), contaA1, grupo, "SAIDA", 500);
            entrada = inserirPernaTransferencia(admin, f.espacoA(), contaA2, grupo, "ENTRADA", 500);
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(2, numero(app, "select count(*) from lancamentos where grupo_transferencia_id = '"
                + grupo + "'"), "o par é visível no próprio espaço");
            assertEquals(2, numero(app, "select count(*) from lancamentos where grupo_transferencia_id = '"
                + grupo + "' and tipo = 'TRANSFERENCIA' and categoria_id is null"));
            assertEquals(1, executar(app, "update lancamentos set valor_centavos = 700,"
                + " atualizado_por = " + f.usuarioA() + " where id = " + saida),
                "a perna é editável no próprio espaço");
            assertEquals(1, executar(app, "update lancamentos set valor_centavos = 700,"
                + " atualizado_por = " + f.usuarioA() + " where id = " + entrada));
            assertEquals(0, executar(app, "update lancamentos set valor_centavos = 1 where espaco_id = "
                + f.espacoB()), "nenhuma linha do outro espaço é afetada");
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioB());
            definir(app, "app.espaco_id", f.espacoB());
            assertEquals(0, numero(app, "select count(*) from lancamentos where grupo_transferencia_id = '"
                + grupo + "'"), "o grupo de A não é visível no contexto de B");
            assertEquals(0, executar(app, "update lancamentos set valor_centavos = 1 where grupo_transferencia_id = '"
                + grupo + "'"), "o grupo de A não é alterado no contexto de B");
            assertEquals(0, executar(app, "delete from lancamentos where grupo_transferencia_id = '"
                + grupo + "'"), "o grupo de A não é excluído no contexto de B");
        });

        // A FK composta por espaço recusa uma perna apontando para conta de outro espaço, mesmo por SQL direto.
        assertThrows(SQLException.class, () -> {
            try (Connection app = conectarApp()) {
                app.setAutoCommit(false);
                try {
                    definir(app, "app.usuario_id", f.usuarioA());
                    definir(app, "app.espaco_id", f.espacoA());
                    inserirPernaTransferencia(app, f.espacoA(), contaB, UUID.randomUUID(), "SAIDA", 100);
                } finally {
                    app.rollback();
                }
            }
        });

        // As constraints da V012 recusam as formas inválidas (23514) na própria transação do espaço.
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException semGrupo = assertThrows(SQLException.class, () -> executar(app,
                    "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id)"
                        + " values (" + f.espacoA() + ", 'TRANSFERENCIA', 'Sem grupo', 100, 'BRL',"
                        + " DATE '2026-11-29', " + contaA1 + ")"));
                assertEquals("23514", semGrupo.getSQLState(), semGrupo.getMessage());
            } finally {
                app.rollback();
            }
        }
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException comCategoria = assertThrows(SQLException.class, () -> executar(app,
                    "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id,"
                        + " categoria_id, grupo_transferencia_id, direcao_transferencia) values ("
                        + f.espacoA() + ", 'TRANSFERENCIA', 'Com categoria', 100, 'BRL', DATE '2026-11-29',"
                        + " " + contaA1 + ", " + categoriaA + ", '" + UUID.randomUUID() + "', 'SAIDA')"));
                assertEquals("23514", comCategoria.getSQLState(), comCategoria.getMessage());
            } finally {
                app.rollback();
            }
        }
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException despesaComGrupo = assertThrows(SQLException.class, () -> executar(app,
                    "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id,"
                        + " categoria_id, grupo_transferencia_id, direcao_transferencia) values ("
                        + f.espacoA() + ", 'DESPESA', 'Mascarada', 100, 'BRL', DATE '2026-11-29',"
                        + " " + contaA1 + ", " + categoriaA + ", '" + UUID.randomUUID() + "', 'SAIDA')"));
                assertEquals("23514", despesaComGrupo.getSQLState(), despesaComGrupo.getMessage());
            } finally {
                app.rollback();
            }
        }
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException direcaoInvalida = assertThrows(SQLException.class, () -> executar(app,
                    "update lancamentos set direcao_transferencia = 'LATERAL' where id = " + saida));
                assertEquals("23514", direcaoInvalida.getSQLState(), direcaoInvalida.getMessage());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("ADR-0008/0012 — o trigger recusa reescrever qualquer coluna da trilha fora de ip/user_agent")
    void trilhaSomentePiiPorTrigger() throws Exception {
        Fixtures f = fixtures();
        long linha;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            linha = inserirTrilha(admin, f.espacoA(), f.usuarioA(),
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).minusMonths(7),
                "203.0.113.90", "Agente antigo");
        }

        // O trigger vale inclusive para o dono/superusuário, que teria o UPDATE de tabela.
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            admin.setAutoCommit(false);
            try {
                SQLException conteudo = assertThrows(SQLException.class, () -> executar(admin,
                    "update auditoria_financeira set entidade = 'OUTRA' where id = " + linha));
                assertTrue(conteudo.getMessage().contains("append-only"), conteudo.getMessage());
                admin.rollback();
                SQLException operacao = assertThrows(SQLException.class, () -> executar(admin,
                    "update auditoria_financeira set operacao = 'EXCLUIR' where id = " + linha));
                assertTrue(operacao.getMessage().contains("append-only"), operacao.getMessage());
                admin.rollback();
                SQLException reescrita = assertThrows(SQLException.class, () -> executar(admin,
                    "update auditoria_financeira set ip = '198.51.100.7' where id = " + linha));
                assertTrue(reescrita.getMessage().contains("anulados"), reescrita.getMessage());
                admin.rollback();
                assertEquals(1, executar(admin, "update auditoria_financeira set ip = null,"
                    + " user_agent = null where id = " + linha), "anular a PII continua permitido");
                admin.commit();
            } finally {
                admin.rollback();
            }
        }

        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            assertEquals(0, numero(admin, "select count(*) from auditoria_financeira where id = " + linha
                + " and (ip is not null or user_agent is not null)"), "a anulação valeu");
        }

        // A aplicação continua sem UPDATE de tabela (só as colunas de PII) e o DELETE segue negado.
        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertFalse(booleano(app, "select has_table_privilege(current_user, 'auditoria_financeira',"
                + " 'UPDATE')"), "não existe GRANT de UPDATE de tabela na trilha");
            SQLException update = assertThrows(SQLException.class, () -> executar(app,
                "update auditoria_financeira set entidade = 'OUTRA' where id = " + linha));
            assertTrue(update.getSQLState().startsWith("42501"), update.getSQLState());
        });
    }

    @Test
    @DisplayName("F1-T03/DD-03/ADR-0012 — a aplicação só anula IP/UA de linha antiga da trilha; o resto continua negado")
    void expurgoDePiiDaTrilhaPorIdade() throws Exception {
        Fixtures f = fixtures();
        long antigaA;
        long antigaB;
        long recenteA;
        java.time.OffsetDateTime agora = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            antigaA = inserirTrilha(admin, f.espacoA(), f.usuarioA(), agora.minusMonths(7),
                "203.0.113.10", "Agente antigo A");
            antigaB = inserirTrilha(admin, f.espacoB(), f.usuarioB(), agora.minusMonths(7),
                "203.0.113.20", "Agente antigo B");
            recenteA = inserirTrilha(admin, f.espacoA(), f.usuarioA(), agora.minusDays(1),
                "203.0.113.30", "Agente recente A");
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, executar(app, "update auditoria_financeira set ip = null, user_agent = null"
                + " where id = " + antigaA), "linha antiga do próprio espaço é anonimizada");
            assertEquals(0, executar(app, "update auditoria_financeira set ip = null, user_agent = null"
                + " where id = " + recenteA), "a política recusa linha recente");
            assertEquals(0, executar(app, "update auditoria_financeira set ip = null, user_agent = null"
                + " where id = " + antigaB), "a política recusa linha de outro espaço");
            assertEquals(0, numero(app, "select count(*) from auditoria_financeira where id = " + recenteA
                + " and ip is null"), "a linha recente mantém a PII");
            assertEquals(0, numero(app, "select count(*) from auditoria_financeira where id = " + antigaA
                + " and ip is not null"), "a linha antiga ficou sem IP");
        });

        // O job percorre os espaços: no contexto do espaço B, a linha antiga de B é anonimizada.
        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioB());
            definir(app, "app.espaco_id", f.espacoB());
            assertEquals(1, executar(app, "update auditoria_financeira set ip = null, user_agent = null"
                + " where id = " + antigaB), "o expurgo roda no contexto de cada espaço");
        });

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                SQLException exclusao = assertThrows(SQLException.class,
                    () -> executar(app, "delete from auditoria_financeira where id = " + antigaA));
                assertTrue(exclusao.getSQLState().startsWith("42501"),
                    "DELETE na trilha continua negado: " + exclusao.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    @Test
    @DisplayName("A1/LGPD — com o role restrito, excluir a conta anula autoria/trilha sob RLS e preserva o outro espaço")
    void exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito() throws Exception {
        Fixtures f = fixtures();
        java.time.OffsetDateTime antiga = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
            .minusMonths(7).minusDays(1);
        String conteudo = "coalesce(antes::text, '') || '||' || coalesce(depois::text, '') || '||' || entidade"
            + " || '||' || operacao || '||' || entidade_id || '||' || espaco_id";
        long contaA;
        long contaB;
        long categoriaA;
        long categoriaB;
        long lancamentoA;
        long lancamentoB;
        long trilhaA;
        long trilhaB;
        String conteudoA;
        String conteudoB;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta do titular");
            categoriaA = inserirCategoria(admin, f.espacoA(), null, "Categoria do titular", "DESPESA");
            contaB = inserirConta(admin, f.espacoB(), "Conta do outro dono");
            categoriaB = inserirCategoria(admin, f.espacoB(), null, "Categoria do outro dono", "DESPESA");
            lancamentoA = inserirLancamento(admin, f.espacoA(), contaA, categoriaA, "Almoço do titular",
                f.usuarioA(), f.usuarioA());
            lancamentoB = inserirLancamento(admin, f.espacoB(), contaB, categoriaB, "Almoço do outro dono",
                f.usuarioB(), f.usuarioB());
            trilhaA = inserirTrilha(admin, f.espacoA(), f.usuarioA(), lancamentoA, antiga,
                "203.0.113.81", "Agente do titular", "{\"descricao\":\"antes\"}", "{\"descricao\":\"depois\"}");
            trilhaB = inserirTrilha(admin, f.espacoB(), f.usuarioB(), lancamentoB, antiga,
                "203.0.113.82", "Agente do outro dono", "{\"descricao\":\"antes B\"}",
                "{\"descricao\":\"depois B\"}");
            // Outro DONO sem espaço próprio no espaço do titular (F4): o espaço sobrevive e a trilha/lançamento
            // ficam sem o titular. O novo dono não pode ser B, que já é dono do próprio espaço
            // (`uk_espacos_dono_usuario` da V006 permite um espaço por dono); C existe justamente sem espaço.
            assertEquals(0, numero(admin, "select count(*) from espacos where dono_usuario_id = " + f.usuarioC()),
                "o novo dono não pode ter espaço próprio (uk_espacos_dono_usuario)");
            vinculo(admin, f.espacoA(), f.usuarioC(), "DONO");
            conteudoA = texto(admin, "select " + conteudo + " from auditoria_financeira where id = " + trilhaA);
            conteudoB = texto(admin, "select " + conteudo + " from auditoria_financeira where id = " + trilhaB);
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            definir(app, "app.transferencia_posse", f.espacoA());
            assertEquals(1, executar(app, "update espacos set dono_usuario_id = " + f.usuarioC()
                + " where id = " + f.espacoA()), "posse transferida ao outro DONO (mesma marca da exclusão)");
            assertEquals(1, executar(app, "delete from espaco_membros where espaco_id = " + f.espacoA()
                + " and usuario_id = " + f.usuarioA()), "o titular sai do vínculo");
            assertEquals(1, executar(app, "delete from usuarios where id = " + f.usuarioA()),
                "o role restrito apaga a conta; as FKs ON DELETE SET NULL anulam a autoria sob RLS");

            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, numero(app, "select count(*) from lancamentos where id = " + lancamentoA
                + " and criado_por is null and atualizado_por is null"),
                "lançamento preservado com criado_por/atualizado_por anulados");
            assertEquals("Almoço do titular", texto(app,
                "select descricao from lancamentos where id = " + lancamentoA),
                "conteúdo do lançamento intacto");
            assertEquals(1, numero(app, "select count(*) from auditoria_financeira where id = " + trilhaA
                + " and ator_usuario_id is null"), "trilha preservada com o ator anulado pela FK, sob RLS");
            assertEquals(conteudoA, texto(app,
                "select " + conteudo + " from auditoria_financeira where id = " + trilhaA),
                "o conteúdo da trilha não muda");

            definir(app, "app.espaco_id", f.espacoB());
            assertEquals(1, numero(app, "select count(*) from lancamentos where id = " + lancamentoB
                + " and criado_por = " + f.usuarioB() + " and atualizado_por = " + f.usuarioB()),
                "o outro espaço não é tocado");
            assertEquals(1, numero(app, "select count(*) from auditoria_financeira where id = " + trilhaB
                + " and ator_usuario_id = " + f.usuarioB()), "a trilha do outro espaço mantém o ator");
            assertEquals(conteudoB, texto(app,
                "select " + conteudo + " from auditoria_financeira where id = " + trilhaB),
                "o conteúdo do outro espaço não muda");
        });
    }

    @Test
    @DisplayName("F1-T05 — a soma agregada do saldo só enxerga conta/lançamento do espaço em contexto (FORCE + política)")
    void saldosAgregadosPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long contaA;
        long contaB;
        long categoriaA;
        long categoriaB;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta do saldo A");
            categoriaA = inserirCategoria(admin, f.espacoA(), null, "Categoria do saldo A", "DESPESA");
            contaB = inserirConta(admin, f.espacoB(), "Conta do saldo B");
            categoriaB = inserirCategoria(admin, f.espacoB(), null, "Categoria do saldo B", "DESPESA");
            inserirLancamento(admin, f.espacoA(), contaA, categoriaA, "Despesa do saldo A");
            inserirLancamento(admin, f.espacoB(), contaB, categoriaB, "Despesa do saldo B");
        }
        // Mesma forma da consulta agregada do repositório (por conta, com a âncora/data): a RLS precisa
        // limitar o conjunto antes de somar — um id explícito de outro espaço devolve zero, nunca o valor alheio.
        String soma = "select coalesce(sum(valor_centavos), 0) from lancamentos"
            + " where conta_id = %d and data >= DATE '2026-11-01' and data <= DATE '2026-12-31'";

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1000, numero(app, soma.formatted(contaA)), "soma do próprio espaço");
            assertEquals(0, numero(app, soma.formatted(contaB)),
                "conta de outro espaço não entra na soma, mesmo com o id explícito");
            assertEquals(0, numero(app, "select count(*) from contas_financeiras where id = " + contaB),
                "a conta de outro espaço não é visível para o saldo");
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioB());
            definir(app, "app.espaco_id", f.espacoB());
            assertEquals(1000, numero(app, soma.formatted(contaB)));
            assertEquals(0, numero(app, soma.formatted(contaA)));
        });
    }

    @Test
    @DisplayName("F1-T08 — as agregações do resumo só somam lançamento do espaço em contexto (FORCE + política)")
    void resumoAgregadosPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long contaA;
        long contaB;
        long categoriaA;
        long categoriaB;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta do resumo A");
            categoriaA = inserirCategoria(admin, f.espacoA(), null, "Categoria do resumo A", "DESPESA");
            contaB = inserirConta(admin, f.espacoB(), "Conta do resumo B");
            categoriaB = inserirCategoria(admin, f.espacoB(), null, "Categoria do resumo B", "DESPESA");
            inserirLancamento(admin, f.espacoA(), contaA, categoriaA, "Despesa do resumo A 1");
            inserirLancamento(admin, f.espacoA(), contaA, categoriaA, "Despesa do resumo A 2");
            inserirLancamento(admin, f.espacoB(), contaB, categoriaB, "Despesa do resumo B");
        }
        // Mesma forma das consultas do resumo (período por tipo e próximas pendentes): a RLS precisa limitar o
        // conjunto antes de somar/contar. Um id de outro espaço devolve zero, nunca o valor alheio.
        String despesasDoMes = "select coalesce(sum(valor_centavos), 0) from lancamentos"
            + " where tipo = 'DESPESA' and data >= DATE '2026-11-01' and data <= DATE '2026-11-30'";
        String proximas = "select count(*) from lancamentos where pago_em is null"
            + " and data >= DATE '2026-11-29' and tipo in ('RECEITA', 'DESPESA')";

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(2000, numero(app, despesasDoMes), "duas despesas do próprio espaço");
            assertEquals(2, numero(app, proximas), "as pendentes do próprio espaço");
            assertEquals(0, numero(app, "select count(*) from lancamentos where categoria_id = "
                + categoriaB), "categoria de outro espaço não entra na agregação");
        });

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioB());
            definir(app, "app.espaco_id", f.espacoB());
            assertEquals(1000, numero(app, despesasDoMes));
            assertEquals(1, numero(app, proximas));
            assertEquals(0, numero(app, "select coalesce(sum(valor_centavos), 0) from lancamentos"
                + " where categoria_id = " + categoriaA));
        });
    }

    @Test
    @DisplayName("F1-T07 — ajustes: leitura/escrita só no espaço em contexto (FORCE + política)")
    void ajustesPorEspaco() throws Exception {
        Fixtures f = fixtures();
        long contaA;
        long contaB;
        long ajusteA;
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaA = inserirConta(admin, f.espacoA(), "Conta do ajuste A");
            ajusteA = inserirAjuste(admin, f.espacoA(), contaA, "POSITIVO", 5000);
            contaB = inserirConta(admin, f.espacoB(), "Conta do ajuste B");
        }

        emTransacao(app -> {
            definir(app, "app.usuario_id", f.usuarioA());
            definir(app, "app.espaco_id", f.espacoA());
            assertEquals(1, numero(app, "select count(*) from lancamentos where tipo = 'AJUSTE'"));
            assertEquals(ajusteA, numero(app, "select id from lancamentos where tipo = 'AJUSTE'"));
            assertEquals(0, numero(app, "select count(*) from lancamentos where espaco_id = " + f.espacoB()),
                "ajuste de outro espaço não é visível mesmo com o id explícito");
            assertEquals(1, executar(app,
                "update lancamentos set descricao = 'Ajuste editado' where id = " + ajusteA),
                "escrita no próprio ajuste é permitida");
            assertEquals(0, executar(app,
                "delete from lancamentos where espaco_id = " + f.espacoB()),
                "exclusão em ajuste de outro espaço não afeta nenhuma linha");
        });

        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                definir(app, "app.usuario_id", f.usuarioA());
                definir(app, "app.espaco_id", f.espacoA());
                // Usa a conta do próprio espaço B: a FK composta (espaco_id, conta_id) está satisfeita, então
                // só a política de RLS por app.espaco_id pode recusar (42501), sem ambiguidade com a FK.
                SQLException alheio = assertThrows(SQLException.class,
                    () -> inserirAjuste(app, f.espacoB(), contaB, "NEGATIVO", 100));
                assertTrue(alheio.getSQLState().startsWith("42501"),
                    "inserir ajuste em espaço alheio é violação de política: " + alheio.getSQLState());
            } finally {
                app.rollback();
            }
        }
    }

    // ---------------------------------------------------------------- apoio

    record Fixtures(long usuarioA, long usuarioB, long usuarioC, long espacoA, long espacoB) {
    }

    @FunctionalInterface
    interface Acao {
        void executar(Connection conexao) throws Exception;
    }

    /** Cria três usuários e dois espaços (com vínculo `DONO`) pela conexão administrativa do container. */
    Fixtures fixtures() throws SQLException {
        try (Connection admin = DriverManager.getConnection(urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            admin.setAutoCommit(true);
            long usuarioA = usuario(admin, "rls-a");
            long usuarioB = usuario(admin, "rls-b");
            long usuarioC = usuario(admin, "rls-c");
            long espacoA = inserirEspaco(admin, "Espaço de teste", usuarioA);
            long espacoB = inserirEspaco(admin, "Espaço de teste", usuarioB);
            vinculo(admin, espacoA, usuarioA, "DONO");
            vinculo(admin, espacoB, usuarioB, "DONO");
            return new Fixtures(usuarioA, usuarioB, usuarioC, espacoA, espacoB);
        }
    }

    /** Executa o cenário com o usuário da aplicação e desfaz tudo no fim (container compartilhado). */
    void emTransacao(Acao acao) throws Exception {
        try (Connection app = conectarApp()) {
            app.setAutoCommit(false);
            try {
                acao.executar(app);
            } finally {
                app.rollback();
            }
        }
    }

    Connection conectarApp() throws SQLException {
        return DriverManager.getConnection(urlJdbc(), USUARIO_APP, SENHA_APP);
    }

    static void definir(Connection conexao, String variavel, long valor) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement("select set_config(?, ?, true)")) {
            comando.setString(1, variavel);
            comando.setString(2, Long.toString(valor));
            comando.execute();
        }
    }

    static int numero(Connection conexao, String sql) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(sql);
             ResultSet linhas = comando.executeQuery()) {
            assertTrue(linhas.next(), "consulta sem resultado: " + sql);
            return linhas.getInt(1);
        }
    }

    static String texto(Connection conexao, String sql) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(sql);
             ResultSet linhas = comando.executeQuery()) {
            assertTrue(linhas.next(), "consulta sem resultado: " + sql);
            return linhas.getString(1);
        }
    }

    static boolean booleano(Connection conexao, String sql) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(sql);
             ResultSet linhas = comando.executeQuery()) {
            assertTrue(linhas.next(), "consulta sem resultado: " + sql);
            return linhas.getBoolean(1);
        }
    }

    static int executar(Connection conexao, String sql) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(sql)) {
            return comando.executeUpdate();
        }
    }

    static long usuario(Connection conexao, String prefixo) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into usuarios(nome, email, senha) values (?, ?, ?) returning id")) {
            comando.setString(1, "DEMO RLS");
            comando.setString(2, prefixo + "-" + UUID.randomUUID() + "@rls.invalid");
            comando.setString(3, "hash-sem-uso-no-teste");
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static long inserirEspaco(Connection conexao, String nome, long dono) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into espacos(nome, dono_usuario_id) values (?, ?) returning id")) {
            comando.setString(1, nome);
            comando.setLong(2, dono);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static long inserirCategoria(Connection conexao, long espacoId, Long categoriaPaiId, String nome,
                                 String natureza) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into categorias_financeiras(espaco_id, categoria_pai_id, nome, natureza) "
                + "values (?, ?, ?, ?) returning id")) {
            comando.setLong(1, espacoId);
            if (categoriaPaiId == null) {
                comando.setNull(2, java.sql.Types.BIGINT);
            } else {
                comando.setLong(2, categoriaPaiId);
            }
            comando.setString(3, nome);
            comando.setString(4, natureza);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static long inserirConta(Connection conexao, long espacoId, String nome) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into contas_financeiras(espaco_id, nome, tipo, saldo_inicial_centavos, "
                + "data_saldo_inicial) values (?, ?, 'CORRENTE', 0, DATE '2026-11-01') returning id")) {
            comando.setLong(1, espacoId);
            comando.setString(2, nome);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static long inserirLancamento(Connection conexao, long espacoId, long contaId, long categoriaId,
                                  String descricao) throws SQLException {
        return inserirLancamento(conexao, espacoId, contaId, categoriaId, descricao, null);
    }

    static long inserirLancamento(Connection conexao, long espacoId, long contaId, long categoriaId,
                                  String descricao, Long criadoPor) throws SQLException {
        return inserirLancamento(conexao, espacoId, contaId, categoriaId, descricao, criadoPor, null);
    }

    static long inserirLancamento(Connection conexao, long espacoId, long contaId, long categoriaId,
                                  String descricao, Long criadoPor, Long atualizadoPor) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id, "
                + "categoria_id, criado_por, atualizado_por) values (?, 'DESPESA', ?, 1000, 'BRL', "
                + "DATE '2026-11-29', ?, ?, ?, ?) returning id")) {
            comando.setLong(1, espacoId);
            comando.setString(2, descricao);
            comando.setLong(3, contaId);
            comando.setLong(4, categoriaId);
            if (criadoPor == null) {
                comando.setNull(5, java.sql.Types.BIGINT);
            } else {
                comando.setLong(5, criadoPor);
            }
            if (atualizadoPor == null) {
                comando.setNull(6, java.sql.Types.BIGINT);
            } else {
                comando.setLong(6, atualizadoPor);
            }
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    /** Uma perna de transferência já formada ({@code tipo TRANSFERENCIA}, grupo/direção, sem categoria). */
    static long inserirPernaTransferencia(Connection conexao, long espacoId, long contaId, UUID grupo,
                                          String direcao, long valorCentavos) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id, "
                + "grupo_transferencia_id, direcao_transferencia) values (?, 'TRANSFERENCIA', 'Transferência',"
                + " ?, 'BRL', DATE '2026-11-29', ?, ?, ?) returning id")) {
            comando.setLong(1, espacoId);
            comando.setLong(2, valorCentavos);
            comando.setLong(3, contaId);
            comando.setObject(4, grupo);
            comando.setString(5, direcao);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    /** Um ajuste de saldo já formado ({@code tipo AJUSTE}, direção, sem categoria). */
    static long inserirAjuste(Connection conexao, long espacoId, long contaId, String direcao, long valorCentavos)
        throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id, "
                + "direcao_ajuste) values (?, 'AJUSTE', 'Ajuste', ?, 'BRL', DATE '2026-11-29', ?, ?) returning id")) {
            comando.setLong(1, espacoId);
            comando.setLong(2, valorCentavos);
            comando.setLong(3, contaId);
            comando.setString(4, direcao);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static long inserirTrilha(Connection conexao, long espacoId, long usuarioId,
                              java.time.OffsetDateTime ocorridoEm, String ip, String userAgent)
        throws SQLException {
        return inserirTrilha(conexao, espacoId, usuarioId, 1L, ocorridoEm, ip, userAgent, null, null);
    }

    /** Variante com entidade e retratos `antes`/`depois`, para provar que o conteúdo da trilha não muda. */
    static long inserirTrilha(Connection conexao, long espacoId, long usuarioId, long entidadeId,
                              java.time.OffsetDateTime ocorridoEm, String ip, String userAgent,
                              String antes, String depois) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into auditoria_financeira(espaco_id, ator_usuario_id, ocorrido_em, ip, user_agent, "
                + "entidade, entidade_id, operacao, antes, depois) values (?, ?, ?, ?, ?, "
                + "'LANCAMENTO_FINANCEIRO', ?, 'CRIAR', cast(? as jsonb), cast(? as jsonb)) returning id")) {
            comando.setLong(1, espacoId);
            comando.setLong(2, usuarioId);
            comando.setObject(3, ocorridoEm);
            comando.setString(4, ip);
            comando.setString(5, userAgent);
            comando.setLong(6, entidadeId);
            comando.setString(7, antes);
            comando.setString(8, depois);
            try (ResultSet linhas = comando.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    static void vinculo(Connection conexao, long espacoId, long usuarioId, String papel) throws SQLException {
        try (PreparedStatement comando = conexao.prepareStatement(
            "insert into espaco_membros(espaco_id, usuario_id, papel) values (?, ?, ?)")) {
            comando.setLong(1, espacoId);
            comando.setLong(2, usuarioId);
            comando.setString(3, papel);
            comando.executeUpdate();
        }
    }
}
