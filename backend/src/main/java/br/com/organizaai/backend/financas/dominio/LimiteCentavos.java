package br.com.organizaai.backend.financas.dominio;

/**
 * Tetos de representação do dinheiro na API (F1-T11, DD-05/P2).
 *
 * <p>O valor é inteiro em centavos ({@code long}, ADR-0003), mas os clientes (web e app) são JavaScript: um inteiro
 * acima de {@code 2^53 - 1} perde precisão ao ser lido ({@code 9223372036854775807} chega como
 * {@code 9223372036854776000}). Para que o cliente exiba e devolva exatamente o que o servidor gravou, a API
 * recusa com <b>400 e erro por campo</b> qualquer valor ou saldo inicial fora de
 * {@code [-(2^53 - 1), 2^53 - 1]}, sem trocar o JSON numérico por string (decisão do dono, DD-05).</p>
 *
 * <p>{@link #TETO_SEGURO} é {@code Number.MAX_SAFE_INTEGER} do JavaScript: {@code 9.007.199.254.740.991} centavos,
 * ou R$ 90.071.992.547.409,91. Vale como padrão de {@link br.com.organizaai.backend.financas.dto.CentavosInteiros};
 * campos com teto de negócio menor (lançamento, transferência e ajuste: R$ 100 bilhões,
 * {@link LimiteValorLancamento#TETO_CENTAVOS}) continuam com o teto próprio, que já cabe no seguro. Mudar este
 * limite exige alterar a spec F1-T11 e o teste de propriedades do validador.</p>
 */
public final class LimiteCentavos {

    /** {@code 2^53 - 1}: maior inteiro que um {@code double}/JavaScript representa com exatidão. */
    public static final long TETO_SEGURO = 9_007_199_254_740_991L;

    /** Faixa em reais do teto seguro, num único ponto: as mensagens são derivadas daqui. */
    private static final String FAIXA_EM_REAIS = "-R$ 90.071.992.547.409,91 e R$ 90.071.992.547.409,91";

    /**
     * Mensagem <b>padrão</b> de {@link br.com.organizaai.backend.financas.dto.CentavosInteiros}: um DTO que não
     * declare {@code message} próprio já informa a faixa segura, em vez de falar só de "sem casas decimais" para um
     * inteiro fora do teto.
     */
    public static final String MENSAGEM_PADRAO = "Informe o valor em centavos inteiros, entre " + FAIXA_EM_REAIS + ".";

    /**
     * Mensagem do campo de saldo inicial fora do intervalo — usada na borda (Bean Validation) e no serviço, para
     * o cliente receber o mesmo texto em qualquer caminho.
     */
    public static final String MENSAGEM_SALDO_INICIAL =
        "Saldo inicial em centavos inteiros, entre " + FAIXA_EM_REAIS + ".";

    private LimiteCentavos() {
    }
}
