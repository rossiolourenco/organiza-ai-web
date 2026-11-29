package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.FeatureFlagFinancas;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * F0-T03/RC-11 — interpretação da flag {@code app.modulos.financas.habilitado}: vazio desliga sem
 * derrubar o boot; valor não reconhecido falha a inicialização com mensagem clara.
 */
class FeatureFlagFinancasTests {

    /** Mesma configuração da aplicação: {@code @Value} resolvido pelo placeholder do Boot. */
    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
        .withUserConfiguration(FeatureFlagFinancas.class);

    @Test
    @DisplayName("RC-11 — ausente, vazio, espaços ou só NBSP equivale a false")
    void vazioEquivaleAFalse() {
        assertFalse(new FeatureFlagFinancas(null).habilitado());
        assertFalse(new FeatureFlagFinancas("").habilitado());
        assertFalse(new FeatureFlagFinancas("   ").habilitado());
        assertFalse(new FeatureFlagFinancas("\u00A0").habilitado(), "NBSP não é trim() nem isBlank()");
        assertFalse(new FeatureFlagFinancas(" \u00A0 ").habilitado());
    }

    @Test
    @DisplayName("RC-11 — propriedade ausente usa o default false")
    void ausenteUsaDefaultFalse() {
        contexto.run(ctx -> {
            assertNull(ctx.getStartupFailure(), "ausência da propriedade não pode impedir o boot");
            assertFalse(ctx.getBean(FeatureFlagFinancas.class).habilitado());
        });
    }

    @Test
    @DisplayName("RC-11 — true/false são aceitos sem diferenciar caixa e com espaços nas pontas")
    void valoresReconhecidos() {
        assertTrue(new FeatureFlagFinancas("true").habilitado());
        assertTrue(new FeatureFlagFinancas(" TRUE ").habilitado());
        assertFalse(new FeatureFlagFinancas("false").habilitado());
        assertFalse(new FeatureFlagFinancas(" FALSE ").habilitado());
    }

    @Test
    @DisplayName("RC-11 — valor não reconhecido falha com mensagem que aponta a propriedade e a variável")
    void valorInvalidoFalha() {
        for (String invalido : List.of("yes", "verdadeiro", "1", "on")) {
            var erro = assertThrows(IllegalStateException.class, () -> new FeatureFlagFinancas(invalido));
            assertTrue(erro.getMessage().contains(FeatureFlagFinancas.PROPRIEDADE), erro.getMessage());
            assertTrue(erro.getMessage().contains(FeatureFlagFinancas.VARIAVEL), erro.getMessage());
        }
    }

    @Test
    @DisplayName("RC-11 — propriedade vazia no Spring não derruba o boot e resulta em false")
    void propriedadeVaziaNaoDerrubaOBoot() {
        contexto.withPropertyValues(FeatureFlagFinancas.PROPRIEDADE + "=")
            .run(ctx -> {
                assertNull(ctx.getStartupFailure(), "valor vazio não pode impedir o boot");
                assertFalse(ctx.getBean(FeatureFlagFinancas.class).habilitado());
            });
        contexto.withPropertyValues(FeatureFlagFinancas.PROPRIEDADE + "=   ")
            .run(ctx -> {
                assertNull(ctx.getStartupFailure(), "valor em branco não pode impedir o boot");
                assertFalse(ctx.getBean(FeatureFlagFinancas.class).habilitado());
            });
    }

    @Test
    @DisplayName("RC-11 — valor inválido no Spring impede o boot (fail closed e barulhento)")
    void propriedadeInvalidaFalhaOBoot() {
        contexto.withPropertyValues(FeatureFlagFinancas.PROPRIEDADE + "=yes")
            .run(ctx -> {
                assertNotNull(ctx.getStartupFailure(), "valor inválido deve impedir o boot");
                assertTrue(mensagens(ctx.getStartupFailure()).contains(FeatureFlagFinancas.PROPRIEDADE),
                    mensagens(ctx.getStartupFailure()));
            });
    }

    private static String mensagens(Throwable erro) {
        StringBuilder texto = new StringBuilder();
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            texto.append(atual.getMessage()).append('\n');
        }
        return texto.toString();
    }
}
