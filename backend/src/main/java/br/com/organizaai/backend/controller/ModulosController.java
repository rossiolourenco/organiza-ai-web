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
 *
 * <p>Ids são contrato público: id vazio, duplicado ou reservado ({@code tarefas}) falha a
 * inicialização em vez de sobrescrever um valor em silêncio (RC-12).</p>
 */
@RestController
@RequestMapping("/api/modulos")
public class ModulosController {

    static final String MODULO_NUCLEO = "tarefas";

    private final List<ModuloHabilitado> modulos;

    public ModulosController(List<ModuloHabilitado> modulos) {
        Map<String, ModuloHabilitado> porId = new LinkedHashMap<>();
        for (ModuloHabilitado modulo : modulos) {
            String id = modulo.id();
            if (id == null || id.isBlank()) {
                throw new IllegalStateException("ModuloHabilitado com id vazio: "
                    + modulo.getClass().getName());
            }
            if (MODULO_NUCLEO.equals(id)) {
                throw new IllegalStateException("Id de módulo reservado pelo núcleo: " + id);
            }
            if (porId.putIfAbsent(id, modulo) != null) {
                throw new IllegalStateException("Id de módulo duplicado: " + id);
            }
        }
        this.modulos = List.copyOf(modulos);
    }

    @GetMapping
    public Map<String, Boolean> listar() {
        Map<String, Boolean> resposta = new LinkedHashMap<>();
        resposta.put(MODULO_NUCLEO, true);
        modulos.stream()
            .sorted(Comparator.comparing(ModuloHabilitado::id))
            .forEach(modulo -> resposta.put(modulo.id(), modulo.habilitado()));
        return resposta;
    }
}
