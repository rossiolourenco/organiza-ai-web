package br.com.organizaai.backend.financas.config;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Informa à transação corrente quem é o usuário e qual é o espaço financeiro ativo, para a Row-Level Security
 * das tabelas de Finanças (ADR-0006).
 *
 * <p>A RLS lê as variáveis de sessão {@code app.usuario_id} (usuário autenticado — bootstrap do próprio espaço e
 * "meus espaços"), {@code app.espaco_id} (espaço ativo) e {@code app.transferencia_posse} (espaço cuja posse está
 * sendo transferida na exclusão de conta). O comando usado é {@code select set_config(nome, valor, true)}, que é a
 * forma parametrizável e transacional de {@code SET LOCAL}: vale até o fim da transação e não vaza entre
 * requisições no pool. {@code SET LOCAL} puro não aceita parâmetro — concatenar o valor em SQL seria injeção.</p>
 *
 * <p><b>H2:</b> o H2 dos testes rápidos não implementa RLS; as variáveis de sessão são no-op quando o banco não é
 * PostgreSQL. A verificação de existência/associação do espaço continua valendo em qualquer banco, porque é um
 * {@code SELECT} comum.</p>
 *
 * <p><b>Fail closed:</b> chamar qualquer método sem transação ativa, com id nulo, {@link #definirEspaco(Long)} sem
 * {@link #definirUsuario(Long)} na mesma transação ou com um espaço que não pertence (nem é acessível) ao usuário
 * lança {@link IllegalStateException}. Um contexto que não pôde ser aplicado nunca vira leitura ampla: no
 * PostgreSQL, sem as variáveis, as políticas não casam nenhuma linha.</p>
 *
 * <p>Uso nos serviços financeiros, sempre no início do método {@code @Transactional}:</p>
 * <pre>{@code
 * contextoRls.definirUsuario(usuarioId);   // antes de qualquer leitura de espacos/espaco_membros
 * contextoRls.definirEspaco(espacoId);     // antes de ler/gravar dados do espaço
 * }</pre>
 */
@Component
public class ContextoEspacoRls {

    /** Variável de sessão do usuário autenticado (políticas de bootstrap de `espacos`). */
    public static final String VARIAVEL_USUARIO = "app.usuario_id";

    /** Variável de sessão do espaço ativo (políticas por `espaco_id`). */
    public static final String VARIAVEL_ESPACO = "app.espaco_id";

    /**
     * Variável de sessão do espaço cuja posse está sendo transferida. Só a exclusão de conta a define — é o que
     * permite o `UPDATE` de `espacos.dono_usuario_id` depois que o titular deixa de ser o dono (V007).
     */
    public static final String VARIAVEL_TRANSFERENCIA = "app.transferencia_posse";

    /** {@code set_config(nome, valor, is_local)}: equivalente parametrizável de {@code SET LOCAL}. */
    private static final String DEFINIR_CONTEXTO = "select set_config(?, ?, true)";

    /**
     * Confirma que o espaço existe e é do usuário (dono). Em PostgreSQL a RLS ainda filtra a consulta; em H2 é a
     * checagem completa. Sem linha, o contexto não é aplicado (fail closed). O ramo de vínculo do usuário fica
     * para a Fase 4 (hoje a política de `espacos` é dono-only, então o membro não chega aqui em PostgreSQL).
     */
    private static final String CONFIRMAR_ASSOCIACAO = """
        select 1
          from espacos e
         where e.id = ?
           and (e.dono_usuario_id = ?
                or exists (select 1 from espaco_membros m
                            where m.espaco_id = e.id and m.usuario_id = ?))
        """;

    private final DataSource dataSource;

    /** Resultado da detecção do banco; calculado uma vez (o banco não muda durante a vida da aplicação). */
    private volatile Boolean rlsDisponivel;

    /** Usuário definido na transação corrente (guard de programação; a RLS real vive no banco). */
    private static final ThreadLocal<Long> USUARIO_DA_TRANSACAO = new ThreadLocal<>();

    /** Evita registrar mais de uma limpeza por transação no mesmo thread. */
    private static final ThreadLocal<Boolean> LIMPEZA_REGISTRADA = new ThreadLocal<>();

    public ContextoEspacoRls(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Define o usuário autenticado na transação corrente.
     *
     * @throws IllegalStateException sem transação ativa, com id nulo ou se o banco recusar o comando
     */
    public void definirUsuario(Long usuarioId) {
        validar("usuário", usuarioId);
        aplicar(VARIAVEL_USUARIO, usuarioId);
        USUARIO_DA_TRANSACAO.set(usuarioId);
        registrarLimpeza();
    }

    /**
     * Define o espaço ativo na transação corrente.
     *
     * <p>Exige {@link #definirUsuario(Long)} antes e confirma que o espaço é do usuário (dono) antes de aplicar o
     * contexto: um id de espaço vindo de bug/entrada errada não vira acesso — a RLS é a segunda camada, esta é a
     * primeira. (O compartilhamento da Fase 4 ampliará a política e este guard para membros.)</p>
     *
     * @throws IllegalStateException sem transação ativa, com id nulo, sem usuário definido ou sem associação
     */
    public void definirEspaco(Long espacoId) {
        validar("espaço", espacoId);
        Long usuarioId = USUARIO_DA_TRANSACAO.get();
        if (usuarioId == null) {
            throw new IllegalStateException("Contexto de RLS exige definirUsuario antes de definirEspaco.");
        }
        confirmarAssociacao(espacoId, usuarioId);
        aplicar(VARIAVEL_ESPACO, espacoId);
    }

    /**
     * Marca o espaço cuja posse está sendo transferida na transação corrente (exclusão de conta).
     *
     * <p>Somente a {@code ExclusaoContaFinancas} chama este método, imediatamente antes do {@code UPDATE} de
     * {@code espacos.dono_usuario_id}: a política de atualização permite a troca apenas quando o espaço está
     * marcado, e continua exigindo que o usuário seja o dono atual ({@code USING}).</p>
     *
     * @throws IllegalStateException sem transação ativa, com id nulo ou sem usuário definido
     */
    public void definirTransferenciaDePosse(Long espacoId) {
        validar("espaço", espacoId);
        if (USUARIO_DA_TRANSACAO.get() == null) {
            throw new IllegalStateException(
                "Contexto de RLS exige definirUsuario antes de definirTransferenciaDePosse.");
        }
        aplicar(VARIAVEL_TRANSFERENCIA, espacoId);
    }

    /** {@code true} somente em PostgreSQL, onde as políticas da V007 existem e são verificadas. */
    public boolean suportaRls() {
        Boolean cache = rlsDisponivel;
        if (cache != null) {
            return cache;
        }
        synchronized (this) {
            if (rlsDisponivel == null) {
                rlsDisponivel = detectarRls();
            }
            return rlsDisponivel;
        }
    }

    private void validar(String nome, Long valor) {
        if (valor == null) {
            throw new IllegalStateException("Contexto de RLS exige o id do " + nome + ".");
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Contexto de RLS exige transação ativa; defina o " + nome
                + " dentro de um método @Transactional do módulo Finanças.");
        }
    }

    private void confirmarAssociacao(Long espacoId, Long usuarioId) {
        Connection conexao = conexaoDaTransacao();
        try (PreparedStatement comando = conexao.prepareStatement(CONFIRMAR_ASSOCIACAO)) {
            comando.setLong(1, espacoId);
            comando.setLong(2, usuarioId);
            comando.setLong(3, usuarioId);
            try (ResultSet linhas = comando.executeQuery()) {
                if (!linhas.next()) {
                    throw new IllegalStateException("O usuário " + usuarioId
                        + " não tem acesso ao espaço " + espacoId + " (contexto de RLS não aplicado).");
                }
            }
        } catch (SQLException falha) {
            throw new IllegalStateException("Falha ao confirmar a associação do espaço no contexto de RLS.",
                falha);
        }
    }

    private void aplicar(String variavel, Long valor) {
        if (!suportaRls()) {
            return;
        }
        Connection conexao = conexaoDaTransacao();
        try (PreparedStatement comando = conexao.prepareStatement(DEFINIR_CONTEXTO)) {
            comando.setString(1, variavel);
            comando.setString(2, Long.toString(valor));
            comando.execute();
        } catch (SQLException falha) {
            throw new IllegalStateException("Falha ao definir " + variavel + " no contexto de RLS.", falha);
        }
    }

    private Connection conexaoDaTransacao() {
        Connection conexao = DataSourceUtils.getConnection(dataSource);
        if (!DataSourceUtils.isConnectionTransactional(conexao, dataSource)) {
            // Sem a conexão da transação, `set_config(..., true)` não valeria e o contexto ficaria ausente em
            // silêncio: falhar aqui é a única forma de não gravar/ler sem RLS (fail closed).
            DataSourceUtils.releaseConnection(conexao, dataSource);
            throw new IllegalStateException("Contexto de RLS exige a conexão da transação corrente "
                + "(transação JPA não vinculou o DataSource?).");
        }
        return conexao;
    }

    private void registrarLimpeza() {
        if (Boolean.TRUE.equals(LIMPEZA_REGISTRADA.get())
            || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                USUARIO_DA_TRANSACAO.remove();
                LIMPEZA_REGISTRADA.remove();
            }
        });
        LIMPEZA_REGISTRADA.set(Boolean.TRUE);
    }

    private boolean detectarRls() {
        Connection conexao = DataSourceUtils.getConnection(dataSource);
        try {
            String produto = conexao.getMetaData().getDatabaseProductName();
            return produto != null && produto.toLowerCase(Locale.ROOT).contains("postgresql");
        } catch (SQLException falha) {
            throw new IllegalStateException("Não foi possível identificar o banco para a RLS.", falha);
        } finally {
            DataSourceUtils.releaseConnection(conexao, dataSource);
        }
    }
}
