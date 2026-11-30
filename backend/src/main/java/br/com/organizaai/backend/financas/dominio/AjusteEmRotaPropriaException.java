package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Um ajuste de saldo foi enviado à rota individual de lançamento (F1-T07, D2xx).
 *
 * <p>O ajuste é editado/excluído pela rota própria {@code /api/financas/ajustes/{id}}; operar por
 * {@code /api/financas/lancamentos/{id}} deixaria dois caminhos de edição para o mesmo registro (mesma decisão da
 * transferência, D123). Erro de negócio (422): o recurso existe, mas a operação não é permitida por essa rota.</p>
 */
public class AjusteEmRotaPropriaException extends ErroDominio {

    public AjusteEmRotaPropriaException() {
        super("AJUSTE_EM_ROTA_PROPRIA", 422, "Ajuste editável pela rota própria",
            "Ajustes de saldo são editados e excluídos pela rota própria. Use /api/financas/ajustes/{id}.",
            List.of());
    }
}
