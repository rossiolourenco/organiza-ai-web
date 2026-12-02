package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.ResumoFinanceiroResponse;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.ResumoFinanceiroResponseMapper;
import br.com.organizaai.backend.financas.service.ResumoFinanceiroService;
import br.com.organizaai.backend.security.UsuarioAtual;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Resumo financeiro do dashboard (RF-060, F1-T08).
 *
 * <p><b>Somente leitura e sem parâmetros:</b> não há query, corpo, {@code Idempotency-Key}, trilha nem
 * {@code Location}. Todas as rotas nascem protegidas pelo {@code AutorizacaoFilter} (Bearer) e pelo guard da
 * flag ({@code /api/financas/**}); o GET não consome o rate limit de escritas (DD-02). Nenhum id de
 * espaço/usuário/data vem do cliente: o espaço é resolvido pela sessão ({@link EspacoPessoalService}) e o
 * "hoje" é o do fuso do espaço (RN-080).</p>
 *
 * <p><b>Bootstrap do primeiro acesso:</b> o primeiro GET do usuário cria o espaço pessoal e as categorias
 * padrão via {@link EspacoPessoalService#garantirPessoal(Long)} — o mesmo bootstrap herdado de
 * {@code /espaco}, {@code /saldos} e das demais rotas do módulo, sem escrita financeira nem trilha. Com a
 * flag desligada o guard responde 404 antes do controller e nada é criado (ADR-0011).</p>
 */
@RestController
@RequestMapping("/api/financas/resumo")
public class ResumoFinanceiroController {

    private final ResumoFinanceiroService resumo;
    private final EspacoPessoalService espacos;
    private final UsuarioAtual atual;

    public ResumoFinanceiroController(ResumoFinanceiroService resumo, EspacoPessoalService espacos,
                                      UsuarioAtual atual) {
        this.resumo = resumo;
        this.espacos = espacos;
        this.atual = atual;
    }

    /** Resumo do "hoje" do espaço: saldos, fluxos do mês, categorias e próximas contas. */
    @GetMapping
    public ResumoFinanceiroResponse resumo() {
        long usuarioId = atual.id();
        long espacoId = espacos.garantirPessoal(usuarioId).getId();
        return ResumoFinanceiroResponseMapper.de(resumo.calcular(usuarioId, espacoId));
    }
}
