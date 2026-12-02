package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Campo JSON de dinheiro em centavos: aceita somente um número <b>inteiro</b> que caiba em {@code long} e esteja
 * dentro do intervalo permitido do campo.
 *
 * <p>O Jackson, por padrão, converte {@code 1234.56} em {@code 1234} num campo {@code Long} (truncando em
 * silêncio) e aceita {@code "1234"} como string. Num campo monetário isso permitiria duas representações do
 * mesmo valor e um hash de idempotência diferente para o mesmo formulário (RN-100). A constraint é aplicada sobre
 * o {@code JsonNode} bruto, antes da coerção, e rejeita decimal, string, {@code null} explícito e inteiro fora do
 * intervalo de {@code long} com 400 {@code DADOS_INVALIDOS} (ADR-0003).</p>
 *
 * <p>O padrão é o intervalo <b>seguro dos clientes</b> {@code [-(2^53 - 1), 2^53 - 1]}
 * ({@link LimiteCentavos#TETO_SEGURO}): acima disso o JavaScript lê outro número (DD-05). {@link #positivo()}
 * restringe o valor a {@code > 0} (lançamento: o sinal vem do tipo, RN-012); o padrão {@code false} mantém o saldo
 * inicial de conta, que aceita negativo e zero (RN-010). {@link #maximo()} define um teto de negócio menor
 * (lançamento, transferência e ajuste usam R$ 100 bilhões, {@link br.com.organizaai.backend.financas.dominio.LimiteValorLancamento#TETO_CENTAVOS})
 * e {@link #minimo()} um piso; os campos atuais nunca ampliam o teto seguro. A {@link #message()} padrão já informa
 * a faixa segura (ver {@link LimiteCentavos#MENSAGEM_PADRAO}), então um DTO novo sem texto próprio continua
 * explicando o limite.</p>
 */
@Documented
@Constraint(validatedBy = CentavosInteirosValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface CentavosInteiros {

    String message() default LimiteCentavos.MENSAGEM_PADRAO;

    /** {@code true} exige valor positivo ({@code > 0}), como no lançamento de receita/despesa. */
    boolean positivo() default false;

    /** Piso do intervalo (inclusive); o padrão é {@code -(2^53 - 1)} ({@link LimiteCentavos#TETO_SEGURO}). */
    long minimo() default -LimiteCentavos.TETO_SEGURO;

    /**
     * Teto de negócio em centavos (inclusive). O padrão {@link LimiteCentavos#TETO_SEGURO} (2^53 - 1) garante que
     * o cliente leia o valor exato; o lançamento define um teto menor (protege somas e a precisão dos clientes).
     */
    long maximo() default LimiteCentavos.TETO_SEGURO;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
