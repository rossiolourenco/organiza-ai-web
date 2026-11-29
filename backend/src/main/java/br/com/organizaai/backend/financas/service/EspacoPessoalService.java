package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;

/**
 * Resolve o espaço pessoal do usuário, criando-o no primeiro acesso ao módulo (ADR-0005, RC-03).
 *
 * <p>Idempotente e seguro sob concorrência: a autoridade é a restrição única
 * {@code uk_espacos_dono_usuario}. A requisição que perde a corrida recebe
 * {@link DataIntegrityViolationException} de {@link CriacaoEspacoPessoal} e relê o espaço da vencedora.</p>
 *
 * <p>{@link #garantirPessoal(Long)} roda em transação própria, somente leitura, para a leitura enxergar o
 * contexto de RLS (F0-T06) — as variáveis de sessão valem por transação. A releitura após a corrida continua
 * segura porque {@link CriacaoEspacoPessoal} grava em {@code REQUIRES_NEW}: o conflito aborta apenas aquela
 * transação e o {@code SELECT} seguinte, em {@code READ COMMITTED}, enxerga o commit da vencedora.</p>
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
     * Tentativas de releitura e pausa entre elas. Cobre a janela entre a violação de unicidade e a visibilidade
     * do commit da vencedora com um limite duro: 3 tentativas, 10 ms entre elas (≤ 20 ms no pior caso).
     */
    static final int TENTATIVAS_RELEITURA = 3;
    static final long ESPERA_ENTRE_TENTATIVAS_NANOS = 10_000_000L;

    private final EspacoRepository espacos;
    private final CriacaoEspacoPessoal criacao;
    private final ContextoEspacoRls contextoRls;

    public EspacoPessoalService(EspacoRepository espacos, CriacaoEspacoPessoal criacao,
                                ContextoEspacoRls contextoRls) {
        this.espacos = espacos;
        this.criacao = criacao;
        this.contextoRls = contextoRls;
    }

    /**
     * Devolve o espaço pessoal do usuário. Cria (uma única vez) quando ainda não existe.
     *
     * @throws IllegalStateException     usuário nulo (erro de programação) ou espaço ausente depois de um
     *                                   conflito de criação (estado inconsistente) — ambos viram 500 genérico
     * @throws DataIntegrityViolationException violação de integridade que **não** é a corrida de criação
     */
    @Transactional(readOnly = true)
    public Espaco garantirPessoal(Long usuarioId) {
        if (usuarioId == null) {
            throw new IllegalStateException("usuário obrigatório para resolver o espaço pessoal");
        }
        // A política de bootstrap de `espacos` (dono_usuario_id = app.usuario_id) depende deste contexto.
        contextoRls.definirUsuario(usuarioId);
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
            if (tentativa < TENTATIVAS_RELEITURA - 1) {
                LockSupport.parkNanos(ESPERA_ENTRE_TENTATIVAS_NANOS);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code true} somente com evidência positiva de que a violação de integridade é a de
     * {@code uk_espacos_dono_usuario} (SQLState {@code 23505} **e** nome da constraint ou o texto da violação de
     * unicidade citando {@code uk_espacos_dono_usuario}/{@code dono_usuario_id}). Constraint desconhecida, FK
     * ({@code 23503}), CHECK ({@code 23514}), NOT NULL ({@code 23502}) e unicidade de {@code pk_espacos*} são
     * relançadas — nunca viram "espaço criado" (fail closed).
     */
    static boolean corridaDeCriacao(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            String texto = textoNormalizado(causa);
            String sqlState = sqlState(causa);
            if (texto.contains("pk_espacos") || texto.contains("pk_espaco_membros")
                || "23503".equals(sqlState) || "23514".equals(sqlState) || "23502".equals(sqlState)) {
                return false;
            }
            if ("23505".equals(sqlState)
                && (texto.contains(RESTRICAO_ESPACO_PESSOAL) || texto.contains("dono_usuario_id"))) {
                return true;
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return false;
    }

    private static String textoNormalizado(Throwable causa) {
        String nome = causa instanceof ConstraintViolationException hibernate
            ? hibernate.getConstraintName() : null;
        return ((nome == null ? "" : nome) + " " + causa.getMessage()).toLowerCase(Locale.ROOT);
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
