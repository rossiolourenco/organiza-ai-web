package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroCriacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroResponse;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
import br.com.organizaai.backend.financas.service.LancamentoFinanceiroService;
import br.com.organizaai.backend.security.UsuarioAtual;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Lançamentos de receita/despesa do espaço ativo (RF-030/031/033, F1-T03).
 *
 * <p>Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag
 * ({@code /api/financas/**}), pelo limite de corpo e pelo rate limit das escritas. Nenhum id de espaço/usuário
 * vem do cliente: o espaço é resolvido pela sessão ({@link EspacoPessoalService}, criado no primeiro acesso ao
 * módulo) e o repositório filtra por ele — lançamento/conta/categoria de outro espaço é 404, igual a
 * inexistente.</p>
 *
 * <p>A criação usa {@link IdempotenciaFinanceira} (RN-100/101): {@code Idempotency-Key} é obrigatória, o mesmo
 * envio devolve exatamente o mesmo 201/corpo/{@code Location} e conteúdo diferente com a mesma chave é 422. O
 * corpo é devolvido como {@link JsonNode} porque no replay ele vem da resposta gravada, não de uma entidade
 * recém-criada.</p>
 */
@RestController
@RequestMapping("/api/financas/lancamentos")
public class LancamentoFinanceiroController {

    /** Operação no hash da idempotência: a mesma chave em outra operação não é replay (RN-101). */
    static final String OPERACAO_CRIAR = "lancamentos.criar";

    private final LancamentoFinanceiroService lancamentos;
    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final UsuarioAtual atual;

    public LancamentoFinanceiroController(LancamentoFinanceiroService lancamentos, EspacoPessoalService espacos,
                                          IdempotenciaFinanceira idempotencia, UsuarioAtual atual) {
        this.lancamentos = lancamentos;
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.atual = atual;
    }

    /** Lista os lançamentos do espaço, mais recentes primeiro (data desc, id desc). */
    @GetMapping
    public List<LancamentoFinanceiroResponse> listar() {
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        return lancamentos.listar(usuarioId, espacoId).stream()
            .map(LancamentoFinanceiroResponse::de)
            .toList();
    }

    @GetMapping("/{id}")
    public LancamentoFinanceiroResponse buscar(@PathVariable Long id) {
        long usuarioId = atual.id();
        return LancamentoFinanceiroResponse.de(lancamentos.buscar(usuarioId, espacoAtivo(usuarioId), id));
    }

    /**
     * Cria o lançamento (201 + {@code Location}). A chave de idempotência é obrigatória (RN-100) e é validada
     * antes de resolver o espaço: sem chave, a resposta é 400 sem criar espaço/categorias padrão. O replay
     * devolve a resposta gravada, inclusive o {@code Location}.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> criar(
        @RequestHeader(name = "Idempotency-Key", required = false) String chave,
        @Valid @RequestBody LancamentoFinanceiroCriacaoRequest dados) {
        String chaveValida = idempotencia.validarChave(chave);
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        IdempotenciaFinanceira.Resposta resposta = idempotencia.executar(
            usuarioId, espacoId, OPERACAO_CRIAR, chaveValida, dados, 201,
            () -> LancamentoFinanceiroResponse.de(lancamentos.criar(usuarioId, espacoId, dados)),
            criado -> Map.of("Location",
                "/api/financas/lancamentos/" + ((LancamentoFinanceiroResponse) criado).id()));
        return ResponseEntity.status(resposta.status())
            .headers(cabecalhos(resposta))
            .body(resposta.corpo());
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LancamentoFinanceiroResponse atualizar(
        @PathVariable Long id, @Valid @RequestBody LancamentoFinanceiroAtualizacaoRequest dados) {
        long usuarioId = atual.id();
        return LancamentoFinanceiroResponse.de(
            lancamentos.atualizar(usuarioId, espacoAtivo(usuarioId), id, dados));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        long usuarioId = atual.id();
        lancamentos.excluir(usuarioId, espacoAtivo(usuarioId), id);
        return ResponseEntity.noContent().build();
    }

    private long espacoAtivo(long usuarioId) {
        return espacos.garantirPessoal(usuarioId).getId();
    }

    private static HttpHeaders cabecalhos(IdempotenciaFinanceira.Resposta resposta) {
        HttpHeaders headers = new HttpHeaders();
        resposta.cabecalhos().forEach(headers::set);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
