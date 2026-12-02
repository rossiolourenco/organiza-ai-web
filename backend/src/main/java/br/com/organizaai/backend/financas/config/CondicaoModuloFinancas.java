package br.com.organizaai.backend.financas.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Condição dos beans de infraestrutura do módulo Finanças (agendador e job de expurgo) — F1-T03/ADR-0012.
 *
 * <p>Usa o <b>mesmo parser</b> da {@code FeatureFlagFinancas.interpretar} em vez do
 * {@code @ConditionalOnProperty(havingValue = "true")}, que é textual e deixava passar {@code TRUE} (maiúsculas)
 * e {@code " true "} (espaços) como desligado: o módulo ligava, mas o job nunca era criado. A interpretação é a
 * do {@code FeatureFlagFinancas}: ausente/vazio/espaços = {@code false}, {@code true}/{@code false} sem
 * diferenciar caixa, valor inválido falha a inicialização com a mensagem explícita (RC-11) em vez de decidir em
 * silêncio.</p>
 */
public class CondicaoModuloFinancas implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String valor = context.getEnvironment()
            .getProperty(FeatureFlagFinancas.PROPRIEDADE, "false");
        return FeatureFlagFinancas.interpretar(valor);
    }
}
