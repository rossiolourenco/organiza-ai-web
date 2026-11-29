package br.com.organizaai.backend.financas.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registra o guard da feature flag em todas as rotas financeiras. Novas rotas sob
 * {@code /api/financas/**} já nascem protegidas, sem precisar de checagem no controller.
 */
@Configuration(proxyBeanMethods = false)
public class FinancasWebConfig implements WebMvcConfigurer {

    private final ModuloFinancasInterceptor moduloFinancas;

    public FinancasWebConfig(ModuloFinancasInterceptor moduloFinancas) {
        this.moduloFinancas = moduloFinancas;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // A raiz e os subcaminhos: uma rota futura em /api/financas não pode escapar do guard.
        registry.addInterceptor(moduloFinancas)
            .addPathPatterns("/api/financas", "/api/financas/**");
    }
}
