package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.config.DialetoBanco;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Acesso a {@code chaves_idempotencia} nas transações do módulo Finanças (RN-100/101).
 *
 * <p>Duas operações curtas, cada uma na própria transação e com o contexto de RLS definido:</p>
 * <ul>
 *   <li>{@link #buscar}: leitura/reaplicação, em transação somente leitura;</li>
 *   <li>{@link #executar}: o efeito + a gravação da resposta, em transação própria
 *       ({@link Propagation#REQUIRES_NEW}).</li>
 * </ul>
 *
 * <p>Por que a transação é própria e a linha nasce no fim: a violação da chave primária
 * {@code (espaco_id, chave)} aborta a transação no PostgreSQL, então a requisição perdedora de uma corrida só
 * consegue reler a vencedora <b>depois</b> que a transação dela terminou. Com o efeito e a resposta na mesma
 * transação, o rollback da perdedora desfaz o efeito e nenhuma linha "sem resposta" fica gravada — não existe
 * estado "em processamento" persistido.</p>
 */
@Service
public class TransacoesIdempotencia {

    private static final String BUSCAR = """
        select hash_requisicao, resposta
          from chaves_idempotencia
         where espaco_id = ?
           and chave = ?
        """;

    /** O cast do JSON é o único ponto específico de banco: {@code jsonb} no PostgreSQL, texto no H2. */
    private static final String INSERIR_POSTGRES = """
        insert into chaves_idempotencia (espaco_id, chave, hash_requisicao, resposta, criado_em)
        values (?, ?, ?, cast(? as jsonb), now())
        """;

    /** No H2 a coluna do espelho é textual: {@code CAST(... AS JSON)} trataria o texto como string JSON. */
    private static final String INSERIR_H2 = """
        insert into chaves_idempotencia (espaco_id, chave, hash_requisicao, resposta, criado_em)
        values (?, ?, ?, ?, now())
        """;

    /**
     * R9/RN-100 — expurgo das chaves do espaço com mais de 24 h. Roda no contexto do próprio espaço (a RLS da
     * V008 exige {@code app.espaco_id}); não há job nem contexto privilegiado. O corte é calculado no relógio da
     * aplicação (UTC) para funcionar igual em H2 e PostgreSQL.
     */
    private static final String EXPURGAR_ANTIGAS = """
        delete from chaves_idempotencia
         where espaco_id = ?
           and criado_em < ?
        """;

    private static final Duration RETENCAO_CHAVES = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final ContextoEspacoRls contextoRls;
    private final DialetoBanco dialeto;

    public TransacoesIdempotencia(JdbcTemplate jdbc, ContextoEspacoRls contextoRls, DialetoBanco dialeto) {
        this.jdbc = jdbc;
        this.contextoRls = contextoRls;
        this.dialeto = dialeto;
    }

    /** Linha já gravada para a chave: hash da requisição + envelope da resposta original. */
    public record RegistroChave(String hashRequisicao, String resposta) {
    }

    /** Lê a chave no espaço em contexto; vazio quando ela ainda não foi usada. */
    @Transactional(readOnly = true)
    public Optional<RegistroChave> buscar(Long usuarioId, Long espacoId, String chave) {
        definirContexto(usuarioId, espacoId);
        List<RegistroChave> linhas = jdbc.query(BUSCAR,
            (linhasLidas, numero) -> new RegistroChave(
                linhasLidas.getString("hash_requisicao"), linhasLidas.getString("resposta")),
            espacoId, chave);
        return linhas.stream().findFirst();
    }

    /**
     * Executa a criação (efeito) e grava a chave com a resposta original na <b>mesma</b> transação.
     *
     * @param cabecalhos headers próprios da resposta (ex.: {@code Location}) calculados a partir do recurso
     *                   criado; gravados no envelope para o replay ser idêntico (mapa vazio quando não há)
     * @return o registro gravado, com a resposta que deve ser devolvida ao cliente
     * @throws org.springframework.dao.DuplicateKeyException quando outra requisição já reivindicou a chave —
     *         a transação é desfeita e a vencedora é relida por {@link #buscar}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RegistroChave executar(Long usuarioId, Long espacoId, String chave, String hashRequisicao,
                                  int status, Supplier<?> criacao,
                                  Function<Object, Map<String, String>> cabecalhos) {
        definirContexto(usuarioId, espacoId);
        if (status < 200 || status >= 300) {
            throw new IllegalStateException("Resposta idempotente precisa ser de sucesso: " + status);
        }
        Object criado = criacao.get();
        Map<String, String> proprios = cabecalhos == null ? Map.of() : cabecalhos.apply(criado);
        String resposta = JsonFinanceiro.envelope(status, criado, proprios);
        try {
            jdbc.update(dialeto.ehPostgres() ? INSERIR_POSTGRES : INSERIR_H2,
                espacoId, chave, hashRequisicao, resposta);
        } catch (DuplicateKeyException violacao) {
            // O único índice único deste INSERT é a PK (espaco_id, chave): isolar a captura aqui impede que
            // uma unicidade de outra entidade lançada pelo efeito (criacao.get()) seja confundida com corrida.
            throw new CorridaIdempotenciaException(violacao);
        }
        expurgarAntigas(espacoId);
        return new RegistroChave(hashRequisicao, resposta);
    }

    /**
     * R9/RN-100 — remove as chaves do espaço mais antigas que 24 h. Mesma transação da criação: a chave que acabou
     * de nascer (com {@code now()}) nunca é atingida. Se o DELETE falhar, a criação inteira desfaz (fail closed).
     */
    private void expurgarAntigas(Long espacoId) {
        jdbc.update(EXPURGAR_ANTIGAS, espacoId,
            OffsetDateTime.now(ZoneOffset.UTC).minus(RETENCAO_CHAVES));
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        if (usuarioId == null || espacoId == null) {
            throw new IllegalStateException(
                "Idempotência exige usuário e espaço resolvidos no servidor.");
        }
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }
}
