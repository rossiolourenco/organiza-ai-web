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
 * F1-T03/ADR-0012 — o job de expurgo só existe com a feature flag ligada.
 *
 * <p>Além do {@code @EnableScheduling} condicional ({@code FinancasAgendamentoConfig}), o próprio bean do job é
 * condicional: com o módulo desligado não há trilha para expurgar e nenhum {@code @Scheduled} é registrado. O
 * teste usa o {@code ApplicationContextRunner} (sem subir a aplicação inteira) e o serviço não é exercitado.</p>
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
        .withUserConfiguration(JobConfig.class);

    @Test
    @DisplayName("ADR-0012 — com a flag ligada o job é criado")
    void flagLigadaCriaOJob() {
        contexto.withPropertyValues("app.modulos.financas.habilitado=true")
            .run(ctx -> assertEquals(1, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size()));
    }

    @Test
    @DisplayName("ADR-0012 — com a flag desligada (ou ausente) não existe job de expurgo")
    void flagDesligadaNaoCriaOJob() {
        contexto.withPropertyValues("app.modulos.financas.habilitado=false")
            .run(ctx -> assertEquals(0, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size()));
        contexto.run(ctx -> assertEquals(0, ctx.getBeansOfType(ExpurgoPiiAuditoriaJob.class).size()));
    }
}
