package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;

/**
 * Resolve o espaço pessoal do usuário, criando-o no primeiro acesso ao módulo (ADR-0005, RC-03).
 *
 * <p>Idempotente e seguro sob concorrência: a autoridade é a restrição única
 * {@code uk_espacos_dono_usuario}. A requisição que perde a corrida recebe
 * {@link DataIntegrityViolationException} de {@link CriacaoEspacoPessoal} e relê o espaço da vencedora. Não é
 * {@code @Transactional} de propósito: a releitura não pode herdar a transação abortada.</p>
 *
 * <p>Só a violação da restrição única é tratada como corrida. Violação de outro tipo (FK de usuário inexistente,
 * CHECK, PK de {@code espaco_membros}) é relançada — não pode virar "espaço criado" em silêncio.</p>
 */
@Service
public class EspacoPessoalService {

    /** Nome padrão do espaço pessoal: fixo e sem dado pessoal duplicado (RC-05). */
    public static final String NOME_ESPACO_PESSOAL = "Espaço pessoal";

    /** Restrição que garante um espaço por dono; é a única violação de integridade tratada como corrida. */
    static final String RESTRICAO_ESPACO_PESSOAL = "uk_espacos_dono_usuario";

    /**
     * Tentativas de releitura após o conflito. O commit da requisição vencedora pode não estar visível no
     * instante exato em que a perdedora recebe a violação (H2 intermitente); 3 tentativas com
     * {@link Thread#onSpinWait()} cobrem a janela sem espera longa.
     */
    static final int TENTATIVAS_RELEITURA = 3;

    private final EspacoRepository espacos;
    private final CriacaoEspacoPessoal criacao;

    public EspacoPessoalService(EspacoRepository espacos, CriacaoEspacoPessoal criacao) {
        this.espacos = espacos;
        this.criacao = criacao;
    }

    /**
     * Devolve o espaço pessoal do usuário. Cria (uma única vez) quando ainda não existe.
     *
     * @throws IllegalStateException     usuário nulo (erro de programação) ou espaço ausente depois de um
     *                                   conflito de criação (estado inconsistente) — ambos viram 500 genérico
     * @throws DataIntegrityViolationException violação de integridade que **não** é a corrida de criação
     */
    public Espaco garantirPessoal(Long usuarioId) {
        if (usuarioId == null) {
            throw new IllegalStateException("usuário obrigatório para resolver o espaço pessoal");
        }
        return espacos.findByDonoUsuarioId(usuarioId).orElseGet(() -> criarOuRecuperar(usuarioId));
    }

    private Espaco criarOuRecuperar(Long usuarioId) {
        try {
            return criacao.criar(usuarioId);
        } catch (DataIntegrityViolationException falha) {
            if (!corridaDeCriacao(falha)) {
                throw falha;
            }
            // Corrida esperada no primeiro acesso: outra requisição criou o espaço primeiro.
            return reler(usuarioId).orElseThrow(() -> new IllegalStateException(
                "Espaço pessoal não encontrado após conflito de criação.", falha));
        }
    }

    private Optional<Espaco> reler(Long usuarioId) {
        for (int tentativa = 0; tentativa < TENTATIVAS_RELEITURA; tentativa++) {
            Optional<Espaco> encontrado = espacos.findByDonoUsuarioId(usuarioId);
            if (encontrado.isPresent()) {
                return encontrado;
            }
            Thread.onSpinWait();
        }
        return Optional.empty();
    }

    /**
     * {@code true} apenas quando a falha de integridade é a violação de {@code uk_espacos_dono_usuario}
     * (SQLState {@code 23505}). FK ({@code 23503}), CHECK ({@code 23514}), NOT NULL ({@code 23502}) e
     * unicidade de outra constraint ({@code pk_espacos}, {@code pk_espaco_membros}) não são corrida.
     */
    static boolean corridaDeCriacao(Throwable falha) {
        boolean unicidade = false;
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            String nome = causa instanceof ConstraintViolationException hibernate
                ? hibernate.getConstraintName() : null;
            String texto = ((nome == null ? "" : nome) + " " + causa.getMessage())
                .toLowerCase(Locale.ROOT);
            if (texto.contains(RESTRICAO_ESPACO_PESSOAL)) {
                return true;
            }
            if (texto.contains("pk_espacos") || texto.contains("pk_espaco_membros")) {
                return false;
            }
            String sqlState = sqlState(causa);
            if ("23503".equals(sqlState) || "23514".equals(sqlState) || "23502".equals(sqlState)) {
                return false;
            }
            if ("23505".equals(sqlState)) {
                unicidade = true;
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return unicidade;
    }

    private static String sqlState(Throwable causa) {
        if (causa instanceof ConstraintViolationException hibernate && hibernate.getSQLState() != null) {
            return hibernate.getSQLState();
        }
        if (causa instanceof SQLException sql) {
            return sql.getSQLState();
        }
        return null;
    }
}
