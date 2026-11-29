package br.com.organizaai.backend;

import br.com.organizaai.backend.config.ModuloHabilitado;
import br.com.organizaai.backend.controller.ModulosController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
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
    @DisplayName("RC-12 — id é normalizado (strip + minúsculas) antes de virar chave do contrato")
    void listarNormalizaId() {
        var controller = new ModulosController(List.of(modulo("  Financas ", true)));

        Map<String, Boolean> corpo = controller.listar();

        assertEquals(2, corpo.size());
        assertEquals(Boolean.TRUE, corpo.get("financas"), "chave normalizada");
        assertFalse(corpo.containsKey("  Financas "), "id original não vaza");
    }

    @Test
    @DisplayName("RC-12 — id duplicado após normalização falha a inicialização")
    void idDuplicadoFalha() {
        var erro = assertThrows(IllegalStateException.class, () -> new ModulosController(List.of(
            modulo("financas", true), modulo(" Financas ", false))));
        assertTrue(erro.getMessage().contains("duplicado"), erro.getMessage());
    }

    @Test
    @DisplayName("RC-12 — id reservado pelo núcleo falha sem diferenciar caixa ou espaços")
    void idReservadoFalha() {
        for (String reservado : List.of("tarefas", "Tarefas", "TAREFAS", "tarefas ", " tarefas\t")) {
            var erro = assertThrows(IllegalStateException.class,
                () -> new ModulosController(List.of(modulo(reservado, false))), reservado);
            assertTrue(erro.getMessage().contains("reservado"), erro.getMessage());
        }
    }

    @Test
    @DisplayName("RC-12 — id nulo, vazio, com espaço, acento ou fora do formato falha a inicialização")
    void idInvalidoFalha() {
        for (String invalido : Arrays.asList(null, "", "   ", "financas extra", "finanças",
            "-financas", "financas_", "1financas", "financas!")) {
            var erro = assertThrows(IllegalStateException.class,
                () -> new ModulosController(List.of(modulo(invalido, true))), invalido);
            assertTrue(erro.getMessage().contains("inválido"), erro.getMessage());
        }
    }
}
