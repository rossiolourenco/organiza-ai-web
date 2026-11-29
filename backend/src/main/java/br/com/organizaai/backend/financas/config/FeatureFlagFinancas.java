package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.config.ModuloHabilitado;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ponto único de leitura da feature flag do módulo Finanças (ADR-0002, RNF-15).
 *
 * <p>O valor é lido uma vez na inicialização e o bean é imutável: ligar ou desligar o módulo exige
 * reinício do backend, o que mantém a decisão auditável e igual em todo o processo.</p>
 *
 * <p>Regras de configuração (RC-11): valor ausente, vazio ou só com espaços equivale a {@code false};
 * valor não reconhecido falha a inicialização com mensagem explícita, em vez de desligar o módulo em
 * silêncio ou derrubar o boot sem explicação.</p>
 */
@Component
public class FeatureFlagFinancas implements ModuloHabilitado {

    public static final String MODULO = "financas";
    public static final String PROPRIEDADE = "app.modulos.financas.habilitado";
    public static final String VARIAVEL = "MODULOS_FINANCAS_HABILITADO";

    private final boolean habilitado;

    public FeatureFlagFinancas(@Value("${" + PROPRIEDADE + ":false}") String valor) {
        this.habilitado = interpretar(valor);
    }

    @Override
    public String id() {
        return MODULO;
    }

    @Override
    public boolean habilitado() {
        return habilitado;
    }

    static boolean interpretar(String valor) {
        // strip()/isBlank() usam Character.isWhitespace, que não cobre NBSP (U+00A0);
        // normalizar explicitamente para que só NBSP também conte como vazio.
        String texto = valor == null ? "" : valor.replace('\u00A0', ' ').strip();
        if (texto.isBlank()) {
            return false;
        }
        if (texto.equalsIgnoreCase("true")) {
            return true;
        }
        if (texto.equalsIgnoreCase("false")) {
            return false;
        }
        throw new IllegalStateException("Valor inválido para " + PROPRIEDADE + ": '" + valor
            + "'. Use true ou false (variável " + VARIAVEL + ").");
    }
}
