package br.com.organizaai.backend.financas.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * Bloqueia {@code /api/financas/**} com a flag desligada (ADR-0002, RNF-15).
 *
 * <p>Roda como {@link HandlerInterceptor}, depois do {@code AutorizacaoFilter}: sem sessão a resposta
 * continua 401 e, com sessão, o módulo desligado responde o mesmo 404 de rota inexistente — não
 * revela que o módulo existe (RC-05/RC-06).</p>
 *
 * <p>Cobre os handlers mapeados. O que é decidido <b>antes</b> do handler (método/mídia não suportados, que o
 * {@code RequestMappingHandlerMapping} resolve sem executar interceptor) é coberto por
 * {@link ModuloFinancasErrosResolver} — juntos fecham o vazamento de 405/415 (R7).</p>
 */
@Component
public class ModuloFinancasInterceptor implements HandlerInterceptor {

    private final FinancasDesligado desligado;

    public ModuloFinancasInterceptor(FinancasDesligado desligado) {
        this.desligado = desligado;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws IOException {
        if (!desligado.bloqueado()) {
            return true;
        }
        desligado.escrever404(request, response);
        return false;
    }
}
