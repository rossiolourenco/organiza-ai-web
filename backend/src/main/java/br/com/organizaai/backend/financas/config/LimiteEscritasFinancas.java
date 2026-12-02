package br.com.organizaai.backend.financas.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Contador em memória do rate limit das escritas financeiras (DD-02, R6).
 *
 * <p>Regra do dono do produto: <b>60 escritas por minuto por conta</b> em {@code /api/financas/**} (criar,
 * editar, excluir, arquivar, transferir), contador em memória, sem dependência nova; ao exceder, 429 com
 * {@code Retry-After}. Leituras (GET/HEAD/OPTIONS) não entram na conta.</p>
 *
 * <p><b>Janela fixa</b> de 60 s: simples, O(1) por requisição e sem guardar cada chamada. O contador é por
 * usuário autenticado (a chave que o produto pediu é "por conta"); a primeira escrita abre a janela e as 60
 * seguintes no mesmo minuto passam. Instâncias diferentes têm contadores independentes — o desenho de uma
 * instância do DD-02; rate limit distribuído é decisão futura (multi-instância).</p>
 *
 * <p>O mapa é limpo oportunisticamente a cada {@value #LIMPEZA_A_CADA} verificações (remove janelas encerradas
 * há mais de dois minutos) para não crescer com usuários que escreveram uma vez e não voltaram.</p>
 */
@Component
public class LimiteEscritasFinancas {

    /** Padrão do DD-02. */
    public static final int PADRAO_POR_MINUTO = 60;

    static final Duration JANELA = Duration.ofSeconds(60);

    static final int LIMPEZA_A_CADA = 256;

    private final int limite;
    private final LongSupplier relogio;
    private final Map<Long, Janela> janelas = new ConcurrentHashMap<>();
    private final AtomicLong verificacoes = new AtomicLong();

    @Autowired
    public LimiteEscritasFinancas(
        @Value("${app.financas.limite-escritas-por-minuto:" + PADRAO_POR_MINUTO + "}") int limite) {
        this(limite, System::nanoTime);
    }

    /** Construtor de teste com relógio controlado. */
    LimiteEscritasFinancas(int limite, LongSupplier relogio) {
        if (limite <= 0) {
            throw new IllegalStateException(
                "app.financas.limite-escritas-por-minuto precisa ser maior que zero: " + limite);
        }
        this.limite = limite;
        this.relogio = relogio;
    }

    /**
     * Decisão para uma escrita.
     *
     * @param permitido           {@code true} se a escrita pode seguir
     * @param retryAfterSegundos  segundos até a janela atual liberar (0 quando permitido); nunca menor que 1 no
     *                            bloqueio, porque {@code Retry-After: 0} convidaria o cliente a repetir na hora
     */
    public record Decisao(boolean permitido, long retryAfterSegundos) {
    }

    /**
     * Registra uma tentativa de escrita do usuário e diz se ela passa.
     *
     * @throws IllegalStateException usuário nulo (a escrita só chega aqui autenticada)
     */
    public Decisao registrar(Long usuarioId) {
        return registrar(usuarioId, 1);
    }

    /**
     * Registra {@code quantidade} escritas do usuário na mesma janela e diz se <b>todas</b> passam.
     *
     * <p>Usado pela ação em lote da F1-T06: a requisição conta 1 no interceptor e o controller consome as
     * {@code n - 1} restantes. A janela soma os créditos atomicamente (o mapa é concorrente) e satura em
     * {@code limite + 1}, sem crescer sem limite. Se qualquer crédito faltar, a decisão é negativa e nenhum
     * lançamento é alterado.</p>
     *
     * @param quantidade créditos a consumir (≥ 1)
     * @throws IllegalStateException usuário nulo ou quantidade não positiva (erro de programação)
     */
    public Decisao registrar(Long usuarioId, int quantidade) {
        if (usuarioId == null) {
            throw new IllegalStateException("Rate limit das escritas exige usuário autenticado.");
        }
        if (quantidade < 1) {
            throw new IllegalStateException("Rate limit exige quantidade positiva: " + quantidade);
        }
        long agora = relogio.getAsLong();
        long janelaNanos = JANELA.toNanos();
        long teto = (long) limite + 1;
        Janela atual = janelas.compute(usuarioId, (id, anterior) -> {
            if (anterior == null || agora - anterior.inicio() >= janelaNanos) {
                return new Janela(agora, (int) Math.min(quantidade, teto));
            }
            // Saturado no limite + 1: o contador não cresce sem limite com um cliente insistente.
            return new Janela(anterior.inicio(),
                (int) Math.min((long) anterior.contagem() + quantidade, teto));
        });
        limparOportunisticamente(agora, janelaNanos);
        if (atual.contagem() <= limite) {
            return new Decisao(true, 0);
        }
        long restanteNanos = Math.max(0L, atual.inicio() + janelaNanos - agora);
        long segundos = Math.max(1L, (restanteNanos + 999_999_999L) / 1_000_000_000L);
        return new Decisao(false, segundos);
    }

    /** Limite configurado (exposto para teste/observabilidade). */
    public int limitePorMinuto() {
        return limite;
    }

    private void limparOportunisticamente(long agora, long janelaNanos) {
        if (verificacoes.incrementAndGet() % LIMPEZA_A_CADA != 0) {
            return;
        }
        janelas.entrySet().removeIf(entrada -> agora - entrada.getValue().inicio() >= 2 * janelaNanos);
    }

    private record Janela(long inicio, int contagem) {
    }
}
