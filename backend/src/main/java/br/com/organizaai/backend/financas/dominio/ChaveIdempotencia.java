package br.com.organizaai.backend.financas.dominio;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * {@code Idempotency-Key} de uma criação financeira (RN-100/101, ADR-0008).
 *
 * <p>A chave é gerada pelo cliente a cada envio de formulário e identifica **um** efeito: repetir a chave
 * devolve a resposta original sem novo efeito (RN-100); repetir com conteúdo diferente é erro (RN-101). O
 * formato é validado aqui, no domínio, para o erro sair como {@code CHAVE_IDEMPOTENCIA_INVALIDA} (400) e não
 * como um 400 genérico de header ausente do Spring.</p>
 *
 * <p>Regra do formato: 8 a 80 caracteres do conjunto {@code A-Z a-z 0-9 . _ : -}. O limite superior é o
 * {@code VARCHAR(80)} de {@code chaves_idempotencia}; não há {@code trim} — espaços não são aceitos, para a
 * chave gravada ser exatamente a enviada e nunca duas chaves "parecidas" colidirem depois de normalizadas.</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}).</p>
 */
public final class ChaveIdempotencia {

    /** Menor chave aceita: evita chaves triviais ("1", "abc") que colidiriam entre formulários. */
    public static final int TAMANHO_MINIMO = 8;

    /** Maior chave aceita: o tamanho da coluna {@code chaves_idempotencia.chave VARCHAR(80)}. */
    public static final int TAMANHO_MAXIMO = 80;

    private static final Pattern FORMATO = Pattern.compile("^[A-Za-z0-9._:-]{8,80}$");

    private final String valor;

    private ChaveIdempotencia(String valor) {
        this.valor = valor;
    }

    /**
     * Valida e cria a chave.
     *
     * @throws ChaveIdempotenciaInvalidaException nula, vazia, fora do tamanho ou com caractere não permitido
     */
    public static ChaveIdempotencia de(String bruta) {
        if (bruta == null || bruta.isBlank()) {
            throw new ChaveIdempotenciaInvalidaException(
                "Envie o header Idempotency-Key gerado pelo cliente para esta criação.");
        }
        if (!FORMATO.matcher(bruta).matches()) {
            throw new ChaveIdempotenciaInvalidaException("Idempotency-Key deve ter de " + TAMANHO_MINIMO
                + " a " + TAMANHO_MAXIMO + " caracteres, usando letras, números, ponto, hífen, dois-pontos "
                + "ou sublinhado.");
        }
        return new ChaveIdempotencia(bruta);
    }

    public String valor() {
        return valor;
    }

    @Override
    public boolean equals(Object outro) {
        return outro instanceof ChaveIdempotencia chave && valor.equals(chave.valor);
    }

    @Override
    public int hashCode() {
        return Objects.hash(valor);
    }

    @Override
    public String toString() {
        return valor;
    }
}
