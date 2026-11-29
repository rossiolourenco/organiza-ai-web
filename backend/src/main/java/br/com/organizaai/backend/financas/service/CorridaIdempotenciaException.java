package br.com.organizaai.backend.financas.service;

/**
 * Corrida de idempotência: outra requisição já reivindicou o mesmo {@code (espaco_id, chave)}.
 *
 * <p>É um sinal <b>interno</b> de controle de fluxo, não um erro de domínio: {@link TransacoesIdempotencia}
 * converte para ela somente a violação do {@code INSERT} em {@code chaves_idempotencia}, e
 * {@link IdempotenciaFinanceira} a usa para reler a vencedora. Unicidade de outra entidade lançada pelo efeito
 * (dentro do {@code Supplier}) não pode virar replay e propaga como está.</p>
 */
final class CorridaIdempotenciaException extends RuntimeException {

    CorridaIdempotenciaException(Throwable causa) {
        super("Outra requisição reivindicou a chave de idempotência.", causa);
    }
}
