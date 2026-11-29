package br.com.organizaai.backend.financas.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Falha a inicialização quando a aplicação está conectada com um usuário que tornaria a RLS decorativa
 * (ADR-0006, F0-T06): superusuário, {@code BYPASSRLS} ou dono das tabelas financeiras.
 *
 * <p>Sem esta verificação, um deploy com {@code DB_USERNAME} errado sobe normalmente e o isolamento passa a
 * depender só do filtro do código — sem nenhum sinal. O custo é uma consulta de catálogo no startup.</p>
 *
 * <p>Roda apenas em PostgreSQL (no H2 é no-op) e pode ser desligada por
 * {@code app.rls.exigir-usuario-restrito=false} em teste/diagnóstico — nunca em produção. A mensagem cita o
 * usuário e o guia de deploy, nunca a senha.</p>
 */
@Component
public class VerificacaoUsuarioRls implements ApplicationRunner {

    /**
     * Todas as tabelas financeiras com RLS — lista única, reutilizada pelo teste de isolamento. Ao criar uma
     * tabela financeira nova, acrescente-a aqui (e na migration dela); a verificação de startup passa a cobrir
     * se a aplicação é dona dela.
     */
    public static final List<String> TABELAS_FINANCEIRAS = List.of(
        "espacos", "espaco_membros", "auditoria_financeira", "chaves_idempotencia", "contas_financeiras",
        "categorias_financeiras", "lancamentos");

    private static final String TABELAS_SQL = TABELAS_FINANCEIRAS.stream()
        .map(tabela -> "'" + tabela + "'")
        .collect(Collectors.joining(", "));

    /**
     * Uma linha: usuário atual, se é superusuário, se tem {@code BYPASSRLS} e se é dono de alguma tabela do
     * espaço financeiro. A contagem considera só o schema `public`; se as tabelas ainda não existirem (migration
     * não aplicada), a verificação não as cobre — o `ddl-auto=validate` falha antes por outro motivo.
     */
    private static final String VERIFICAR_USUARIO = """
        select current_user,
               (select rolsuper from pg_roles where rolname = current_user),
               (select rolbypassrls from pg_roles where rolname = current_user),
               (select count(*)
                  from pg_class c
                 where c.relkind = 'r'
                   and c.relnamespace = 'public'::regnamespace
                   and c.relname in (%s)
                   and pg_get_userbyid(c.relowner) = current_user)
        """.formatted(TABELAS_SQL);

    private final DataSource dataSource;
    private final ContextoEspacoRls contextoRls;
    private final boolean exigirUsuarioRestrito;

    public VerificacaoUsuarioRls(DataSource dataSource, ContextoEspacoRls contextoRls,
                                 @Value("${app.rls.exigir-usuario-restrito:true}")
                                 boolean exigirUsuarioRestrito) {
        this.dataSource = dataSource;
        this.contextoRls = contextoRls;
        this.exigirUsuarioRestrito = exigirUsuarioRestrito;
    }

    @Override
    public void run(ApplicationArguments args) {
        verificar();
    }

    /**
     * Executa a verificação uma vez. No H2 (sem RLS) ou com a exigência desligada é no-op.
     *
     * @throws IllegalStateException usuário com privilégio que ignora a RLS ou falha ao consultar o catálogo
     */
    public void verificar() {
        if (!exigirUsuarioRestrito || !contextoRls.suportaRls()) {
            return;
        }
        try (Connection conexao = dataSource.getConnection();
             PreparedStatement comando = conexao.prepareStatement(VERIFICAR_USUARIO);
             ResultSet linha = comando.executeQuery()) {
            if (!linha.next()) {
                throw new IllegalStateException("Não foi possível identificar o usuário do banco para a RLS.");
            }
            String usuario = linha.getString(1);
            boolean superusuario = linha.getBoolean(2);
            boolean bypassRls = linha.getBoolean(3);
            boolean donoTabelaFinanceira = linha.getInt(4) > 0;
            if (superusuario || bypassRls || donoTabelaFinanceira) {
                throw new IllegalStateException("A aplicação está conectada como '" + usuario + "', que "
                    + (superusuario ? "é superusuário" : bypassRls ? "tem BYPASSRLS"
                        : "é dono das tabelas financeiras")
                    + "; a Row-Level Security seria ignorada. Configure DB_USERNAME com um usuário restrito "
                    + "(NOSUPERUSER NOBYPASSRLS, não dono) — docs/DEPLOY-VM-POSTGRESQL.md — ou defina "
                    + "app.rls.exigir-usuario-restrito=false apenas em teste/diagnóstico.");
            }
        } catch (SQLException falha) {
            throw new IllegalStateException("Falha ao verificar o usuário do banco para a RLS.", falha);
        }
    }
}
