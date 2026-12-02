package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService;
import br.com.organizaai.backend.financas.service.TransacaoFalsa;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * F1-T03/ADR-0012 — o agendador e o job de expurgo só existem com a feature flag ligada.
 *
 * <p>Além do {@code @EnableScheduling} condicional ({@link FinancasAgendamentoConfig}), o próprio bean do job é
 * condicional: com o módulo desligado não há trilha para expurgar e nenhum {@code @Scheduled} é registrado. A
 * condição usa o parser da {@link FeatureFlagFinancas}, então {@code TRUE} e {@code " true "} (as formas que o
 * {@code @ConditionalOnProperty} textual não reconhecia) precisam ligar o módulo e criar o job. O teste usa o
 * {@code ApplicationContextRunner} (sem subir a aplicação inteira) e o serviço não é exercitado.</p>
 */
class ExpurgoPiiAuditoriaJobTests {

    /** Serviço com dependências nulas: o teste só verifica a existência do bean do job. */
    @Configuration(proxyBeanMethods = false)
    @Import(ExpurgoPiiAuditoriaJob.class)
    static class JobConfig {

        @Bean
        ExpurgoPiiAuditoriaService expurgoDeTeste() {
            return new ExpurgoPiiAuditoriaService(null, null, new TransacaoFalsa());
        }
    }

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
        .withUserConfiguration(FinancasAgendamentoConfig.class, JobConfig.class);

    @Test
    @DisplayName("ADR-0012 — com a flag ligada (true/TRUE/espaços) o agendador e o job são criados")
    void flagLigadaCriaOJob() {
        for (String valor : new String[] {"true", "TRUE", " true "}) {
            contexto.withPropertyValues("app.modulos.financas.habilitado=" + valor)
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(FinancasAgendamentoConfig.class).size(),
                        "agendador criado com a flag '" + valor + "'");
                    assertEquals(1, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size(),
                        "job criado com a flag '" + valor + "'");
                });
        }
    }

    @Test
    @DisplayName("ADR-0012 — com a flag desligada (false/FALSE) ou ausente não existe job de expurgo")
    void flagDesligadaNaoCriaOJob() {
        for (String valor : new String[] {"false", "FALSE", " false "}) {
            contexto.withPropertyValues("app.modulos.financas.habilitado=" + valor)
                .run(ctx -> {
                    assertEquals(0, ctx.getBeansOfType(FinancasAgendamentoConfig.class).size(),
                        "agendador ausente com a flag '" + valor + "'");
                    assertEquals(0, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size(),
                        "job ausente com a flag '" + valor + "'");
                });
        }
        contexto.run(ctx -> {
            assertEquals(0, ctx.getBeansOfType(FinancasAgendamentoConfig.class).size());
            assertEquals(0, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size());
        });
    }
}
