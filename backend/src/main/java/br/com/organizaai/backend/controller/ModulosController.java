package br.com.organizaai.backend.controller;

import br.com.organizaai.backend.config.ModuloHabilitado;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Anuncia aos clientes quais módulos estão habilitados (ADR-0011), depois do login como o resto de
 * {@code /api/**}.
 *
 * <p>Contrato: {@code {"tarefas": true, "financas": <flag>}}. Tarefas é o módulo do núcleo e está
 * sempre habilitado; cada implementação de {@link ModuloHabilitado} acrescenta a própria chave, sem
 * quebrar os clientes que já leem as anteriores.</p>
 */
@RestController
@RequestMapping("/api/modulos")
public class ModulosController {

    private final List<ModuloHabilitado> modulos;

    public ModulosController(List<ModuloHabilitado> modulos) {
        this.modulos = modulos;
    }

    @GetMapping
    public Map<String, Boolean> listar() {
        Map<String, Boolean> resposta = new LinkedHashMap<>();
        resposta.put("tarefas", true);
        modulos.stream()
            .sorted(Comparator.comparing(ModuloHabilitado::id))
            .forEach(modulo -> resposta.put(modulo.id(), modulo.habilitado()));
        return resposta;
    }
}
