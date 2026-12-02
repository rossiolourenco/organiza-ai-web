package br.com.organizaai.backend.financas.dominio;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;

/**
 * Cursor da consulta paginada de lançamentos (F1-T06, RF-032).
 *
 * <p>A lista é ordenada por {@code data desc, id desc} — a mesma chave do índice da V011. O cursor guarda a
 * última linha devolvida e a próxima página pede estritamente o que vem depois dela, sem {@code offset}: inserir
 * um lançamento novo com data mais recente não desloca uma página já carregada. <b>Limite:</b> editar a
 * {@code data} de um lançamento ou excluir um item entre páginas pode pular/duplicar linhas — depois de editar ou
 * excluir, o cliente recarrega a primeira página (sem cursor).</p>
 *
 * <p>O texto é <b>opaco</b> para o cliente: {@code base64url("AAAA-MM-DD:id")}, sem padding. Ele vale para o
 * mesmo conjunto de filtros da consulta; trocar os filtros com um cursor antigo pode pular/duplicar linhas (o
 * cliente sempre reenvia o cursor da resposta anterior com os mesmos filtros). Cursor inválido é erro de entrada
 * (400 {@code VALOR_INVALIDO} no campo {@code cursor}), nunca uma consulta ampla.</p>
 */
public record CursorLancamentos(LocalDate data, long id) {

    /** Teto defensivo do texto antes do decode; um cursor legítimo tem menos de 40 caracteres. */
    private static final int TAMANHO_MAXIMO = 80;

    public CursorLancamentos {
        if (data == null || data.getYear() < 1 || data.getYear() > 9999) {
            throw new IllegalStateException("Data do cursor fora do calendário 0001–9999.");
        }
        if (id <= 0) {
            throw new IllegalStateException("Id do cursor precisa ser positivo.");
        }
    }

    /** Texto opaco para o cliente ({@code base64url} sem padding). */
    public static String codificar(LocalDate data, long id) {
        String bruto = new CursorLancamentos(data, id).data().toString() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(bruto.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodifica o cursor do cliente.
     *
     * @throws ValorInvalidoException texto nulo/vazio, base64 inválido, sem {@code data:id}, data fora do
     *                                calendário ou id não positivo
     */
    public static CursorLancamentos decodificar(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            throw invalido();
        }
        String limpo = cursor.strip();
        if (limpo.length() > TAMANHO_MAXIMO) {
            throw invalido();
        }
        String bruto;
        try {
            bruto = new String(Base64.getUrlDecoder().decode(limpo), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException falha) {
            throw invalido();
        }
        int separador = bruto.indexOf(':');
        if (separador <= 0 || separador != bruto.lastIndexOf(':')) {
            throw invalido();
        }
        try {
            LocalDate data = LocalDate.parse(bruto.substring(0, separador));
            long id = Long.parseLong(bruto.substring(separador + 1));
            return new CursorLancamentos(data, id);
        } catch (DateTimeParseException | NumberFormatException | IllegalStateException falha) {
            throw invalido();
        }
    }

    private static ValorInvalidoException invalido() {
        String mensagem = "Cursor inválido. Use o valor devolvido em proximoCursor.";
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo("cursor", mensagem)));
    }
}
