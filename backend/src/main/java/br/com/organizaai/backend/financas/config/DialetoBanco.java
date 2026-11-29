package br.com.organizaai.backend.financas.config;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Identifica o banco de dados do módulo Finanças, com o resultado cacheado (o banco não muda durante a vida da
 * aplicação).
 *
 * <p>Serve para o pouco que ainda é específico de PostgreSQL e não pode estar na migration: o cast do JSON de
 * {@code chaves_idempotencia} ({@code jsonb} no PostgreSQL, {@code json} no H2 dos testes rápidos). A RLS e os
 * {@code GRANT}s continuam só no PostgreSQL (V007/V008) e o {@code ContextoEspacoRls} mantém a própria detecção,
 * porque é ele que decide se as variáveis de sessão existem.</p>
 */
@Component
public class DialetoBanco {

    private final DataSource dataSource;

    private volatile Boolean postgres;

    public DialetoBanco(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** {@code true} quando o banco é PostgreSQL (produção/Testcontainers); {@code false} no H2. */
    public boolean ehPostgres() {
        Boolean cache = postgres;
        if (cache != null) {
            return cache;
        }
        synchronized (this) {
            if (postgres == null) {
                postgres = detectar();
            }
            return postgres;
        }
    }

    private boolean detectar() {
        Connection conexao = DataSourceUtils.getConnection(dataSource);
        try {
            String produto = conexao.getMetaData().getDatabaseProductName();
            return produto != null && produto.toLowerCase(Locale.ROOT).contains("postgresql");
        } catch (SQLException falha) {
            throw new IllegalStateException("Não foi possível identificar o banco do módulo Finanças.", falha);
        } finally {
            DataSourceUtils.releaseConnection(conexao, dataSource);
        }
    }
}
