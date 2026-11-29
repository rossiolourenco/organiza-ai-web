package br.com.organizaai.backend.financas.dominio;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Valor monetário imutável do módulo Finanças: {@code long} de centavos + {@link Moeda} (ADR-0003).
 *
 * <p><b>Sem ponto flutuante.</b> Nenhum cálculo passa por {@code float}/{@code double}; {@link BigDecimal} só
 * aparece onde é inevitável: no arredondamento de um resultado fracionário ({@link #arredondar}) e na
 * formatação para exibição ({@link #formatar}). Soma e subtração usam {@code Math.addExact}/
 * {@code subtractExact} e a multiplicação usa {@code Math.multiplyExact}: estouro vira
 * {@link EstouroAritmeticoException}, nunca um valor errado.</p>
 *
 * <p><b>Arredondamento num único ponto.</b> {@link #arredondar(BigDecimal, Moeda)} é o único lugar com
 * {@link RoundingMode#HALF_UP} (ADR-0009, item 1). Parcelamento e rateio são divisões inteiras com distribuição
 * determinística de centavos e não arredondam nada.</p>
 *
 * <p><b>Parcelamento (ADR-0009, item 2):</b> divisão inteira e toda a sobra na 1ª parcela — R$ 100,00 em 3x =
 * 33,34 + 33,33 + 33,33. <b>Rateio (item 3):</b> proporcional por maior resto; empate pela ordem dos itens.</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}).</p>
 */
public final class Dinheiro implements Comparable<Dinheiro> {

    private static final int ESCALA = 2;
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    private final long centavos;
    private final Moeda moeda;

    private Dinheiro(long centavos, Moeda moeda) {
        this.centavos = centavos;
        this.moeda = moeda;
    }

    /**
     * Cria um valor a partir dos centavos. Negativo é permitido no tipo (é o resultado de uma subtração ou de
     * um ajuste); cada regra de negócio decide onde ele é aceito.
     */
    public static Dinheiro de(long centavos, Moeda moeda) {
        if (moeda == null) {
            throw new MoedaInvalidaException("Moeda obrigatória para o valor monetário.");
        }
        return new Dinheiro(centavos, moeda);
    }

    /** Zero na moeda informada. */
    public static Dinheiro zero(Moeda moeda) {
        return de(0L, moeda);
    }

    /**
     * Único ponto de arredondamento do domínio (ADR-0009): converte um valor fracionário para centavos com
     * {@link RoundingMode#HALF_UP} (meio para cima, isto é, afastando-se do zero).
     *
     * @throws ValorInvalidoException      valor nulo
     * @throws MoedaInvalidaException      moeda nula
     * @throws EstouroAritmeticoException  resultado fora do intervalo de {@code long} em centavos
     */
    public static Dinheiro arredondar(BigDecimal valor, Moeda moeda) {
        if (valor == null) {
            throw new ValorInvalidoException("Valor obrigatório para o arredondamento.");
        }
        if (moeda == null) {
            throw new MoedaInvalidaException("Moeda obrigatória para o arredondamento.");
        }
        BigDecimal emCentavos = valor.setScale(ESCALA, RoundingMode.HALF_UP).movePointRight(ESCALA);
        try {
            return new Dinheiro(emCentavos.longValueExact(), moeda);
        } catch (ArithmeticException estouro) {
            throw new EstouroAritmeticoException("Valor fora do limite representável em centavos.");
        }
    }

    public long centavos() {
        return centavos;
    }

    public Moeda moeda() {
        return moeda;
    }

    public boolean zero() {
        return centavos == 0L;
    }

    public boolean negativo() {
        return centavos < 0L;
    }

    public boolean positivo() {
        return centavos > 0L;
    }

    /** Soma exata entre valores da mesma moeda. */
    public Dinheiro somar(Dinheiro outro) {
        exigirMesmaMoeda(outro);
        try {
            return new Dinheiro(Math.addExact(centavos, outro.centavos), moeda);
        } catch (ArithmeticException estouro) {
            throw new EstouroAritmeticoException("Soma de valores monetários excede o limite.");
        }
    }

    /** Subtração exata entre valores da mesma moeda (pode resultar em negativo). */
    public Dinheiro subtrair(Dinheiro outro) {
        exigirMesmaMoeda(outro);
        try {
            return new Dinheiro(Math.subtractExact(centavos, outro.centavos), moeda);
        } catch (ArithmeticException estouro) {
            throw new EstouroAritmeticoException("Subtração de valores monetários excede o limite.");
        }
    }

    /**
     * Multiplicação por um fator inteiro (quantidade de itens, número de competências) sem arredondamento.
     */
    public Dinheiro multiplicar(long fator) {
        try {
            return new Dinheiro(Math.multiplyExact(centavos, fator), moeda);
        } catch (ArithmeticException estouro) {
            throw new EstouroAritmeticoException("Multiplicação do valor monetário excede o limite.");
        }
    }

    /** Capacidade inicial limitada: o número de parcelas é regra de produto validada na borda (DTO). */
    private static final int CAPACIDADE_INICIAL_MAXIMA = 1024;

    /**
     * Divide o valor em parcelas iguais de centavos, com <b>toda a sobra na 1ª parcela</b> (ADR-0009):
     * R$ 100,00 em 3x = 33,34 + 33,33 + 33,33. A soma das parcelas é sempre igual ao total.
     *
     * <p>O domínio não impõe teto de parcelas (não é regra da ADR-0009): o limite é validado no DTO da
     * criação, na Fase 1. A capacidade inicial da lista é limitada só para uma entrada absurda não alocar
     * memória antes de qualquer validação de borda (a lista cresce sob demanda).</p>
     *
     * @param quantidade quantidade de parcelas, maior que zero
     * @throws DivisaoPorZeroException  quantidade zero
     * @throws ValorInvalidoException   quantidade negativa ou total negativo
     */
    public List<Dinheiro> dividirEmParcelas(int quantidade) {
        if (quantidade == 0) {
            throw new DivisaoPorZeroException("A quantidade de parcelas deve ser maior que zero.");
        }
        if (quantidade < 0) {
            throw new ValorInvalidoException("A quantidade de parcelas não pode ser negativa.");
        }
        if (centavos < 0L) {
            throw new ValorInvalidoException("Valor negativo não pode ser parcelado.");
        }
        long base = centavos / quantidade;
        long sobra = centavos % quantidade;
        List<Dinheiro> parcelas = new ArrayList<>(Math.min(quantidade, CAPACIDADE_INICIAL_MAXIMA));
        for (int parcela = 0; parcela < quantidade; parcela++) {
            parcelas.add(new Dinheiro(parcela == 0 ? base + sobra : base, moeda));
        }
        return List.copyOf(parcelas);
    }

    /**
     * Rateia o valor proporcionalmente aos pesos, por <b>maior resto</b> e, em empate, pela ordem dos itens
     * (ADR-0009, item 3). A soma das partes é sempre igual ao total e cada parte difere da divisão exata em no
     * máximo 1 centavo.
     *
     * <p>O produto intermediário usa {@link BigInteger} só para não estourar {@code long} antes da divisão; o
     * resultado de cada parte continua sendo um {@code long} de centavos validado.</p>
     *
     * @param pesos pesos não negativos (um por item), com soma maior que zero
     * @throws ValorInvalidoException   lista nula/vazia, peso nulo/negativo, soma dos pesos zero, item negativo
     *                                  ou total negativo
     * @throws EstouroAritmeticoException parte fora do intervalo de {@code long}
     */
    public List<Dinheiro> ratear(List<Long> pesos) {
        if (pesos == null || pesos.isEmpty()) {
            throw new ValorInvalidoException("Informe ao menos um item para o rateio.");
        }
        if (centavos < 0L) {
            throw new ValorInvalidoException("Valor negativo não pode ser rateado.");
        }
        BigInteger somaPesos = BigInteger.ZERO;
        for (Long peso : pesos) {
            if (peso == null || peso < 0L) {
                throw new ValorInvalidoException("Os pesos do rateio não podem ser nulos ou negativos.");
            }
            somaPesos = somaPesos.add(BigInteger.valueOf(peso));
        }
        if (somaPesos.signum() == 0) {
            throw new ValorInvalidoException("A soma dos pesos do rateio deve ser maior que zero.");
        }

        int totalItens = pesos.size();
        long[] partes = new long[totalItens];
        BigInteger[] restos = new BigInteger[totalItens];
        BigInteger total = BigInteger.valueOf(centavos);
        BigInteger distribuido = BigInteger.ZERO;

        for (int item = 0; item < totalItens; item++) {
            BigInteger produto = total.multiply(BigInteger.valueOf(pesos.get(item)));
            BigInteger parte = produto.divide(somaPesos);
            try {
                partes[item] = parte.longValueExact();
            } catch (ArithmeticException estouro) {
                throw new EstouroAritmeticoException("Parte do rateio fora do limite em centavos.");
            }
            restos[item] = produto.remainder(somaPesos);
            distribuido = distribuido.add(parte);
        }

        BigInteger sobraBig = total.subtract(distribuido);
        if (sobraBig.signum() < 0 || sobraBig.compareTo(BigInteger.valueOf(totalItens)) >= 0) {
            throw new IllegalStateException("Sobra de centavos incoerente no rateio: " + sobraBig);
        }
        int sobra = sobraBig.intValueExact();
        List<Integer> ordem = new ArrayList<>(totalItens);
        for (int item = 0; item < totalItens; item++) {
            ordem.add(item);
        }
        ordem.sort(Comparator.<Integer, BigInteger>comparing(item -> restos[item]).reversed()
            .thenComparingInt(item -> item));
        for (int posicao = 0; posicao < sobra; posicao++) {
            partes[ordem.get(posicao)]++;
        }

        List<Dinheiro> resultado = new ArrayList<>(totalItens);
        for (long parte : partes) {
            resultado.add(new Dinheiro(parte, moeda));
        }
        return List.copyOf(resultado);
    }

    /**
     * Formata para exibição em pt-BR: {@code R$ 1.234,56} (negativo: {@code -R$ 1.234,56}).
     *
     * <p>Formata a partir de {@link BigDecimal} — nunca de {@code double}. O espaço não separável que alguns
     * locales usam é normalizado para espaço comum, para a saída ser estável entre versões do JDK.</p>
     */
    public String formatar() {
        NumberFormat formato = NumberFormat.getCurrencyInstance(PT_BR);
        formato.setCurrency(java.util.Currency.getInstance(moeda.codigo()));
        formato.setMinimumFractionDigits(ESCALA);
        formato.setMaximumFractionDigits(ESCALA);
        String texto = formato.format(BigDecimal.valueOf(centavos, ESCALA));
        return texto.replace('\u00A0', ' ').replace('\u202F', ' ');
    }

    @Override
    public int compareTo(Dinheiro outro) {
        exigirMesmaMoeda(outro);
        return Long.compare(centavos, outro.centavos);
    }

    @Override
    public boolean equals(Object outro) {
        return outro instanceof Dinheiro valor && centavos == valor.centavos && moeda == valor.moeda;
    }

    @Override
    public int hashCode() {
        return Objects.hash(centavos, moeda);
    }

    @Override
    public String toString() {
        return formatar();
    }

    private void exigirMesmaMoeda(Dinheiro outro) {
        if (outro == null) {
            throw new ValorInvalidoException("Valor obrigatório para a operação.");
        }
        if (moeda != outro.moeda) {
            throw new MoedaIncompativelException("Operação entre moedas diferentes: "
                + moeda.codigo() + " e " + outro.moeda.codigo() + ".");
        }
    }
}
