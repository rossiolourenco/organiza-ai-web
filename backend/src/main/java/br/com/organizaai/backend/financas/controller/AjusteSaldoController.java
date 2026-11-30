package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.AjusteSaldoAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.AjusteSaldoCriacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroResponse;
import br.com.organizaai.backend.financas.service.AjusteSaldoService;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
import br.com.organizaai.backend.security.UsuarioAtual;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Ajuste de saldo do espaço ativo (RF-014, RN-012/100/103/110/112, F1-T07).
 *
 * <p>Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag
 * ({@code /api/financas/**}), pelo limite de corpo e pelo rate limit das escritas. Nenhum id de espaço/usuário vem
 * do cliente: o espaço é resolvido pela sessão ({@link EspacoPessoalService}) e o repositório filtra por ele —
 * ajuste/conta de outro espaço é 404, igual a inexistente.</p>
 *
 * <p>O ajuste é um lançamento de {@code AJUSTE} (entrada/saída pela {@code direcao}, RN-012), sem categoria; a
 * leitura canônica é a lista de lançamentos ({@code GET /api/financas/lancamentos} ou {@code /consulta}), que
 * devolve {@code tipo=AJUSTE} e {@code direcaoAjuste}. A edição/exclusão é pela rota própria; a rota individual de
 * lançamento recusa o ajuste (422 {@code AJUSTE_EM_ROTA_PROPRIA}).</p>
 *
 * <p>A criação usa {@link IdempotenciaFinanceira} (RN-100/101): {@code Idempotency-Key} é obrigatória, o mesmo envio
 * devolve exatamente o mesmo 201/corpo/{@code Location} e conteúdo diferente com a mesma chave é 422. O corpo é
 * devolvido como {@link JsonNode} porque no replay ele vem da resposta gravada, não de uma entidade recém-criada.</p>
 */
@RestController
@RequestMapping("/api/financas/ajustes")
public class AjusteSaldoController {

    /** Operação no hash da idempotência: a mesma chave em outra operação não é replay (RN-101). */
    static final String OPERACAO_CRIAR = "ajustes.criar";

    private final AjusteSaldoService ajustes;
    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final UsuarioAtual atual;

    public AjusteSaldoController(AjusteSaldoService ajustes, EspacoPessoalService espacos,
                                 IdempotenciaFinanceira idempotencia, UsuarioAtual atual) {
        this.ajustes = ajustes;
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.atual = atual;
    }

    /**
     * Cria o ajuste (201 + {@code Location}). A chave de idempotência é validada antes de resolver o espaço: sem
     * chave, a resposta é 400 sem criar espaço/categorias padrão. O replay devolve a resposta gravada, inclusive o
     * {@code Location}.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> criar(
        @RequestHeader(name = "Idempotency-Key", required = false) String chave,
        @Valid @RequestBody AjusteSaldoCriacaoRequest dados) {
        String chaveValida = idempotencia.validarChave(chave);
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        IdempotenciaFinanceira.Resposta resposta = idempotencia.executar(
            usuarioId, espacoId, OPERACAO_CRIAR, chaveValida, dados, 201,
            () -> LancamentoFinanceiroResponse.de(ajustes.criar(usuarioId, espacoId, dados)),
            criado -> Map.of("Location",
                "/api/financas/ajustes/" + ((LancamentoFinanceiroResponse) criado).id()));
        return ResponseEntity.status(resposta.status())
            .headers(cabecalhos(resposta))
            .body(resposta.corpo());
    }

    @PutMapping(path = "/{id:\\d+}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LancamentoFinanceiroResponse atualizar(
        @PathVariable Long id, @Valid @RequestBody AjusteSaldoAtualizacaoRequest dados) {
        long usuarioId = atual.id();
        return LancamentoFinanceiroResponse.de(
            ajustes.atualizar(usuarioId, espacoAtivo(usuarioId), id, dados));
    }

    @DeleteMapping("/{id:\\d+}")
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        long usuarioId = atual.id();
        ajustes.excluir(usuarioId, espacoAtivo(usuarioId), id);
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
