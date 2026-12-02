package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.config.LimiteEscritasFinancas;
import br.com.organizaai.backend.financas.dominio.CursorLancamentos;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.LimitesConsulta;
import br.com.organizaai.backend.financas.dominio.MuitasRequisicoesException;
import br.com.organizaai.backend.financas.dominio.StatusLancamento;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.AcaoLoteLancamentoRequest;
import br.com.organizaai.backend.financas.dto.AcaoLoteLancamentoResponse;
import br.com.organizaai.backend.financas.dto.HistoricoLancamentoResponse;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroCriacaoRequest;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroResponse;
import br.com.organizaai.backend.financas.dto.LancamentosConsultaResponse;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.FiltrosConsultaLancamentos;
import br.com.organizaai.backend.financas.service.HistoricoLancamentoService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
import br.com.organizaai.backend.financas.service.LancamentoFinanceiroLoteService;
import br.com.organizaai.backend.financas.service.LancamentoFinanceiroService;
import br.com.organizaai.backend.financas.service.LancamentosConsultaMapper;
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

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * Lançamentos de receita/despesa do espaço ativo (RF-030/031/033, F1-T03; consulta/histórico/lote na F1-T06).
 *
 * <p>Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag
 * ({@code /api/financas/**}), pelo limite de corpo e pelo rate limit das escritas. Nenhum id de espaço/usuário
 * vem do cliente: o espaço é resolvido pela sessão ({@link EspacoPessoalService}, criado no primeiro acesso ao
 * módulo) e o repositório filtra por ele — lançamento/conta/categoria de outro espaço é 404, igual a
 * inexistente.</p>
 *
 * <p><b>Lista:</b> a rota sem filtros ({@code GET /lancamentos}) é compatibilidade da F1-T03, responde
 * {@code Deprecation: true}, ignora query e é limitada a 1.000 (422 acima); a consulta paginada é
 * {@code GET /lancamentos/consulta} (RF-032). O histórico lê a trilha da ADR-0008 sem IP/UA e as ações em lote
 * ({@code POST /lancamentos/acoes-em-lote}) são atômicas, com a {@code versao} de cada item (RN-103).</p>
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

    private static final String DATA_INVALIDA = "Data inválida. Use AAAA-MM-DD.";
    private static final String ID_INVALIDO = "Identificador inválido.";
    private static final String LIMITE_INVALIDO = "Limite deve estar entre 1 e "
        + LimitesConsulta.MAXIMO + ".";

    private final LancamentoFinanceiroService lancamentos;
    private final LancamentoFinanceiroLoteService lote;
    private final HistoricoLancamentoService historicoService;
    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final LimiteEscritasFinancas limiteEscritas;
    private final UsuarioAtual atual;

    public LancamentoFinanceiroController(LancamentoFinanceiroService lancamentos,
                                          LancamentoFinanceiroLoteService lote,
                                          HistoricoLancamentoService historicoService,
                                          EspacoPessoalService espacos,
                                          IdempotenciaFinanceira idempotencia,
                                          LimiteEscritasFinancas limiteEscritas,
                                          UsuarioAtual atual) {
        this.lancamentos = lancamentos;
        this.lote = lote;
        this.historicoService = historicoService;
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.limiteEscritas = limiteEscritas;
        this.atual = atual;
    }

    /**
     * Lista legada em array (compatibilidade da F1-T03), até 1.000 lançamentos.
     *
     * <p>Não aceita filtros nem pagina — qualquer query é ignorada. Acima de 1.000 responde 422
     * {@code CONSULTA_MUITO_AMPLA}. A resposta traz {@code Deprecation: true} e clientes novos usam
     * {@link #consultar}; a remoção acontece depois da última parte {@code -mobile} que consome a lista
     * (P1 do {@code CHECKLIST-RELEASE-4.0.md}), nunca na mesma janela da flag.</p>
     */
    @GetMapping
    public ResponseEntity<List<LancamentoFinanceiroResponse>> listar() {
        long usuarioId = atual.id();
        long espacoId = espacoAtivo(usuarioId);
        List<LancamentoFinanceiroResponse> corpo = lancamentos.listar(usuarioId, espacoId).stream()
            .map(LancamentoFinanceiroResponse::de)
            .toList();
        return ResponseEntity.ok()
            .header("Deprecation", "true")
            .body(corpo);
    }

    /**
     * Consulta filtrada e paginada (RF-032). Todos os parâmetros são opcionais; o cursor é opaco e volta como
     * veio. Os valores inválidos respondem 400 {@code VALOR_INVALIDO} com o campo.
     */
    @GetMapping("/consulta")
    public LancamentosConsultaResponse consultar(
        @RequestParam(name = "de", required = false) String de,
        @RequestParam(name = "ate", required = false) String ate,
        @RequestParam(name = "contaId", required = false) String contaId,
        @RequestParam(name = "categoriaId", required = false) String categoriaId,
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "tipo", required = false) String tipo,
        @RequestParam(name = "texto", required = false) String texto,
        @RequestParam(name = "limite", required = false) String limite,
        @RequestParam(name = "cursor", required = false) String cursor) {
        long usuarioId = atual.id();
        FiltrosConsultaLancamentos filtros = new FiltrosConsultaLancamentos(
            dataDoFiltro(de, "de"), dataDoFiltro(ate, "ate"),
            idDoFiltro(contaId, "contaId"), idDoFiltro(categoriaId, "categoriaId"),
            statusDoFiltro(status), tipoDoFiltro(tipo), texto == null || texto.isBlank() ? null : texto,
            limiteDoFiltro(limite), cursorDoFiltro(cursor));
        return LancamentosConsultaMapper.de(
            lancamentos.consultar(usuarioId, espacoAtivo(usuarioId), filtros));
    }

    /** Histórico de alterações do lançamento (RF-033/RN-112), sem IP/UA e escopado ao espaço. */
    @GetMapping("/{id}/historico")
    public HistoricoLancamentoResponse historico(
        @PathVariable Long id,
        @RequestParam(name = "limite", required = false) String limite,
        @RequestParam(name = "cursor", required = false) String cursor) {
        long usuarioId = atual.id();
        return historicoService.consultar(usuarioId, espacoAtivo(usuarioId), id, limiteDoFiltro(limite), cursor);
    }

    @GetMapping("/{id:\\d+}")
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

    @PutMapping(path = "/{id:\\d+}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LancamentoFinanceiroResponse atualizar(
        @PathVariable Long id, @Valid @RequestBody LancamentoFinanceiroAtualizacaoRequest dados) {
        long usuarioId = atual.id();
        return LancamentoFinanceiroResponse.de(
            lancamentos.atualizar(usuarioId, espacoAtivo(usuarioId), id, dados));
    }

    @DeleteMapping("/{id:\\d+}")
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        long usuarioId = atual.id();
        lancamentos.excluir(usuarioId, espacoAtivo(usuarioId), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Ação em lote (RF-033). Cada item consome uma escrita da cota (DD-02): o interceptor já contou a requisição
     * e aqui consumimos as {@code n - 1} restantes antes de qualquer efeito; sem cota, 429 + {@code Retry-After}.
     */
    @PostMapping(path = "/acoes-em-lote", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AcaoLoteLancamentoResponse acoesEmLote(@Valid @RequestBody AcaoLoteLancamentoRequest dados) {
        long usuarioId = atual.id();
        int quantidade = dados.itens().size();
        if (quantidade > 1) {
            LimiteEscritasFinancas.Decisao decisao = limiteEscritas.registrar(usuarioId, quantidade - 1);
            if (!decisao.permitido()) {
                throw new MuitasRequisicoesException(decisao.retryAfterSegundos());
            }
        }
        return new AcaoLoteLancamentoResponse(
            lote.executar(usuarioId, espacoAtivo(usuarioId), dados));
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

    // ------------------------------------------------------------------ filtros da consulta

    private static LocalDate dataDoFiltro(String texto, String campo) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            LocalDate data = LocalDate.parse(texto.strip());
            if (data.getYear() < 1 || data.getYear() > 9999) {
                throw new DateTimeParseException("ano fora da faixa", texto, 0);
            }
            return data;
        } catch (DateTimeParseException falha) {
            throw valorInvalido(campo, DATA_INVALIDA);
        }
    }

    private static Long idDoFiltro(String texto, String campo) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(texto.strip());
            if (id <= 0) {
                throw new NumberFormatException("id não positivo");
            }
            return id;
        } catch (NumberFormatException falha) {
            throw valorInvalido(campo, ID_INVALIDO);
        }
    }

    private static StatusLancamento statusDoFiltro(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            return StatusLancamento.valueOf(texto.strip());
        } catch (IllegalArgumentException falha) {
            throw valorInvalido("status", "Status inválido. Use PAGO ou PENDENTE.");
        }
    }

    private static TipoLancamento tipoDoFiltro(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            return TipoLancamento.valueOf(texto.strip());
        } catch (IllegalArgumentException falha) {
            throw valorInvalido("tipo", "Tipo inválido. Use RECEITA, DESPESA, TRANSFERENCIA ou AJUSTE.");
        }
    }

    private static int limiteDoFiltro(String texto) {
        if (texto == null || texto.isBlank()) {
            return LimitesConsulta.PADRAO;
        }
        try {
            int limite = Integer.parseInt(texto.strip());
            if (limite < 1 || limite > LimitesConsulta.MAXIMO) {
                throw new NumberFormatException("limite fora da faixa");
            }
            return limite;
        } catch (NumberFormatException falha) {
            throw valorInvalido("limite", LIMITE_INVALIDO);
        }
    }

    private static CursorLancamentos cursorDoFiltro(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        return CursorLancamentos.decodificar(texto);
    }

    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }
}
