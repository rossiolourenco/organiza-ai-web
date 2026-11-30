package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.SaldosResponse;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.SaldoFinanceiroService;
import br.com.organizaai.backend.financas.service.SaldosResponseMapper;
import br.com.organizaai.backend.security.UsuarioAtual;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Saldos realizado/previsto do espaço ativo (RF-012, F1-T05).
 *
 * <p><b>Somente leitura:</b> não há {@code Idempotency-Key}, trilha nem {@code Location}. Todas as rotas nascem
 * protegidas pelo {@code AutorizacaoFilter} (Bearer), pelo guard da flag ({@code /api/financas/**}) e o GET não
 * consome o rate limit de escritas (DD-02). Nenhum id de espaço/usuário vem do cliente: o espaço é resolvido pela
 * sessão ({@link EspacoPessoalService}) e o repositório filtra por ele (ADR-0005/0006).</p>
 *
 * <p><b>{@code data}:</b> texto {@code AAAA-MM-DD} (ano 0001–9999) validado aqui e transformado em
 * {@code 400 VALOR_INVALIDO} com {@code errors[data]} — formato que o web já traduz por campo (F0-T08). Vazio ou
 * ausente usa o "hoje" do fuso do espaço (RN-080). O {@code incluirArquivadas} segue o padrão da lista de contas
 * (RN-015).</p>
 */
@RestController
@RequestMapping("/api/financas/saldos")
public class SaldoFinanceiroController {

    private static final String DATA_INVALIDA = "Data inválida. Use AAAA-MM-DD.";

    private final SaldoFinanceiroService saldos;
    private final EspacoPessoalService espacos;
    private final UsuarioAtual atual;

    public SaldoFinanceiroController(SaldoFinanceiroService saldos, EspacoPessoalService espacos,
                                     UsuarioAtual atual) {
        this.saldos = saldos;
        this.espacos = espacos;
        this.atual = atual;
    }

    /** Saldos de todas as contas do espaço na data pedida (padrão: hoje no fuso do espaço). */
    @GetMapping
    public SaldosResponse listar(
        @RequestParam(name = "data", required = false) String data,
        @RequestParam(name = "incluirArquivadas", defaultValue = "false") boolean incluirArquivadas) {
        long usuarioId = atual.id();
        long espacoId = espacos.garantirPessoal(usuarioId).getId();
        return SaldosResponseMapper.de(
            saldos.calcular(usuarioId, espacoId, dataDoFiltro(data), incluirArquivadas));
    }

    /** {@code AAAA-MM-DD} obrigatório no calendário e no intervalo 0001–9999; vazio/ausente = nulo (hoje). */
    static LocalDate dataDoFiltro(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        LocalDate data;
        try {
            data = LocalDate.parse(texto.strip());
        } catch (DateTimeParseException falha) {
            throw dataInvalida();
        }
        if (data.getYear() < 1 || data.getYear() > 9999) {
            throw dataInvalida();
        }
        return data;
    }

    private static ValorInvalidoException dataInvalida() {
        return new ValorInvalidoException(DATA_INVALIDA, List.of(new ErroCampo("data", DATA_INVALIDA)));
    }
}
