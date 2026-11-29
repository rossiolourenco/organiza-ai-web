package br.com.organizaai.backend.financas.service;

import org.hibernate.exception.ConstraintViolationException;

import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classificação de violações de integridade por SQLState + nome da restrição (F1-T02/D57, reutilizada na F1-T03).
 *
 * <p>A mensagem sozinha não basta: um texto parecido com {@code fk_} ou {@code uk_} não vira 404/409 por engano.
 * A função exige o SQLState certo ({@code 23503} para FK, {@code 23505} para unicidade) <b>e</b> o nome exato
 * (ou o sufixo {@code _fkey} na checagem genérica), normalizando o sufixo {@code _INDEX_<n>} que o H2 acrescenta.
 * Vive no pacote de serviço para contas e categorias compartilharem a mesma leitura.</p>
 */
final class RestricoesBanco {

    static final String SQLSTATE_CHAVE_ESTRANGEIRA = "23503";
    static final String SQLSTATE_UNICIDADE = "23505";

    /** Trecho entre aspas da mensagem do banco (H2 e PostgreSQL citam a restrição violada). */
    private static final Pattern NOME_ENTRE_ASPAS = Pattern.compile("\"([^\"]+)\"");

    /** H2 acrescenta {@code _INDEX_<n>} ao nome do índice gerado a partir da constraint. */
    private static final Pattern SUFIXO_INDICE_H2 = Pattern.compile("_index_\\d+$");

    /** Token aceitável como nome de restrição (depois de normalizado). */
    private static final Pattern NOME_RESTRICAO = Pattern.compile("[a-z][a-z0-9_]{3,}");

    private RestricoesBanco() {
    }

    /** A violação é de unicidade e o nome está no conjunto esperado (ex.: unicidade de nome da categoria)? */
    static boolean duplicadaPorNome(Throwable falha, Set<String> nomesEsperados) {
        return sqlState(falha, SQLSTATE_UNICIDADE)
            && nomes(falha).stream().anyMatch(nomesEsperados::contains);
    }

    /** A violação é de chave estrangeira (nome terminando em {@code _fkey})? */
    static boolean chaveEstrangeira(Throwable falha) {
        return sqlState(falha, SQLSTATE_CHAVE_ESTRANGEIRA)
            && nomes(falha).stream().anyMatch(nome -> nome.endsWith("_fkey"));
    }

    /** A violação é da chave estrangeira com o nome exato (ex.: {@code fk_lancamentos_conta_espaco_fkey})? */
    static boolean chaveEstrangeira(Throwable falha, String nomeEsperado) {
        return sqlState(falha, SQLSTATE_CHAVE_ESTRANGEIRA)
            && nomes(falha).contains(nomeEsperado);
    }

    /** Todos os nomes de restrição citados na falha (Hibernate, H2 e PostgreSQL), normalizados. */
    static Set<String> nomes(Throwable falha) {
        Set<String> nomes = new LinkedHashSet<>();
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof ConstraintViolationException hibernate
                && hibernate.getConstraintName() != null) {
                adicionarNome(nomes, hibernate.getConstraintName());
            }
            String mensagem = causa.getMessage();
            if (mensagem != null) {
                Matcher aspas = NOME_ENTRE_ASPAS.matcher(mensagem);
                while (aspas.find()) {
                    for (String token : aspas.group(1).split("[^A-Za-z0-9_.]+")) {
                        adicionarNome(nomes, token);
                    }
                }
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return nomes;
    }

    static boolean sqlState(Throwable falha, String esperado) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            String estado = null;
            if (causa instanceof ConstraintViolationException hibernate) {
                estado = hibernate.getSQLState();
            } else if (causa instanceof SQLException sql) {
                estado = sql.getSQLState();
            }
            if (esperado.equals(estado)) {
                return true;
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return false;
    }

    private static void adicionarNome(Set<String> nomes, String bruto) {
        String nome = bruto.trim().toLowerCase(Locale.ROOT);
        int ponto = nome.lastIndexOf('.');
        if (ponto >= 0) {
            nome = nome.substring(ponto + 1);
        }
        nome = SUFIXO_INDICE_H2.matcher(nome).replaceFirst("");
        if (NOME_RESTRICAO.matcher(nome).matches()) {
            nomes.add(nome);
        }
    }
}
