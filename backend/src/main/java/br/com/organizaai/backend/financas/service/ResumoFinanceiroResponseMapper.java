package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.ResumoFinanceiro;
import br.com.organizaai.backend.financas.dto.DespesaCategoriaResponse;
import br.com.organizaai.backend.financas.dto.ProximaContaResponse;
import br.com.organizaai.backend.financas.dto.ResumoFinanceiroResponse;

/**
 * Monta o DTO da borda a partir do resultado interno do resumo (F1-T08).
 *
 * <p>Fica no pacote de serviço (como o {@code SaldosResponseMapper} da F1-T05): o {@code dto} só depende de
 * primitivos e da entidade de leitura, e a direção continua {@code controller → service → dto}. Entidade
 * nunca é serializada; cada centavo, data ISO e nome de conta/categoria é copiado aqui.</p>
 */
public final class ResumoFinanceiroResponseMapper {

    private ResumoFinanceiroResponseMapper() {
    }

    /** Converte o resumo interno para o record exposto por {@code GET /api/financas/resumo}. */
    public static ResumoFinanceiroResponse de(ResumoDoEspaco resumo) {
        if (resumo == null) {
            throw new IllegalStateException("Resumo financeiro obrigatório para montar a resposta.");
        }
        return new ResumoFinanceiroResponse(
            resumo.hoje(),
            resumo.mesInicio(),
            resumo.mesFim(),
            resumo.moeda().codigo(),
            resumo.saldoTotal().centavos(),
            resumo.saldoArquivadas().centavos(),
            resumo.saldoPrevistoFimMes().centavos(),
            resumo.receitasMes().centavos(),
            resumo.despesasMes().centavos(),
            resumo.resultadoMes().centavos(),
            resumo.despesasPorCategoria().stream().map(ResumoFinanceiroResponseMapper::categoria).toList(),
            resumo.proximasContas().stream().map(ResumoFinanceiroResponseMapper::proxima).toList());
    }

    private static DespesaCategoriaResponse categoria(ResumoFinanceiro.DespesaCategoria despesa) {
        return new DespesaCategoriaResponse(despesa.categoriaId(), despesa.nome(), despesa.cor(),
            despesa.total().centavos());
    }

    private static ProximaContaResponse proxima(ResumoDoEspaco.ProximaConta conta) {
        return new ProximaContaResponse(conta.id(), conta.tipo().name(), conta.descricao(), conta.valorCentavos(),
            conta.moeda(), conta.data(), conta.contaId(), conta.contaNome(), conta.categoriaId(),
            conta.categoriaNome());
    }
}
