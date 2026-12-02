package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A listagem legada foi pedida com mais de 1.000 lançamentos no espaço (F1-T06, D188).
 *
 * <p>A rota {@code GET /api/financas/lancamentos} (array) existe só como compatibilidade e não pagina. Acima do
 * teto ela responde 422 com o caminho da consulta paginada em vez de truncar em silêncio ou carregar tudo na
 * memória. A rota nova {@code /consulta} atende qualquer volume.</p>
 */
public class ConsultaMuitoAmplaException extends ErroDominio {

    public ConsultaMuitoAmplaException() {
        super("CONSULTA_MUITO_AMPLA", 422, "Consulta muito ampla",
            "Há mais de 1000 lançamentos. Use a listagem paginada em /api/financas/lancamentos/consulta.",
            List.of());
    }
}
