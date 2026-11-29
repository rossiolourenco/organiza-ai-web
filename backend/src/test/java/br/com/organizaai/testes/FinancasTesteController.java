package br.com.organizaai.testes;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Rotas financeiras de teste: provam que o guard da feature flag intercepta a raiz e os
 * subcaminhos de {@code /api/financas} antes de existir uma rota real (F0-T03). Vive só em
 * {@code src/test}, importada com {@code @Import} pelos testes do módulo.
 */
@RestController
public class FinancasTesteController {

    @GetMapping("/api/financas")
    public Map<String, Object> raiz() {
        return Map.of("ok", true);
    }

    @GetMapping("/api/financas/teste")
    public Map<String, Object> status() {
        return Map.of("ok", true);
    }
}
