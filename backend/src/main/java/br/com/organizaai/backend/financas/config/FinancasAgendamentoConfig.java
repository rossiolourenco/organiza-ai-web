package br.com.organizaai.backend.financas.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Liga o agendador do módulo Finanças apenas com a feature flag (F1-T03, ADR-0012).
 *
 * <p>É o primeiro {@code @Scheduled} do módulo; sem a flag não há dado financeiro para o expurgo de PII e o job
 * não deve rodar. O núcleo não importa {@code financas}: o agendador e o job vivem no pacote do módulo.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.modulos.financas.habilitado", havingValue = "true")
public class FinancasAgendamentoConfig {
}
