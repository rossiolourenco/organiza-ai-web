package br.com.organizaai.backend;

import br.com.organizaai.backend.security.RequisicaoInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Complemento dos testes de correlação (RC-15), sem contexto Spring. */
class RequisicaoInfoCorrelacaoTests {

    private final RequisicaoInfo info = new RequisicaoInfo();

    @AfterEach
    void limparContexto() {
        RequestContextHolder.resetRequestAttributes();
    }

    private MockHttpServletRequest requisicao(String correlationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (correlationId != null) {
            request.addHeader("X-Correlation-Id", correlationId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    @Test
    @DisplayName("RC-15 — UUID malformado de 36 caracteres é ignorado e gera UUID novo")
    void rc15UuidMalformadoDe36CaracteresEhIgnorado() {
        String malformado = "12345678-1234-1234-1234-12345678901z";
        assertEquals(36, malformado.length());
        MockHttpServletRequest request = requisicao(malformado);

        String correlacao = info.correlacao();

        assertNotEquals(malformado, correlacao);
        assertDoesNotThrow(() -> UUID.fromString(correlacao));
        assertNotEquals(malformado, request.getAttribute("correlacao"),
            "o valor inválido não pode ser armazenado na requisição");
    }

    @Test
    @DisplayName("RC-15 — valor sem hífens e header em branco são ignorados")
    void rc15SemHifensEBrancoSaoIgnorados() {
        String semHifens = "12345678123412341234123456789012";
        requisicao(semHifens);
        String primeiro = info.correlacao();
        assertNotEquals(semHifens, primeiro);
        assertDoesNotThrow(() -> UUID.fromString(primeiro));

        RequestContextHolder.resetRequestAttributes();
        requisicao("   ");
        String segundo = info.correlacao();
        assertDoesNotThrow(() -> UUID.fromString(segundo));
    }

    @Test
    @DisplayName("RC-15 — UUID válido em maiúsculas é normalizado e reutilizado na mesma requisição")
    void rc15UuidValidoEhNormalizadoECacheado() {
        String uuid = UUID.randomUUID().toString();
        requisicao(uuid.toUpperCase());
        String primeira = info.correlacao();
        String segunda = info.correlacao();

        assertEquals(uuid, primeira);
        assertEquals(primeira, segunda);
    }
}
