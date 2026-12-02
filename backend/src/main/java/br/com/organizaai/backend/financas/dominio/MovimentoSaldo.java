package br.com.organizaai.backend.financas.dominio;

import java.time.LocalDate;

/**
 * Movimento que alimenta o saldo de uma conta (RN-010..014, F1-T05): a visão mínima do lançamento para o
 * cálculo, sem JPA e sem os enums do modelo.
 *
 * <p>O valor é <b>assinado</b> em centavos ({@code +} entrada, {@code -} saída), já convertido pelo serviço a
 * partir do tipo e da direção da transferência (RN-012): o cálculo do saldo não precisa (nem deve) conhecer
 * {@code TipoLancamento}. Zero não tem efeito e é aceito (o banco impede valor zero nos lançamentos reais).</p>
 *
 * <p>{@link #data()} é a competência ({@code DATE}, sem fuso) e é ela que a RN-014 usa para excluir o que é
 * anterior ao saldo inicial. {@link #pagoEm()} nulo = pendente; preenchido = pago (RF-031). Ambos são
 * {@link LocalDate}: datas de negócio nunca passam por instante/UTC (RN-080).</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}).</p>
 */
public record MovimentoSaldo(long valorCentavos, LocalDate data, LocalDate pagoEm) {

    public MovimentoSaldo {
        if (data == null) {
            throw new IllegalStateException("Movimento de saldo exige a data de competência.");
        }
    }

    /** Pago quando {@code pagoEm} está preenchido, independente da data (RN-010/RN-011). */
    public boolean pago() {
        return pagoEm != null;
    }
}
