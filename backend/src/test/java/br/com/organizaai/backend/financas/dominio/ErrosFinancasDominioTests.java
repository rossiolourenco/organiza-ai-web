package br.com.organizaai.backend.financas.dominio;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T07 — contrato público das subclasses de {@link ErroDominio} do módulo (ADR-0007): código em UPPER_SNAKE,
 * status 4xx coerente e mensagem preservada. O {@code ErrosFinancasApi} converte para Problem Details sem o
 * handler precisar conhecer cada classe.
 */
class ErrosFinancasDominioTests {

    private static void assertErro(ErroDominio erro, String codigo, int status) {
        assertEquals(codigo, erro.codigo());
        assertEquals(status, erro.status());
        assertTrue(erro.codigo().matches("^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)*$"), erro.codigo());
        assertTrue(erro.status() >= 400 && erro.status() < 500, "status de erro de domínio: " + erro.status());
        assertTrue(erro.getMessage() != null && !erro.getMessage().isBlank(), "mensagem obrigatória");
    }

    @Test
    @DisplayName("ADR-0007 — códigos e status das subclasses do módulo")
    void codigosEStatus() {
        assertErro(new MoedaInvalidaException("Moeda obrigatória."), "MOEDA_INVALIDA", 400);
        assertErro(new MoedaIncompativelException("Moedas diferentes."), "MOEDA_INCOMPATIVEL", 422);
        assertErro(new ValorInvalidoException("Valor inválido."), "VALOR_INVALIDO", 400);
        assertErro(new DivisaoPorZeroException("Divisão por zero."), "DIVISAO_POR_ZERO", 400);
        assertErro(new EstouroAritmeticoException("Estouro."), "ESTOURO_ARITMETICO", 422);
        assertErro(new ChaveIdempotenciaInvalidaException("Chave inválida."),
            "CHAVE_IDEMPOTENCIA_INVALIDA", 400);
        assertErro(new ChaveIdempotenciaReutilizadaException("Chave reutilizada."),
            "CHAVE_IDEMPOTENCIA_REUTILIZADA", 422);
    }

    @Test
    @DisplayName("ADR-0007/D25 — ValorInvalidoException com campo preserva o errors[] do Problem Details")
    void valorInvalidoComCampo() {
        var erro = new ValorInvalidoException("Nome inválido.",
            List.of(new ErroCampo("nome", "Nome inválido.")));

        assertErro(erro, "VALOR_INVALIDO", 400);
        assertEquals(1, erro.campos().size());
        assertEquals("nome", erro.campos().getFirst().campo());
        assertEquals("Nome inválido.", erro.campos().getFirst().mensagem());
        assertTrue(new ValorInvalidoException("Sem campo.").campos().isEmpty());
    }
}
