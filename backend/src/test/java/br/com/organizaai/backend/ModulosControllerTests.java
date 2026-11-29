package br.com.organizaai.backend;

import br.com.organizaai.backend.config.ModuloHabilitado;
import br.com.organizaai.backend.controller.ModulosController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** F0-T03 — contrato aditivo e validação de ids de {@link ModulosController} (RC-04, RC-12). */
class ModulosControllerTests {

    private static ModuloHabilitado modulo(String id, boolean habilitado) {
        return new ModuloHabilitado() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public boolean habilitado() {
                return habilitado;
            }
        };
    }

    @Test
    @DisplayName("RC-04 — tarefas sempre habilitado e módulos registrados são aditivos")
    void listarMontaContratoAditivo() {
        var controller = new ModulosController(List.of(
            modulo("relatorios", true), modulo("financas", false)));

        Map<String, Boolean> corpo = controller.listar();

        assertEquals(3, corpo.size(), "tarefas + módulos registrados");
        assertEquals(Boolean.TRUE, corpo.get("tarefas"));
        assertEquals(Boolean.FALSE, corpo.get("financas"));
        assertEquals(Boolean.TRUE, corpo.get("relatorios"));
    }

    @Test
    @DisplayName("RC-12 — id duplicado falha a inicialização em vez de sobrescrever")
    void idDuplicadoFalha() {
        var erro = assertThrows(IllegalStateException.class, () -> new ModulosController(List.of(
            modulo("financas", true), modulo("financas", false))));
        assertTrue(erro.getMessage().contains("duplicado"), erro.getMessage());
    }

    @Test
    @DisplayName("RC-12 — id reservado pelo núcleo (tarefas) falha a inicialização")
    void idReservadoFalha() {
        var erro = assertThrows(IllegalStateException.class,
            () -> new ModulosController(List.of(modulo("tarefas", false))));
        assertTrue(erro.getMessage().contains("reservado"), erro.getMessage());
    }

    @Test
    @DisplayName("RC-12 — id nulo ou vazio falha a inicialização")
    void idVazioFalha() {
        assertThrows(IllegalStateException.class, () -> new ModulosController(List.of(modulo(null, true))));
        assertThrows(IllegalStateException.class, () -> new ModulosController(List.of(modulo("", true))));
        assertThrows(IllegalStateException.class, () -> new ModulosController(List.of(modulo("  ", true))));
    }
}
