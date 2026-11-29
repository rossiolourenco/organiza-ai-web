package br.com.organizaai.backend.financas.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Configuração MVC do módulo Finanças: guard da feature flag em todas as rotas, limite de corpo e rate limit das
 * escritas, e a correção de 405/415 com o módulo desligado.
 *
 * <p>Ordem dos interceptores = ordem de registro: flag (404) antes do limite de corpo (413) e do rate limit (429)
 * — com o módulo desligado a resposta é 404, nenhuma cota é consumida e um corpo gigante não vaza o caminho.
 * Novas rotas sob {@code /api/financas/**} já nascem protegidas, sem checagem no controller.</p>
 */
@Configuration(proxyBeanMethods = false)
public class FinancasWebConfig implements WebMvcConfigurer {

    private final ModuloFinancasInterceptor moduloFinancas;
    private final LimiteCorpoFinancasInterceptor limiteCorpo;
    private final LimiteEscritasFinancasInterceptor limiteEscritas;
    private final ModuloFinancasErrosResolver errosDoModulo;

    public FinancasWebConfig(ModuloFinancasInterceptor moduloFinancas,
                             LimiteCorpoFinancasInterceptor limiteCorpo,
                             LimiteEscritasFinancasInterceptor limiteEscritas,
                             FinancasDesligado desligado) {
        this.moduloFinancas = moduloFinancas;
        this.limiteCorpo = limiteCorpo;
        this.limiteEscritas = limiteEscritas;
        this.errosDoModulo = new ModuloFinancasErrosResolver(desligado);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // A raiz e os subcaminhos: uma rota futura em /api/financas não pode escapar do guard.
        registry.addInterceptor(moduloFinancas)
            .addPathPatterns("/api/financas", "/api/financas/**");
        registry.addInterceptor(limiteCorpo)
            .addPathPatterns("/api/financas", "/api/financas/**");
        registry.addInterceptor(limiteEscritas)
            .addPathPatterns("/api/financas", "/api/financas/**");
    }

    /**
     * Coloca o resolver do módulo antes dos resolvers padrão do MVC: ele só trata 405/415 em rota financeira com
     * a flag desligada e devolve {@code null} nos demais casos, então o {@code ErrosApi} continua respondendo o
     * resto (inclusive 405/415 com a flag ligada).
     */
    @Override
    public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
        resolvers.add(0, errosDoModulo);
    }
}
