package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraCriacaoRequest;
import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraResponse;
import br.com.organizaai.backend.financas.service.CategoriaFinanceiraService;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Categorias financeiras do espaço ativo (RF-020..022, F1-T02).
 *
 * <p>Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag
 * ({@code /api/financas/**}) e pelo rate limit das escritas. Nenhum id de espaço/usuário vem do cliente: o espaço
 * é resolvido pela sessão ({@link EspacoPessoalService}, criado no primeiro acesso ao módulo — junto do conjunto
 * padrão) e o repositório filtra por ele — categoria de outro espaço é 404, igual a inexistente.</p>
 *
 * <p>A criação usa {@link IdempotenciaFinanceira} (RN-100/101): {@code Idempotency-Key} é obrigatória, o mesmo
 * envio devolve exatamente o mesmo 201/corpo/{@code Location} e conteúdo diferente com a mesma chave é 422. O
 * corpo é devolvido como {@link JsonNode} porque no replay ele vem da resposta gravada, não de uma entidade
 * recém-criada.</p>
 */
@RestController
@RequestMapping("/api/financas/categorias")
public class CategoriaFinanceiraController {

    /** Operação no hash da idempotência: a mesma chave em outra operação não é replay (RN-101). */
    static final String OPERACAO_CRIAR = "categorias.criar";

    private final CategoriaFinanceiraService categorias;
    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final UsuarioAtual atual;

    public CategoriaFinanceiraController(CategoriaFinanceiraService categorias, EspacoPessoalService espacos,
                                         IdempotenciaFinanceira idempotencia, UsuarioAtual atual) {
        this.categorias = categorias;
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.atual = atual;
    }

    /** Lista as categorias do espaço; por padrão só as ativas (RF-08: arquivada some das listas). */
    @GetMapping
    public List<CategoriaFinanceiraResponse> listar(
        @RequestParam(name = "incluirArquivadas", defaultValue = "false") boolean incluirArquivadas) {
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        return categorias.listar(usuarioId, espacoId, incluirArquivadas).stream()
            .map(CategoriaFinanceiraResponse::de)
            .toList();
    }

    @GetMapping("/{id}")
    public CategoriaFinanceiraResponse buscar(@PathVariable Long id) {
        long usuarioId = atual.id();
        return CategoriaFinanceiraResponse.de(categorias.buscar(usuarioId, espacoAtivo(usuarioId), id));
    }

    /**
     * Cria a categoria (201 + {@code Location}). A chave de idempotência é obrigatória (RN-100); o replay devolve
     * a resposta gravada, inclusive o {@code Location}.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> criar(
        @RequestHeader(name = "Idempotency-Key", required = false) String chave,
        @Valid @RequestBody CategoriaFinanceiraCriacaoRequest dados) {
        // Valida a chave ANTES de resolver o espaço: sem chave, a resposta é 400 sem criar espaço nem as 36
        // categorias padrão (o primeiro acesso continua sendo um efeito exclusivo do GET /financas/espaco ou de
        // uma criação válida).
        String chaveValida = idempotencia.validarChave(chave);
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        IdempotenciaFinanceira.Resposta resposta = idempotencia.executar(
            usuarioId, espacoId, OPERACAO_CRIAR, chaveValida, dados, 201,
            () -> CategoriaFinanceiraResponse.de(categorias.criar(usuarioId, espacoId, dados)),
            criado -> Map.of("Location",
                "/api/financas/categorias/" + ((CategoriaFinanceiraResponse) criado).id()));
        return ResponseEntity.status(resposta.status())
            .headers(cabecalhos(resposta))
            .body(resposta.corpo());
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CategoriaFinanceiraResponse atualizar(@PathVariable Long id,
                                                 @Valid @RequestBody CategoriaFinanceiraAtualizacaoRequest dados) {
        long usuarioId = atual.id();
        return CategoriaFinanceiraResponse.de(categorias.atualizar(usuarioId, espacoAtivo(usuarioId), id, dados));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        long usuarioId = atual.id();
        categorias.excluir(usuarioId, espacoAtivo(usuarioId), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/arquivar")
    public CategoriaFinanceiraResponse arquivar(@PathVariable Long id) {
        long usuarioId = atual.id();
        return CategoriaFinanceiraResponse.de(
            categorias.definirArquivamento(usuarioId, espacoAtivo(usuarioId), id, true));
    }

    @PostMapping("/{id}/desarquivar")
    public CategoriaFinanceiraResponse desarquivar(@PathVariable Long id) {
        long usuarioId = atual.id();
        return CategoriaFinanceiraResponse.de(
            categorias.definirArquivamento(usuarioId, espacoAtivo(usuarioId), id, false));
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
