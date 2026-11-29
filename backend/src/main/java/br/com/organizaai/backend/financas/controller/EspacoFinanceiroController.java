package br.com.organizaai.backend.financas.controller;

import br.com.organizaai.backend.financas.dto.EspacoResponse;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.security.UsuarioAtual;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Espaço financeiro do usuário autenticado (ADR-0005).
 *
 * <p>{@code GET /api/financas/espaco} é o gatilho da criação automática: no primeiro acesso ao módulo o espaço
 * pessoal é criado (idempotente) e devolvido; nos seguintes, o mesmo espaço volta. A rota nasce protegida pelo
 * {@code AutorizacaoFilter} (Bearer) e pelo guard da feature flag ({@code /api/financas/**}). Nenhum id vem do
 * cliente: o espaço é resolvido pela sessão.</p>
 */
@RestController
@RequestMapping("/api/financas/espaco")
public class EspacoFinanceiroController {

    private final EspacoPessoalService espacos;
    private final UsuarioAtual atual;

    public EspacoFinanceiroController(EspacoPessoalService espacos, UsuarioAtual atual) {
        this.espacos = espacos;
        this.atual = atual;
    }

    @GetMapping
    public EspacoResponse espacoAtual() {
        return EspacoResponse.de(espacos.garantirPessoal(atual.id()));
    }
}
