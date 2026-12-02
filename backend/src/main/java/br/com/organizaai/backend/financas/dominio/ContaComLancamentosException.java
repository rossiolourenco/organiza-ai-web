package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A conta ainda tem lançamentos e não pode ser excluída (F1-T03, RC-07/D15).
 *
 * <p>409: o histórico financeiro não é apagado junto da conta; arquivar mantém a conta legível e some das listas
 * (RF-013), ou o usuário exclui/reclassifica os lançamentos antes. A FK composta da V011 é
 * {@code ON DELETE RESTRICT} — o banco recusa a exclusão mesmo por SQL manual.</p>
 */
public class ContaComLancamentosException extends ErroDominio {

    public ContaComLancamentosException() {
        super("CONTA_COM_LANCAMENTOS", 409, "Conta com lançamentos",
            "Esta conta tem lançamentos. Arquive-a para manter o histórico.", List.of());
    }
}
