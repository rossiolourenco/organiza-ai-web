package br.com.organizaai.backend.controller;

import br.com.organizaai.backend.config.ModuloHabilitado;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Anuncia aos clientes quais módulos estão habilitados (ADR-0011), depois do login como o resto de
 * {@code /api/**}.
 *
 * <p>Contrato: {@code {"tarefas": true, "financas": <flag>}}. Tarefas é o módulo do núcleo e está
 * sempre habilitado; cada implementação de {@link ModuloHabilitado} acrescenta a própria chave, sem
 * quebrar os clientes que já leem as anteriores.</p>
 *
 * <p>Ids são contrato público: são normalizados ({@code strip()} + minúsculas) e validados no formato
 * {@code ^[a-z][a-z0-9-]*$}; id inválido, duplicado ou reservado ({@code tarefas}) falha a
 * inicialização em vez de sobrescrever um valor em silêncio (RC-12).</p>
 */
@RestController
@RequestMapping("/api/modulos")
public class ModulosController {

    static final String MODULO_NUCLEO = "tarefas";
    static final Pattern ID_VALIDO = Pattern.compile("^[a-z][a-z0-9-]*$");

    private final Map<String, Boolean> modulos;

    public ModulosController(List<ModuloHabilitado> modulos) {
        Map<String, Boolean> porId = new TreeMap<>();
        for (ModuloHabilitado modulo : modulos) {
            String original = modulo.id();
            String id = original == null ? "" : original.strip().toLowerCase(Locale.ROOT);
            if (!ID_VALIDO.matcher(id).matches()) {
                throw new IllegalStateException("Id de módulo inválido: '" + original
                    + "' (use ^[a-z][a-z0-9-]*$).");
            }
            if (MODULO_NUCLEO.equals(id)) {
                throw new IllegalStateException("Id de módulo reservado pelo núcleo: " + id);
            }
            if (porId.putIfAbsent(id, modulo.habilitado()) != null) {
                throw new IllegalStateException("Id de módulo duplicado: " + id);
            }
        }
        this.modulos = Collections.unmodifiableMap(porId);
    }

    @GetMapping
    public Map<String, Boolean> listar() {
        Map<String, Boolean> resposta = new LinkedHashMap<>();
        resposta.put(MODULO_NUCLEO, true);
        resposta.putAll(modulos);
        return resposta;
    }
}
