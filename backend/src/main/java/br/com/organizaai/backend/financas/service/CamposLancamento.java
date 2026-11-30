package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Defesa de entrada compartilhada dos lançamentos, das transferências e do ajuste de saldo (F1-T03/F1-T04/F1-T07).
 *
 * <p>A borda valida com Bean Validation; o serviço repete as regras para chamadas internas com o mesmo contrato de
 * erro ({@code VALOR_INVALIDO} com {@code errors[]}, ADR-0007). Lançamento de receita/despesa, cada perna de
 * transferência e o ajuste usam exatamente os mesmos limites e mensagens de descrição, centavos, data e observação
 * (D78/D120), então a implementação vive aqui em vez de duplicada nos serviços — no espírito de
 * {@link RetratoLancamento}.</p>
 */
final class CamposLancamento {

    /** Mesmo limite do DTO/coluna: defesa em profundidade para chamadas internas. */
    private static final int DESCRICAO_MAXIMA = 200;

    /** Mesmo limite da observação (coluna TEXT; limite de contrato/abuso). */
    private static final int OBSERVACAO_MAXIMA = 2000;

    /** Caracteres que a descrição não pode ter (mesma defesa das contas/categorias/lançamentos). */
    private static final Pattern DESCRICAO_INVALIDA =
        Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /**
     * Caracteres que a observação não pode ter: controle (exceto \n, \t e \r), invisíveis e `<`/`>` — é devolvida
     * crua para web/app e não pode virar HTML (mesma defesa da descrição).
     */
    private static final Pattern OBSERVACAO_INVALIDA =
        Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /** Descrição precisa ter conteúdo real: ao menos uma letra ou número. */
    private static final Pattern TEXTO_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    private CamposLancamento() {
    }

    /** Descrição até 200, NFC, sem controle/invisíveis/`<`/`>` e com ao menos uma letra/número. */
    static String descricao(String descricao) {
        String limpo = descricao == null ? ""
            : Normalizer.normalize(descricao, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty() || limpo.length() > DESCRICAO_MAXIMA) {
            throw valorInvalido("descricao", "Descrição obrigatória, até 200 caracteres.");
        }
        if (DESCRICAO_INVALIDA.matcher(limpo).find()) {
            throw valorInvalido("descricao",
                "Descrição não pode conter caracteres invisíveis, de controle, '<' ou '>'.");
        }
        if (!TEXTO_UTIL.matcher(limpo).find()) {
            throw valorInvalido("descricao", "Descrição deve ter ao menos uma letra ou número.");
        }
        return limpo;
    }

    /** Centavos estritamente inteiros, positivos e dentro do teto de negócio (ADR-0003, RN-012). */
    static long centavos(JsonNode valor) {
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong()
            || valor.longValue() <= 0 || valor.longValue() > LimiteValorLancamento.TETO_CENTAVOS) {
            throw valorInvalido("valorCentavos", "Informe o valor em centavos inteiros, maior que zero e até"
                + " R$ 100.000.000.000,00.");
        }
        return valor.longValue();
    }

    /** Data obrigatória no calendário ISO (ano 0001–9999). */
    static LocalDate data(LocalDate data, String campo) {
        if (data == null) {
            throw valorInvalido(campo, "Data obrigatória.");
        }
        if (data.getYear() < 1 || data.getYear() > 9999) {
            throw valorInvalido(campo, "Data deve estar entre 0001-01-01 e 9999-12-31.");
        }
        return data;
    }

    /** Data opcional: nula é aceita; presente passa pela mesma faixa da obrigatória. */
    static LocalDate dataOpcional(LocalDate data, String campo) {
        return data == null ? null : data(data, campo);
    }

    /** Observação opcional, até 2000, NFC, sem controle (exceto \n/\t/\r), invisíveis ou `<`/`>` (D78). */
    static String observacao(String observacao) {
        if (observacao == null) {
            return null;
        }
        String limpo = Normalizer.normalize(observacao, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty()) {
            return null;
        }
        if (limpo.length() > OBSERVACAO_MAXIMA) {
            throw valorInvalido("observacao", "Observação deve ter até 2000 caracteres.");
        }
        if (OBSERVACAO_INVALIDA.matcher(limpo).find()) {
            throw valorInvalido("observacao",
                "Observação não pode conter caracteres de controle, invisíveis, '<' ou '>'.");
        }
        return limpo;
    }

    /** Erro de entrada com campo, para o serviço manter o mesmo {@code errors[]} da borda (ADR-0007). */
    static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }
}
