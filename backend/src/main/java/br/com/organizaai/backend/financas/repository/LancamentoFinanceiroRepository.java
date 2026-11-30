package br.com.organizaai.backend.financas.repository;

import br.com.organizaai.backend.financas.model.DirecaoAjuste;
import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.model.TipoLancamento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lançamentos do espaço (F1-T03). Toda consulta recebe o {@code espacoId} resolvido pelo servidor — nunca há
 * {@code findAll()} sem filtro (ADR-0005); a RLS da V011 é a segunda camada.
 */
public interface LancamentoFinanceiroRepository extends JpaRepository<LancamentoFinanceiro, Long> {

    /** Lançamentos do espaço, mais recentes primeiro (data desc; empate pelo id desc). */
    List<LancamentoFinanceiro> findByEspacoIdOrderByDataDescIdDesc(Long espacoId);

    /** Página da listagem legada: o serviço pede no máximo 1.001 para recusar acima de 1.000 (D188). */
    List<LancamentoFinanceiro> findByEspacoIdOrderByDataDescIdDesc(Long espacoId, Pageable pageable);

    /** Busca por id **dentro** do espaço: lançamento de outro espaço é indistinguível de inexistente (404). */
    Optional<LancamentoFinanceiro> findByIdAndEspacoId(Long id, Long espacoId);

    /**
     * Pernas de uma transferência do espaço, em ordem de id (determinística para editar/excluir em par). O grupo de
     * outro espaço não retorna linha: a consulta filtra o espaço e a RLS é a segunda camada (F1-T04).
     */
    List<LancamentoFinanceiro> findByEspacoIdAndGrupoTransferenciaIdOrderByIdAsc(
        Long espacoId, UUID grupoTransferenciaId);

    /** Existe lançamento nesta conta? Bloqueia a exclusão da conta com histórico (RC-07). */
    boolean existsByEspacoIdAndContaId(Long espacoId, Long contaId);

    /** Existe lançamento nesta categoria? Bloqueia a exclusão da categoria com histórico (RC-07). */
    boolean existsByEspacoIdAndCategoriaId(Long espacoId, Long categoriaId);

    /**
     * Remove os lançamentos do espaço antes de categorias/contas (exclusão de conta, LGPD). As FKs compostas da
     * V011 são {@code ON DELETE RESTRICT}: a ordem lançamentos → categorias → contas é obrigatória.
     */
    @Modifying
    @Query("delete from LancamentoFinanceiro l where l.espacoId = :espacoId")
    int removerDoEspaco(@Param("espacoId") Long espacoId);

    /**
     * Soma assinada dos lançamentos <b>pagos</b> da conta até o limite, para o saldo realizado (RN-010, F1-T05).
     *
     * <p>O agrupamento por tipo/direção deixa o sinal (RN-012) no serviço, em Java — o SQL não repete a regra e
     * não usa {@code CASE}, que variaria entre H2 e PostgreSQL. A âncora {@code data >= :dataSaldoInicial} é a
     * RN-014: lançamento anterior ao saldo inicial não entra; {@code pagoEm >= :dataSaldoInicial} evita contar de
     * novo um pagamento que o saldo inicial já reflete. O filtro principal usa o índice
     * {@code (espaco_id, conta_id, data)} da V011; {@code pago_em} é filtrado sobre ele.</p>
     */
    @Query("""
        select l.tipo as tipo, l.direcaoTransferencia as direcao, l.direcaoAjuste as direcaoAjuste,
               sum(l.valorCentavos) as total
          from LancamentoFinanceiro l
         where l.espacoId = :espacoId
           and l.contaId = :contaId
           and l.pagoEm is not null
           and l.pagoEm >= :dataSaldoInicial
           and l.pagoEm <= :limite
           and l.data >= :dataSaldoInicial
         group by l.tipo, l.direcaoTransferencia, l.direcaoAjuste
        """)
    List<SomatorioLancamento> somarPagosPorTipo(@Param("espacoId") Long espacoId,
                                                @Param("contaId") Long contaId,
                                                @Param("dataSaldoInicial") LocalDate dataSaldoInicial,
                                                @Param("limite") LocalDate limite);

    /**
     * Soma assinada dos lançamentos <b>pendentes</b> com competência até o limite, para o saldo previsto
     * (RN-011, F1-T05). Mesma âncora da RN-014 e mesmo agrupamento do realizado.
     */
    @Query("""
        select l.tipo as tipo, l.direcaoTransferencia as direcao, l.direcaoAjuste as direcaoAjuste,
               sum(l.valorCentavos) as total
          from LancamentoFinanceiro l
         where l.espacoId = :espacoId
           and l.contaId = :contaId
           and l.pagoEm is null
           and l.data <= :limite
           and l.data >= :dataSaldoInicial
         group by l.tipo, l.direcaoTransferencia, l.direcaoAjuste
        """)
    List<SomatorioLancamento> somarPendentesPorTipo(@Param("espacoId") Long espacoId,
                                                    @Param("contaId") Long contaId,
                                                    @Param("dataSaldoInicial") LocalDate dataSaldoInicial,
                                                    @Param("limite") LocalDate limite);

    /** Agregado por tipo/direções; o sinal de RN-012 é aplicado pelo serviço de saldo. */
    interface SomatorioLancamento {

        TipoLancamento getTipo();

        DirecaoTransferencia getDirecao();

        DirecaoAjuste getDirecaoAjuste();

        Long getTotal();
    }
}
