package br.com.organizaai.backend.financas.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;

/**
 * Fecha o vazamento de 405/415 com a flag desligada (R7): responde o mesmo 404 do guard.
 *
 * <p>O {@code RequestMappingHandlerMapping} decide método/mídia <b>antes</b> de montar o handler e de rodar o
 * {@link ModuloFinancasInterceptor}; por isso um {@code POST /api/financas/espaco} (rota só GET) ou um
 * {@code Content-Type} inválido caíam no 405/415 do {@code ErrosApi} e revelavam que o caminho existia. Este
 * resolver é adicionado ao início da cadeia de exceções do MVC por
 * {@code WebMvcConfigurer.extendHandlerExceptionResolvers} (ver {@link FinancasWebConfig}) e só age nos dois
 * casos e com o módulo desligado; nos demais devolve {@code null}, e o {@code ErrosApi} responde 405/415 como
 * sempre (inclusive com os headers {@code Allow}/{@code Accept}).</p>
 *
 * <p>Não é um bean de propósito: a lista de resolvers do MVC é montada por {@code WebMvcConfigurationSupport} e
 * um bean avulso de {@link HandlerExceptionResolver} também seria notado pelo {@code DispatcherServlet}; manter
 * uma única via de registro evita depender da ordem entre dois caminhos.</p>
 *
 * <p>Com o módulo desligado o 404 não leva {@code Allow}/{@code Accept} nem qualquer diferença em relação ao 404
 * de rota inexistente (RC-07).</p>
 */
public class ModuloFinancasErrosResolver implements HandlerExceptionResolver {

    private final FinancasDesligado desligado;

    public ModuloFinancasErrosResolver(FinancasDesligado desligado) {
        this.desligado = desligado;
    }

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler,
                                         Exception ex) {
        boolean decididoAntesDoHandler = ex instanceof HttpRequestMethodNotSupportedException
            || ex instanceof HttpMediaTypeNotSupportedException;
        if (!decididoAntesDoHandler || !desligado.bloqueado() || !desligado.ehRotaFinanceira(request)) {
            return null;
        }
        try {
            desligado.escrever404(request, response);
        } catch (IOException falha) {
            // Cliente interrompeu a conexão: não há o que responder; encerra o tratamento.
            return new ModelAndView();
        }
        // ModelAndView vazio = resolvido; o DispatcherServlet não chama o próximo resolver.
        return new ModelAndView();
    }
}
