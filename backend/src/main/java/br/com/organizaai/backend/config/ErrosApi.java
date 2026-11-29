package br.com.organizaai.backend.config;

import br.com.organizaai.backend.security.RequisicaoInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.List;

/**
 * Tratamento central dos erros da API em Problem Details (ADR-0007).
 * O handler padrão do Spring Boot não é ligado: os casos conhecidos têm handler explícito
 * para garantir {@code message} e {@code code} em toda resposta.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ErrosApi {
    private static final Logger log = LoggerFactory.getLogger(ErrosApi.class);

    private final RequisicaoInfo requisicao;

    public ErrosApi(RequisicaoInfo requisicao) {
        this.requisicao = requisicao;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validacao(MethodArgumentNotValidException e) {
        List<ProblemasApi.CampoErro> campos = new ArrayList<>();
        e.getBindingResult().getFieldErrors().forEach(erro ->
            campos.add(new ProblemasApi.CampoErro(erro.getField(), mensagem(erro.getDefaultMessage()))));
        e.getBindingResult().getGlobalErrors().forEach(erro ->
            campos.add(new ProblemasApi.CampoErro("_global", mensagem(erro.getDefaultMessage()))));
        return respostaValidacao(campos);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> validacaoDeParametros(HandlerMethodValidationException e) {
        if (e.getStatusCode().is5xxServerError()) {
            return erroInterno(e);
        }
        List<ProblemasApi.CampoErro> campos = new ArrayList<>();
        for (var resultado : e.getParameterValidationResults()) {
            String nome = resultado.getMethodParameter().getParameterName();
            String campo = nome == null || nome.isBlank() ? "_global" : nome;
            for (var erro : resultado.getResolvableErrors()) {
                campos.add(new ProblemasApi.CampoErro(campo, mensagem(erro.getDefaultMessage())));
            }
        }
        for (var erro : e.getCrossParameterValidationResults()) {
            campos.add(new ProblemasApi.CampoErro("_global", mensagem(erro.getDefaultMessage())));
        }
        return respostaValidacao(campos);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> naoEncontrado(NoResourceFoundException e) {
        return ProblemasApi.resposta(ProblemasApi.criar(404, "NAO_ENCONTRADO",
            "Recurso não encontrado."), e.getHeaders());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> metodoNaoPermitido(HttpRequestMethodNotSupportedException e) {
        return ProblemasApi.resposta(ProblemasApi.criar(405, "METODO_NAO_PERMITIDO",
            "Método não permitido para esta rota."), e.getHeaders());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemDetail> midiaNaoSuportada(HttpMediaTypeNotSupportedException e) {
        return ProblemasApi.resposta(ProblemasApi.criar(415, "MIDIA_NAO_SUPORTADA",
            "Envie o conteúdo como application/json."), e.getHeaders());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> invalido(IllegalArgumentException e) {
        String mensagem = e instanceof NumberFormatException || e.getMessage() == null || e.getMessage().isBlank()
            ? "Dados inválidos." : e.getMessage();
        return ProblemasApi.resposta(ProblemasApi.criar(400, "REQUISICAO_INVALIDA", mensagem));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> requisicaoInvalida(Exception e) {
        return ProblemasApi.resposta(ProblemasApi.criar(400, "REQUISICAO_INVALIDA", "Requisição inválida."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> conflito(DataIntegrityViolationException e) {
        return ProblemasApi.resposta(ProblemasApi.criar(409, "CONFLITO",
            "Registro duplicado ou associação inválida."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> status(ResponseStatusException e) {
        int status = e.getStatusCode().value();
        if (status >= 500) {
            return erroInterno(e);
        }
        String mensagem = e.getReason() == null || e.getReason().isBlank()
            ? "Operação não permitida." : e.getReason();
        return ProblemasApi.resposta(ProblemasApi.criar(status, ProblemasApi.codigoPadrao(status), mensagem),
            e.getHeaders());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> inesperado(Exception e) {
        return erroInterno(e);
    }

    private ResponseEntity<ProblemDetail> respostaValidacao(List<ProblemasApi.CampoErro> campos) {
        ProblemDetail problema = ProblemasApi.criar(400, "DADOS_INVALIDOS", "Dados inválidos",
            "Confira os campos informados.");
        ProblemasApi.adicionarCampos(problema, campos);
        return ProblemasApi.resposta(problema);
    }

    private ResponseEntity<ProblemDetail> erroInterno(Exception e) {
        String correlacao = requisicao.correlacao();
        log.error("Erro interno não tratado [correlationId={}]", correlacao, e);
        ProblemDetail problema = ProblemasApi.criar(500, "ERRO_INTERNO",
            "Erro interno. Tente novamente mais tarde.");
        ProblemasApi.adicionarCorrelacao(problema, correlacao);
        return ProblemasApi.resposta(problema);
    }

    private static String mensagem(String mensagem) {
        return mensagem == null || mensagem.isBlank() ? "Valor inválido." : mensagem;
    }
}
