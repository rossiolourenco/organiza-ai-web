package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A perna de uma transferência foi enviada à rota individual de lançamento (F1-T04, D123).
 *
 * <p>A transferência é uma unidade de duas pernas (RN-021): editar ou excluir uma delas por
 * {@code /api/financas/lancamentos/{id}} deixaria o par inconsistente. Erro de negócio (422): o recurso existe,
 * mas a operação não é permitida por essa rota — o cliente usa {@code /api/financas/transferencias/{grupoId}}.</p>
 */
public class TransferenciaEmParException extends ErroDominio {

    public TransferenciaEmParException() {
        super("TRANSFERENCIA_EM_PAR", 422, "Transferência editável como par",
            "Transferências são editadas e excluídas em par. Use /api/financas/transferencias/{grupoId}.",
            List.of());
    }
}
