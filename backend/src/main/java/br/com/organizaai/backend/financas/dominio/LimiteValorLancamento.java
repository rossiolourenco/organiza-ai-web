package br.com.organizaai.backend.financas.dominio;

/**
 * Tetos de valor do lançamento de receita/despesa (F1-T03, RN-001/ADR-0003).
 *
 * <p>O valor é inteiro em centavos ({@code long}); sem um teto de negócio, um lançamento absurdo poderia estourar
 * somas de saldo/relatório (F1-T05/Fase 3) e perder precisão nos clientes (JavaScript não representa todo
 * {@code long}). O teto de <b>R$ 100 bilhões</b> ({@code 10_000_000_000_000} centavos) é muito acima de qualquer
 * patrimônio pessoal real e continua dentro do inteiro seguro do JavaScript ({@code 2^53 - 1}), então o contrato
 * não muda de representação.</p>
 *
 * <p>Vale para a criação e a edição; acima do teto a resposta é 400 na borda ({@code DADOS_INVALIDOS}) e no
 * serviço ({@code VALOR_INVALIDO}). Mudar o teto exige alterar esta constante, a spec F1-T03 e o teste de
 * extremos.</p>
 */
public final class LimiteValorLancamento {

    /** R$ 100.000.000.000,00 em centavos: teto de um lançamento de receita/despesa. */
    public static final long TETO_CENTAVOS = 10_000_000_000_000L;

    private LimiteValorLancamento() {
    }
}
