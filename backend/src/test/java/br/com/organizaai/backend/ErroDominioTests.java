package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.ErroDominio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Contrato puro do {@link ErroDominio} e do {@link ErroCampo} (Java puro, sem Spring/JPA). */
class ErroDominioTests {

    private static final class ErroDeTeste extends ErroDominio {
        ErroDeTeste(String codigo, int status, String titulo, String mensagem,
                    List<ErroCampo> campos) {
            super(codigo, status, titulo, mensagem, campos);
        }
    }

    @Test
    @DisplayName("RC-02 — codigo é obrigatório no ErroDominio")
    void rc02CodigoObrigatorio() {
        assertThrows(IllegalStateException.class,
            () -> new ErroDeTeste(null, 422, "Título", "mensagem", List.of()));
        assertThrows(IllegalStateException.class,
            () -> new ErroDeTeste("", 422, "Título", "mensagem", List.of()));
        assertThrows(IllegalStateException.class,
            () -> new ErroDeTeste("   ", 422, "Título", "mensagem", List.of()));
    }

    @Test
    @DisplayName("RC-02 — codigo fora de UPPER_SNAKE_CASE falha rápido")
    void rc02CodigoForaDoPadrao() {
        for (String invalido : List.of("TRANSFERENCIA MESMA CONTA", "transferencia_mesma_conta",
            "TRANSFERENCIA-MESMA-CONTA", "1TRANSFERENCIA", "TRANSFERENCIA_", "TRANSFERENCIA__MESMA")) {
            assertThrows(IllegalStateException.class,
                () -> new ErroDeTeste(invalido, 422, "Título", "mensagem", List.of()), invalido);
        }
        assertDoesNotThrow(() -> new ErroDeTeste("A1_B2_C3", 422, "Título", "mensagem", List.of()));
    }

    @Test
    @DisplayName("RC-03/RC-10 — codigo, status, titulo e mensagem são preservados como vieram")
    void rc03Rc10DadosPreservados() {
        var erro = new ErroDeTeste("TRANSFERENCIA_MESMA_CONTA", 422, "Contas iguais",
            "Escolha contas diferentes para a transferência.",
            List.of(new ErroCampo("contaDestinoId", "Escolha contas diferentes")));

        assertEquals("TRANSFERENCIA_MESMA_CONTA", erro.codigo());
        assertEquals(422, erro.status());
        assertEquals("Contas iguais", erro.titulo());
        assertEquals("Escolha contas diferentes para a transferência.", erro.getMessage());
        assertEquals(1, erro.campos().size());

        var tituloNulo = new ErroDeTeste("SEM_TITULO", 409, null, "Conflito.", List.of());
        assertNull(tituloNulo.titulo(), "título nulo é permitido; o handler deriva do code/status");
    }

    @Test
    @DisplayName("RC-06 — campos são imutáveis e não compartilham a lista de origem")
    void rc06CamposImutaveis() {
        List<ErroCampo> origem = new ArrayList<>();
        origem.add(new ErroCampo("bCampo", "b"));
        origem.add(new ErroCampo("aCampo", "a"));

        var erro = new ErroDeTeste("DADOS_INVALIDOS", 422, "Dados", "Revise.", origem);
        origem.clear();

        assertEquals(2, erro.campos().size(), "mutar a lista de origem não pode afetar o erro");
        assertThrows(UnsupportedOperationException.class,
            () -> erro.campos().add(new ErroCampo("cCampo", "c")));
    }

    @Test
    @DisplayName("RC-06 — campos nulos viram lista vazia")
    void rc06CamposNulosViramVazios() {
        var erro = new ErroDeTeste("SEM_CAMPOS", 422, "Dados", "Revise.", null);
        assertNotNull(erro.campos());
        assertTrue(erro.campos().isEmpty());
    }

    @Test
    @DisplayName("RC-06 — ErroCampo exige campo e mensagem não vazios")
    void rc06ErroCampoObrigatorio() {
        assertThrows(IllegalStateException.class, () -> new ErroCampo(null, "mensagem"));
        assertThrows(IllegalStateException.class, () -> new ErroCampo("  ", "mensagem"));
        assertThrows(IllegalStateException.class, () -> new ErroCampo("campo", null));
        assertThrows(IllegalStateException.class, () -> new ErroCampo("campo", "  "));

        var campo = new ErroCampo("contaDestinoId", "Escolha contas diferentes");
        assertEquals("contaDestinoId", campo.campo());
        assertEquals("Escolha contas diferentes", campo.mensagem());
    }
}
