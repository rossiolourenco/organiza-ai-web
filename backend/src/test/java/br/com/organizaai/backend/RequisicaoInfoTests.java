package br.com.organizaai.backend;

import br.com.organizaai.backend.security.RequisicaoInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RequisicaoInfoTests {

    private final RequisicaoInfo info = new RequisicaoInfo();

    @AfterEach
    void limparContexto() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void requisicao(String correlationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (correlationId != null) {
            request.addHeader("X-Correlation-Id", correlationId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void semHeaderGeraUuid() {
        requisicao(null);
        String id = info.correlacao();
        assertNotNull(id);
        assertDoesNotThrow(() -> UUID.fromString(id));
    }

    @Test
    void headerComUuidValidoEhReutilizadoEmMinusculas() {
        String uuid = UUID.randomUUID().toString();
        requisicao(uuid.toUpperCase());
        assertEquals(uuid, info.correlacao());
    }

    @Test
    void headerInvalidoEhIgnoradoEGeraUuidNovo() {
        requisicao("abc");
        String id = info.correlacao();
        assertNotEquals("abc", id);
        assertDoesNotThrow(() -> UUID.fromString(id));
    }

    @Test
    void headerMaiorQue36CaracteresEhIgnorado() {
        requisicao("a".repeat(37));
        String id = info.correlacao();
        assertDoesNotThrow(() -> UUID.fromString(id));
    }

    @Test
    void correlacaoEhCacheadaPorRequisicao() {
        requisicao("abc");
        String primeiro = info.correlacao();
        String segundo = info.correlacao();
        assertEquals(primeiro, segundo);
    }

    @Test
    void ipComXForwardedForLongoEhLimitadoA45Caracteres() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "a".repeat(80) + ", 203.0.113.10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        String ip = info.ip();

        assertNotNull(ip);
        assertEquals(45, ip.length(), "auditoria_financeira.ip é VARCHAR(45)");
    }
}
