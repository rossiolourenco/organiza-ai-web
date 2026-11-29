package br.com.organizaai.backend.financas.dominio;

/**
 * Moeda ISO 4217 usada nos valores monetários do módulo Finanças (ADR-0003).
 *
 * <p>{@link #BRL} é o padrão do espaço financeiro ({@code espacos.moeda_padrao DEFAULT 'BRL'}) e a única moeda
 * usada até a Fase 4 — os outros códigos existem para o tipo ser honesto (valor sempre acompanhado da moeda) e
 * para a incompatibilidade entre moedas ser detectável; multi-moeda (cotação por lançamento) é decisão da
 * Fase 4. O código é o nome do enum, em maiúsculas, como no banco ({@code CHAR(3)}).</p>
 *
 * <p>Java puro: sem Spring, JPA ou Jackson ({@code ArquiteturaModulosTests}).</p>
 */
public enum Moeda {

    /** Real brasileiro — moeda padrão do espaço. */
    BRL,

    /** Dólar dos Estados Unidos (Fase 4). */
    USD,

    /** Euro (Fase 4). */
    EUR;

    /** Moeda padrão enquanto o espaço não configura outra (ADR-0003, ADR-0005). */
    public static Moeda padrao() {
        return BRL;
    }

    /** Código ISO 4217 (o próprio nome do enum). */
    public String codigo() {
        return name();
    }

    /**
     * Converte o código vindo do banco/JSON. Estrito de propósito: só o código exato do enum é aceito — caixa
     * diferente, espaço ou código desconhecido falham alto em vez de virar "BRL" em silêncio.
     *
     * @throws MoedaInvalidaException código nulo, vazio ou não suportado
     */
    public static Moeda de(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            throw new MoedaInvalidaException("Moeda obrigatória.");
        }
        for (Moeda moeda : values()) {
            if (moeda.codigo().equals(codigo)) {
                return moeda;
            }
        }
        throw new MoedaInvalidaException("Moeda não suportada. Use um código ISO 4217 conhecido.");
    }
}
