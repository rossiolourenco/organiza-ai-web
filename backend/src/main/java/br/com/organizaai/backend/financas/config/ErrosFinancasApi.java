package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.config.ProblemasApi;
import br.com.organizaai.backend.financas.dominio.ErroDominio;
import br.com.organizaai.backend.financas.dominio.MuitasRequisicoesException;
import br.com.organizaai.backend.security.RequisicaoInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * Handler do módulo Finanças para {@link ErroDominio}. Fica no módulo (e não no núcleo)
 * para preservar a regra de dependência da ARQUITETURA §2: o núcleo nunca importa {@code financas}.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ErrosFinancasApi {
    private static final Logger log = LoggerFactory.getLogger(ErrosFinancasApi.class);

    private final RequisicaoInfo requisicao;

    public ErrosFinancasApi(RequisicaoInfo requisicao) {
        this.requisicao = requisicao;
    }

    @ExceptionHandler(ErroDominio.class)
    ResponseEntity<ProblemDetail> dominio(ErroDominio e) {
        int status = e.status();
        if (status < 400 || status >= 500) {
            return erroInterno(e);
        }
        ProblemDetail problema = ProblemasApi.criar(status, e.codigo(), e.titulo(), mensagem(e),
            ProblemasApi.instanceAtual());
        List<ProblemasApi.CampoErro> campos = e.campos().stream()
            .map(campo -> new ProblemasApi.CampoErro(campo.campo(), campo.mensagem()))
            .toList();
        ProblemasApi.adicionarCampos(problema, campos);
        if (e instanceof MuitasRequisicoesException muitas) {
            // O 429 da ação em lote nasce no controller (cota por item), não no interceptor: reproduz o header
            // do rate limit para o cliente saber quando tentar de novo (DD-02).
            HttpHeaders headers = new HttpHeaders();
            headers.set("Retry-After", Long.toString(muitas.retryAfterSegundos()));
            return ProblemasApi.resposta(problema, headers);
        }
        return ProblemasApi.resposta(problema);
    }

    private ResponseEntity<ProblemDetail> erroInterno(ErroDominio e) {
        String correlacao = requisicao.correlacao();
        log.error("Erro de domínio com status inválido [codigo={}, status={}, correlationId={}]",
            e.codigo(), e.status(), correlacao, e);
        ProblemDetail problema = ProblemasApi.criar(500, "ERRO_INTERNO",
            "Erro interno. Tente novamente mais tarde.");
        ProblemasApi.adicionarCorrelacao(problema, correlacao);
        return ProblemasApi.resposta(problema);
    }

    private static String mensagem(ErroDominio e) {
        return e.getMessage() == null || e.getMessage().isBlank()
            ? "Operação não permitida." : e.getMessage();
    }
}
