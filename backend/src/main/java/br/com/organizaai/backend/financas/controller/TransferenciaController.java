package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.TransferenciaAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.TransferenciaCriacaoRequest;
import br.com.organizaai.backend.financas.dto.TransferenciaResponse;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
import br.com.organizaai.backend.financas.service.TransferenciaService;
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

/**
 * Transferências entre contas do espaço ativo (RF-030, RN-020..022, F1-T04).
 *
 * <p>Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag
 * ({@code /api/financas/**}), pelo limite de corpo e pelo rate limit das escritas. Nenhum id de espaço/usuário vem
 * do cliente: o espaço é resolvido pela sessão ({@link EspacoPessoalService}) e o repositório filtra por ele —
 * conta/transferência de outro espaço é 404, igual a inexistente.</p>
 *
 * <p>A criação usa {@link IdempotenciaFinanceira} (RN-100/101): {@code Idempotency-Key} é obrigatória, o mesmo envio
 * devolve exatamente o mesmo 201/corpo e conteúdo diferente com a mesma chave é 422. O corpo é devolvido como
 * {@link JsonNode} porque no replay ele vem da resposta gravada, não de entidades recém-criadas. Não há
 * {@code Location}: a leitura canônica é a lista de lançamentos (as duas pernas trazem o grupo).</p>
 */
@RestController
@RequestMapping("/api/financas/transferencias")
public class TransferenciaController {

    /** Operação no hash da idempotência: a mesma chave em outra operação não é replay (RN-101). */
    static final String OPERACAO_CRIAR = "transferencias.criar";

    private final TransferenciaService transferencias;
    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final UsuarioAtual atual;

    public TransferenciaController(TransferenciaService transferencias, EspacoPessoalService espacos,
                                   IdempotenciaFinanceira idempotencia, UsuarioAtual atual) {
        this.transferencias = transferencias;
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.atual = atual;
    }

    /**
     * Cria a transferência (201). A chave de idempotência é validada antes de resolver o espaço: sem chave, a
     * resposta é 400 sem criar espaço/categorias padrão. O replay devolve a resposta gravada.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> criar(
        @RequestHeader(name = "Idempotency-Key", required = false) String chave,
        @Valid @RequestBody TransferenciaCriacaoRequest dados) {
        String chaveValida = idempotencia.validarChave(chave);
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        IdempotenciaFinanceira.Resposta resposta = idempotencia.executar(
            usuarioId, espacoId, OPERACAO_CRIAR, chaveValida, dados, 201,
            () -> TransferenciaResponse.de(transferencias.criar(usuarioId, espacoId, dados)));
        return ResponseEntity.status(resposta.status())
            .headers(cabecalhos(resposta))
            .body(resposta.corpo());
    }

    @PutMapping(path = "/{grupoId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TransferenciaResponse atualizar(
        @PathVariable String grupoId, @Valid @RequestBody TransferenciaAtualizacaoRequest dados) {
        long usuarioId = atual.id();
        return TransferenciaResponse.de(
            transferencias.alterar(usuarioId, espacoAtivo(usuarioId), grupoId, dados));
    }

    @DeleteMapping("/{grupoId}")
    public ResponseEntity<Void> excluir(@PathVariable String grupoId) {
        long usuarioId = atual.id();
        transferencias.excluir(usuarioId, espacoAtivo(usuarioId), grupoId);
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
