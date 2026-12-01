package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.dominio.ResumoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoLancamento;

import java.time.LocalDate;
import java.util.List;

/**
 * Resultado do resumo financeiro de um espaço (RF-060, F1-T08): datas do servidor, moeda do espaço, os
 * totais de saldo (ativas e arquivadas separadas — RN-015), o previsto do fim do mês (RN-011), os fluxos do
 * mês e o resultado (receitas − despesas), as despesas por raiz e as próximas contas.
 *
 * <p>Interno do backend (service → controller): carrega {@link Dinheiro} e primitivos, nunca entidades; o DTO
 * da borda é montado em {@code ResumoFinanceiroResponseMapper}. As listas são imutáveis e a ordem já é a do
 * contrato (categorias por valor desc; próximas por data/id asc).</p>
 */
public record ResumoDoEspaco(

    LocalDate hoje,
    LocalDate mesInicio,
    LocalDate mesFim,
    Moeda moeda,
    Dinheiro saldoTotal,
    Dinheiro saldoArquivadas,
    Dinheiro saldoPrevistoFimMes,
    Dinheiro receitasMes,
    Dinheiro despesasMes,
    Dinheiro resultadoMes,
    List<ResumoFinanceiro.DespesaCategoria> despesasPorCategoria,
    List<ProximaConta> proximasContas
) {

    public ResumoDoEspaco {
        if (hoje == null || mesInicio == null || mesFim == null || moeda == null
            || saldoTotal == null || saldoArquivadas == null || saldoPrevistoFimMes == null
            || receitasMes == null || despesasMes == null || resultadoMes == null
            || despesasPorCategoria == null || proximasContas == null) {
            throw new IllegalStateException("Resumo financeiro incompleto.");
        }
        if (mesInicio.isAfter(mesFim)) {
            throw new IllegalStateException("Mês do resumo com início depois do fim.");
        }
        despesasPorCategoria = List.copyOf(despesasPorCategoria);
        proximasContas = List.copyOf(proximasContas);
    }

    /**
     * Próxima conta pendente já com os nomes resolvidos (sem N+1): lançamento de receita/despesa, valor na
     * moeda da conta, conta e categoria do mesmo espaço.
     */
    public record ProximaConta(

        long id,
        TipoLancamento tipo,
        String descricao,
        long valorCentavos,
        String moeda,
        LocalDate data,
        Long contaId,
        String contaNome,
        Long categoriaId,
        String categoriaNome
    ) {

        public ProximaConta {
            if (id <= 0) {
                throw new IllegalStateException("Próxima conta exige id positivo.");
            }
            if (tipo != TipoLancamento.RECEITA && tipo != TipoLancamento.DESPESA) {
                throw new IllegalStateException("Próxima conta só aceita receita ou despesa: " + tipo);
            }
            if (descricao == null || descricao.isBlank()) {
                throw new IllegalStateException("Próxima conta exige descrição.");
            }
            if (valorCentavos <= 0) {
                throw new IllegalStateException("Próxima conta exige valor positivo.");
            }
            if (moeda == null || moeda.isBlank() || data == null
                || contaId == null || contaId <= 0 || contaNome == null || contaNome.isBlank()
                || categoriaId == null || categoriaId <= 0 || categoriaNome == null
                || categoriaNome.isBlank()) {
                throw new IllegalStateException("Próxima conta incompleta.");
            }
        }
    }
}
