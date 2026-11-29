package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.ChaveIdempotencia;
import br.com.organizaai.backend.financas.dominio.ChaveIdempotenciaReutilizadaException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Idempotência das criações financeiras (RN-100/101, ADR-0008).
 *
 * <p>Contrato para os serviços de criação da Fase 1 (chamado pelo controller depois de resolver o espaço):</p>
 * <pre>{@code
 * Resposta resposta = idempotencia.executar(usuarioId, espacoId, "lancamentos.criar",
 *     idempotencyKey, dto, 201, () -> servico.criar(dto));
 * return ResponseEntity.status(resposta.status()).body(resposta.corpo());
 * }</pre>
 *
 * <p>Comportamento:</p>
 * <ol>
 *   <li>valida o formato do header ({@link ChaveIdempotencia}) — ausente/inválido é 400
 *       {@code CHAVE_IDEMPOTENCIA_INVALIDA};</li>
 *   <li>calcula o hash canônico de <b>operação + corpo</b> ({@link JsonFinanceiro#hashCanonico}) — campo em
 *       ordem diferente é o mesmo conteúdo; a mesma chave reutilizada em outra operação não é replay;</li>
 *   <li>se a chave já existe no espaço: mesmo hash devolve a resposta original sem executar nada (replay);
 *       hash diferente é 422 {@code CHAVE_IDEMPOTENCIA_REUTILIZADA} (RN-101) — inclusive quando a diferença é
 *       só a operação;</li>
 *   <li>executa a criação e grava a resposta na mesma transação; se duas requisições com a mesma chave
 *       correrem juntas, a restrição primária de {@code chaves_idempotencia} decide e a perdedora devolve a
 *       resposta da vencedora — o efeito dela é desfeito pelo rollback.</li>
 * </ol>
 *
 * <p>Chave é única por espaço ({@code pk_chaves_idempotencia (espaco_id, chave)}, RN-100): a mesma string em
 * dois espaços não colide; no mesmo espaço, reutilizá-la em outra operação é uso indevido (422), não uma nova
 * criação. O cliente gera uma chave por envio de formulário.</p>
 */
@Service
public class IdempotenciaFinanceira {

    private final TransacoesIdempotencia transacoes;

    public IdempotenciaFinanceira(TransacoesIdempotencia transacoes) {
        this.transacoes = transacoes;
    }

    /**
     * Resposta a devolver ao cliente.
     *
     * @param status      status HTTP original
     * @param corpo       corpo original ({@code null} quando a criação não devolve corpo)
     * @param cabecalhos  headers próprios da resposta original (ex.: {@code Location}); vazio quando não há
     * @param replay      {@code true} quando veio de uma chave já usada (nada foi executado agora)
     */
    public record Resposta(int status, JsonNode corpo, Map<String, String> cabecalhos, boolean replay) {
    }

    /**
     * Executa (ou reaproveita) a criação idempotente.
     *
     * @param usuarioId usuário autenticado (resolvido pelo servidor)
     * @param espacoId  espaço ativo (resolvido pelo servidor; chave é única por espaço)
     * @param operacao  operação de criação (ex.: {@code "lancamentos.criar"}); entra no hash para a chave não
     *                  ser reutilizada silenciosamente em outra rota
     * @param chaveBruta valor do header {@code Idempotency-Key}
     * @param requisicao corpo da requisição usado no hash canônico
     * @param status    status HTTP de sucesso (2xx) da criação
     * @param criacao   efeito a executar quando a chave é nova
     * @throws br.com.organizaai.backend.financas.dominio.ChaveIdempotenciaInvalidaException chave inválida
     * @throws ChaveIdempotenciaReutilizadaException mesma chave com conteúdo (ou operação) diferente
     */
    /**
     * Valida o formato do header **antes** de qualquer efeito da requisição.
     *
     * <p>O controller usa este método antes de resolver o espaço pessoal: uma criação sem chave (ou com chave
     * inválida) responde 400 sem criar espaço nem categorias padrão. {@link #executar} valida de novo — barato e
     * mantém a garantia para qualquer chamador.</p>
     *
     * @return a chave exatamente como validada
     * @throws br.com.organizaai.backend.financas.dominio.ChaveIdempotenciaInvalidaException chave ausente/inválida
     */
    public String validarChave(String chaveBruta) {
        return ChaveIdempotencia.de(chaveBruta).valor();
    }

    public Resposta executar(Long usuarioId, Long espacoId, String operacao, String chaveBruta,
                             Object requisicao, int status, Supplier<?> criacao) {
        return executar(usuarioId, espacoId, operacao, chaveBruta, requisicao, status, criacao,
            criado -> Map.of());
    }

    /**
     * Executa (ou reaproveita) a criação idempotente com headers próprios na resposta.
     *
     * @param cabecalhos calcula os headers (ex.: {@code Location}) a partir do recurso criado; gravados no envelope
     *                   para o replay devolver exatamente a mesma resposta
     */
    public Resposta executar(Long usuarioId, Long espacoId, String operacao, String chaveBruta,
                             Object requisicao, int status, Supplier<?> criacao,
                             Function<Object, Map<String, String>> cabecalhos) {
        if (operacao == null || operacao.isBlank()) {
            throw new IllegalStateException("Operação obrigatória na idempotência financeira.");
        }
        ChaveIdempotencia chave = ChaveIdempotencia.de(chaveBruta);
        String hash = JsonFinanceiro.hashCanonico(operacao, requisicao);

        Optional<TransacoesIdempotencia.RegistroChave> existente =
            transacoes.buscar(usuarioId, espacoId, chave.valor());
        if (existente.isPresent()) {
            return resposta(existente.get(), hash, true);
        }

        try {
            return resposta(transacoes.executar(usuarioId, espacoId, chave.valor(), hash, status, criacao,
                cabecalhos), hash, false);
        } catch (CorridaIdempotenciaException corrida) {
            // Outra requisição com a mesma chave venceu a corrida: a nossa transação foi desfeita (efeito e
            // chave), e a leitura seguinte, em transação nova, enxerga a resposta da vencedora. Unicidade de
            // outra entidade vinda do efeito não chega aqui (não é embrulhada em CorridaIdempotenciaException).
            TransacoesIdempotencia.RegistroChave vencedora = transacoes
                .buscar(usuarioId, espacoId, chave.valor())
                .orElseThrow(() -> corrida);
            return resposta(vencedora, hash, true);
        }
    }

    private Resposta resposta(TransacoesIdempotencia.RegistroChave registro, String hash, boolean reuso) {
        if (!registro.hashRequisicao().equals(hash)) {
            throw new ChaveIdempotenciaReutilizadaException(
                "Esta chave de idempotência já foi usada com outro conteúdo. Gere uma nova chave.");
        }
        if (registro.resposta() == null) {
            throw new IllegalStateException(
                "Chave de idempotência gravada sem resposta; o replay não é possível.");
        }
        JsonNode envelope = JsonFinanceiro.ler(registro.resposta());
        JsonNode status = envelope.get("status");
        if (status == null || !status.isIntegralNumber()) {
            throw new IllegalStateException("Resposta idempotente gravada em formato inválido.");
        }
        JsonNode corpo = envelope.get("corpo");
        Map<String, String> cabecalhos = new java.util.LinkedHashMap<>();
        JsonNode headers = envelope.get("headers");
        if (headers != null && headers.isObject()) {
            for (Map.Entry<String, JsonNode> header : headers.properties()) {
                if (header.getValue().isString()) {
                    cabecalhos.put(header.getKey(), header.getValue().asString());
                }
            }
        }
        // Revalida o que veio do banco: o envelope só reproduz header de token HTTP, sem CR/LF e com teto.
        Map<String, String> validos = JsonFinanceiro.cabecalhosValidos(cabecalhos);
        return new Resposta(status.asInt(), corpo == null || corpo.isNull() ? null : corpo, validos, reuso);
    }
}
