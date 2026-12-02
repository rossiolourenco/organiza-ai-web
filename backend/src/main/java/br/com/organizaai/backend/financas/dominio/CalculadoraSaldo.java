package br.com.organizaai.backend.financas.dominio;

import java.time.LocalDate;
import java.util.List;

/**
 * Cálculo puro do saldo realizado e do previsto de <b>uma</b> conta (RN-010, RN-011, RN-014; F1-T05).
 *
 * <p><b>Realizado na data D (RN-010):</b> saldo inicial + soma assinada dos movimentos pagos com
 * {@code pagoEm <= D}. <b>Previsto na data D (RN-011):</b> realizado <b>de hoje</b> + soma assinada dos movimentos
 * pendentes com {@code data <= D} — a regra ancora o previsto no realizado do dia, não no da data pedida; para D
 * anterior a hoje, pendentes já vencidas (e ainda não pagas) subtraem/somam como a regra manda.</p>
 *
 * <p><b>Âncora da conta (RN-014):</b> movimento com {@code data} anterior à data do saldo inicial não entra em
 * nenhum dos dois saldos, pago ou pendente; pagamento com {@code pagoEm} anterior à data inicial também fica
 * fora do realizado (o saldo inicial já é o retrato da conta naquela data). A data exata do saldo inicial conta.
 * Um lançamento pago com {@code pagoEm > D} não entra no realizado(D) e, como o previsto projeta só pendentes,
 * também não entra no previsto(D) — é o literal da RN-011.</p>
 *
 * <p><b>Dinheiro:</b> valores em centavos inteiros na moeda da conta (RN-001/ADR-0003). Somas usam
 * {@link Dinheiro#somar}, que detecta estouro ({@link EstouroAritmeticoException}) em vez de "dar a volta".
 * Nenhum arredondamento acontece aqui: saldo é soma/subtração exata de inteiros.</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}); a consulta agregada do repositório
 * é comparada com esta função nos testes (skill {@code organiza-financas-dominio}).</p>
 */
public final class CalculadoraSaldo {

    private CalculadoraSaldo() {
    }

    /** Saldos da conta na data de referência, na moeda dela. */
    public record Saldo(Dinheiro realizado, Dinheiro previsto) {

        public Saldo {
            if (realizado == null || previsto == null) {
                throw new IllegalStateException("Saldo exige realizado e previsto.");
            }
        }
    }

    /**
     * Calcula os dois saldos da conta a partir dos movimentos individuais (implementação de referência das
     * RN-010/RN-011/RN-014).
     *
     * <p>Na produção o serviço usa {@link #compor} com as somas agregadas do repositório (mesmas regras, sem
     * carregar lançamentos); esta entrada existe para o teste de comparação exigido pela skill do domínio
     * ("função pura do domínio igual à consulta SQL") e para cálculos pontuais de outros fluxos.</p>
     *
     * <p><b>Âncora dupla do realizado:</b> além da competência (RN-014), um pagamento anterior à data do saldo
     * inicial também fica fora — o saldo inicial já é o retrato da conta naquela data e contá-lo de novo seria
     * contar duas vezes o mesmo dinheiro.</p>
     *
     * @param saldoInicial       base da conta (pode ser negativo, RN-010)
     * @param dataSaldoInicial   data da base; movimento anterior a ela é ignorado (RN-014)
     * @param movimentos         movimentos assinados da conta (RN-012); ordem não importa
     * @param hoje               dia corrente no fuso do espaço (RN-080), âncora do previsto (RN-011)
     * @param dataDeReferencia   data D dos dois saldos (o cliente pede, ou o "hoje")
     * @throws IllegalStateException      argumento obrigatório nulo (erro de programação/dado)
     * @throws EstouroAritmeticoException soma fora do intervalo de {@code long}
     */
    public static Saldo calcular(Dinheiro saldoInicial, LocalDate dataSaldoInicial,
                                 List<MovimentoSaldo> movimentos, LocalDate hoje,
                                 LocalDate dataDeReferencia) {
        if (saldoInicial == null) {
            throw new IllegalStateException("Saldo exige o saldo inicial da conta.");
        }
        if (dataSaldoInicial == null || hoje == null || dataDeReferencia == null) {
            throw new IllegalStateException("Saldo exige data inicial, hoje e data de referência.");
        }
        if (movimentos == null) {
            throw new IllegalStateException("Saldo exige a lista de movimentos (vazia quando não há).");
        }
        Moeda moeda = saldoInicial.moeda();
        return compor(saldoInicial,
            somarPagos(movimentos, dataSaldoInicial, dataDeReferencia, moeda),
            somarPagos(movimentos, dataSaldoInicial, hoje, moeda),
            somarPendentes(movimentos, dataSaldoInicial, dataDeReferencia, moeda));
    }

    /**
     * Compõe os saldos a partir de somas <b>assinadas</b> já filtradas por data (RN-010/RN-011).
     *
     * <p>{@code realizado = saldo inicial + pagos até D}; {@code previsto = saldo inicial + pagos até hoje +
     * pendentes até D}. As somas podem vir do repositório (agregadas por tipo/direção) sem repetir a fórmula no
     * SQL. Todas as partes precisam ser da mesma moeda ({@link Dinheiro#somar} falha alto se não forem).</p>
     */
    public static Saldo compor(Dinheiro saldoInicial, Dinheiro pagosAteReferencia, Dinheiro pagosAteHoje,
                               Dinheiro pendentesAteReferencia) {
        if (saldoInicial == null || pagosAteReferencia == null || pagosAteHoje == null
            || pendentesAteReferencia == null) {
            throw new IllegalStateException("Composição de saldo exige as quatro parcelas.");
        }
        Dinheiro realizado = saldoInicial.somar(pagosAteReferencia);
        Dinheiro previsto = saldoInicial.somar(pagosAteHoje).somar(pendentesAteReferencia);
        return new Saldo(realizado, previsto);
    }

    /** RN-010 sobre os movimentos pagos até {@code limite} (inclusive), respeitando a âncora (RN-014). */
    private static Dinheiro somarPagos(List<MovimentoSaldo> movimentos, LocalDate dataSaldoInicial,
                                       LocalDate limite, Moeda moeda) {
        Dinheiro total = Dinheiro.zero(moeda);
        for (MovimentoSaldo movimento : movimentos) {
            if (movimento.pago() && elegivel(movimento, dataSaldoInicial)
                && !movimento.pagoEm().isBefore(dataSaldoInicial)
                && !movimento.pagoEm().isAfter(limite)) {
                total = total.somar(Dinheiro.de(movimento.valorCentavos(), moeda));
            }
        }
        return total;
    }

    /** RN-011 sobre os movimentos pendentes com competência até {@code limite} (inclusive), com a âncora. */
    private static Dinheiro somarPendentes(List<MovimentoSaldo> movimentos, LocalDate dataSaldoInicial,
                                           LocalDate limite, Moeda moeda) {
        Dinheiro total = Dinheiro.zero(moeda);
        for (MovimentoSaldo movimento : movimentos) {
            if (!movimento.pago() && elegivel(movimento, dataSaldoInicial)
                && !movimento.data().isAfter(limite)) {
                total = total.somar(Dinheiro.de(movimento.valorCentavos(), moeda));
            }
        }
        return total;
    }

    /** RN-014: a conta só existe a partir da data do saldo inicial. */
    private static boolean elegivel(MovimentoSaldo movimento, LocalDate dataSaldoInicial) {
        return !movimento.data().isBefore(dataSaldoInicial);
    }
}
