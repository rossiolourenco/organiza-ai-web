package br.com.organizaai.backend.financas.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01/DD-02 — contador em memória do rate limit das escritas (60/min por conta, janela fixa).
 *
 * <p>Teste de unidade com relógio controlado: não depende de espera real nem de HTTP; o caminho HTTP completo
 * (429 + {@code Retry-After} + leitura fora do limite) é provado em {@code LimiteEscritasFinanceirasApiTests}.</p>
 */
class LimiteEscritasFinancasTests {

    private static final long SEGUNDO = 1_000_000_000L;

    private final AtomicLong agora = new AtomicLong();

    LimiteEscritasFinancas limite(int porMinuto) {
        return new LimiteEscritasFinancas(porMinuto, agora::get);
    }

    @Test
    @DisplayName("DD-02 — permite exatamente o limite por janela e bloqueia a próxima com Retry-After")
    void permiteLimiteEBloqueiaOProximo() {
        LimiteEscritasFinancas limite = limite(3);

        assertTrue(limite.registrar(1L).permitido());
        assertTrue(limite.registrar(1L).permitido());
        assertTrue(limite.registrar(1L).permitido());
        LimiteEscritasFinancas.Decisao bloqueada = limite.registrar(1L);

        assertFalse(bloqueada.permitido());
        assertEquals(60, bloqueada.retryAfterSegundos(), "janela inteira restante em segundos");
    }

    @Test
    @DisplayName("DD-02 — o Retry-After cai conforme a janela avança e libera aos 60 s")
    void janelaLiberaDepoisDeUmMinuto() {
        LimiteEscritasFinancas limite = limite(1);
        assertTrue(limite.registrar(1L).permitido());

        agora.addAndGet(30 * SEGUNDO);
        LimiteEscritasFinancas.Decisao meio = limite.registrar(1L);
        assertFalse(meio.permitido());
        assertEquals(30, meio.retryAfterSegundos(), "metade da janela");

        agora.addAndGet(29 * SEGUNDO);
        assertEquals(1, limite.registrar(1L).retryAfterSegundos(), "nunca zero no bloqueio");

        agora.addAndGet(1 * SEGUNDO);
        assertTrue(limite.registrar(1L).permitido(), "janela nova depois de 60 s");
    }

    @Test
    @DisplayName("DD-02 — o limite é por conta: um usuário bloqueado não afeta o outro")
    void limitePorUsuario() {
        LimiteEscritasFinancas limite = limite(1);

        assertTrue(limite.registrar(1L).permitido());
        assertFalse(limite.registrar(1L).permitido());
        assertTrue(limite.registrar(2L).permitido(), "outra conta tem a própria cota");
    }

    @Test
    @DisplayName("DD-02 — cliente insistente não estoura o contador e o Retry-After fica na janela")
    void contadorSaturadoNaoEstoura() {
        LimiteEscritasFinancas limite = limite(2);
        limite.registrar(7L);
        limite.registrar(7L);

        for (int tentativa = 0; tentativa < 1_000; tentativa++) {
            LimiteEscritasFinancas.Decisao decisao = limite.registrar(7L);
            assertFalse(decisao.permitido());
            assertTrue(decisao.retryAfterSegundos() >= 1 && decisao.retryAfterSegundos() <= 60,
                "Retry-After coerente: " + decisao.retryAfterSegundos());
        }
        agora.addAndGet(60 * SEGUNDO);
        assertTrue(limite.registrar(7L).permitido(), "a janela seguinte volta a liberar");
    }

    @Test
    @DisplayName("DD-02 — configuração inválida (zero/negativa) falha alto na inicialização")
    void limiteInvalidoFalha() {
        assertThrows(IllegalStateException.class, () -> limite(0));
        assertThrows(IllegalStateException.class, () -> limite(-5));
        assertEquals(60, LimiteEscritasFinancas.PADRAO_POR_MINUTO);
    }

    @Test
    @DisplayName("DD-02 — sem usuário não há cota a consumir (erro de programação)")
    void semUsuarioFalha() {
        assertThrows(IllegalStateException.class, () -> limite(10).registrar(null));
    }

    @Test
    @DisplayName("F1-T06/DD-02 — a ação em lote consome n créditos na mesma janela")
    void loteConsomeCreditosPorItem() {
        LimiteEscritasFinancas limite = limite(3);

        assertTrue(limite.registrar(1L).permitido(), "a requisição conta 1 no interceptor");
        assertTrue(limite.registrar(1L, 2).permitido(), "os outros 2 itens do lote cabem");
        LimiteEscritasFinancas.Decisao bloqueada = limite.registrar(1L, 1);
        assertFalse(bloqueada.permitido(), "a 4ª escrita da janela é recusada");
        assertEquals(60, bloqueada.retryAfterSegundos());

        agora.addAndGet(60 * SEGUNDO);
        assertTrue(limite.registrar(2L, 3).permitido(), "outra conta com a janela nova");
    }

    @Test
    @DisplayName("F1-T06/DD-02 — lote maior que a cota inteira é recusado sem consumir além do teto")
    void loteMaiorQueACotaEhRecusado() {
        LimiteEscritasFinancas limite = limite(2);

        LimiteEscritasFinancas.Decisao negada = limite.registrar(9L, 3);

        assertFalse(negada.permitido());
        assertTrue(negada.retryAfterSegundos() >= 1 && negada.retryAfterSegundos() <= 60);
        agora.addAndGet(60 * SEGUNDO);
        assertTrue(limite.registrar(9L, 2).permitido(), "a janela seguinte aceita a cota inteira");
    }

    @Test
    @DisplayName("F1-T06 — quantidade não positiva é erro de programação")
    void quantidadeInvalidaFalha() {
        assertThrows(IllegalStateException.class, () -> limite(10).registrar(1L, 0));
        assertThrows(IllegalStateException.class, () -> limite(10).registrar(1L, -1));
    }
}
