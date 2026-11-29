package br.com.organizaai.backend.financas.config;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Informa à transação corrente quem é o usuário e qual é o espaço financeiro ativo, para a Row-Level Security
 * das tabelas de Finanças (ADR-0006).
 *
 * <p>A RLS lê duas variáveis de sessão: {@code app.usuario_id} (usuário autenticado — bootstrap do próprio
 * espaço e "meus espaços") e {@code app.espaco_id} (espaço ativo). O comando usado é
 * {@code select set_config(nome, valor, true)}, que é a forma parametrizável e transacional de
 * {@code SET LOCAL}: vale até o fim da transação e não vaza entre requisições no pool. {@code SET LOCAL} puro
 * não aceita parâmetro — concatenar o valor em SQL seria injeção.</p>
 *
 * <p><b>H2:</b> o H2 dos testes rápidos não implementa RLS; o componente é no-op quando o banco não é
 * PostgreSQL (nada a definir, e a suíte continua exercitando o filtro do código).</p>
 *
 * <p><b>Fail closed:</b> chamar {@link #definirUsuario(Long)} ou {@link #definirEspaco(Long)} sem transação
 * ativa (ou com id nulo) lança {@link IllegalStateException}. Um contexto que não pôde ser aplicado nunca vira
 * leitura ampla: no PostgreSQL, sem as variáveis, as políticas não casam nenhuma linha.</p>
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

    /** {@code set_config(nome, valor, is_local)}: equivalente parametrizável de {@code SET LOCAL}. */
    private static final String DEFINIR_CONTEXTO = "select set_config(?, ?, true)";

    private final DataSource dataSource;

    /** Resultado da detecção do banco; calculado uma vez (o banco não muda durante a vida da aplicação). */
    private volatile Boolean rlsDisponivel;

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
    }

    /**
     * Define o espaço ativo na transação corrente.
     *
     * @throws IllegalStateException sem transação ativa, com id nulo ou se o banco recusar o comando
     */
    public void definirEspaco(Long espacoId) {
        validar("espaço", espacoId);
        aplicar(VARIAVEL_ESPACO, espacoId);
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

    private void aplicar(String variavel, Long valor) {
        if (!suportaRls()) {
            return;
        }
        Connection conexao = DataSourceUtils.getConnection(dataSource);
        if (!DataSourceUtils.isConnectionTransactional(conexao, dataSource)) {
            // Sem a conexão da transação, `set_config(..., true)` não valeria e o contexto ficaria ausente em
            // silêncio: falhar aqui é a única forma de não gravar/ler sem RLS (fail closed).
            DataSourceUtils.releaseConnection(conexao, dataSource);
            throw new IllegalStateException("Contexto de RLS exige a conexão da transação corrente "
                + "(transação JPA não vinculou o DataSource?).");
        }
        try (PreparedStatement comando = conexao.prepareStatement(DEFINIR_CONTEXTO)) {
            comando.setString(1, variavel);
            comando.setString(2, Long.toString(valor));
            comando.execute();
        } catch (SQLException falha) {
            throw new IllegalStateException("Falha ao definir " + variavel + " no contexto de RLS.", falha);
        }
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
