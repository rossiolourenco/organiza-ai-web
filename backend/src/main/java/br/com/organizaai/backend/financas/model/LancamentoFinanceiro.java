package br.com.organizaai.backend.financas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Lançamento de receita ou despesa do espaço (RF-030/031/033, F1-T03; transferência na F1-T04; ajuste de saldo na
 * F1-T07 — RF-014; {@code MODELO-DE-DADOS.md}, {@code V011}/{@code V012}/{@code V013}).
 *
 * <p>Pertence ao espaço ({@code espaco_id}), nunca ao usuário: a RLS da V011 filtra por {@code app.espaco_id} e
 * toda consulta do repositório recebe o espaço resolvido pelo servidor (ADR-0005, ADR-0006).</p>
 *
 * <p><b>Dinheiro:</b> {@link #valorCentavos} é {@code long} positivo (ADR-0003); o sinal vem do {@link #tipo} e da
 * direção — transferência {@code SAIDA}/{@code ENTRADA}, ajuste {@code POSITIVO}/{@code NEGATIVO} — (RN-012) e
 * {@link #moeda} é a da conta. Nenhum cálculo de saldo acontece aqui — saldo realizado/previsto é a F1-T05.</p>
 *
 * <p><b>Transferência</b> (RN-020..022, F1-T04): duas linhas com o mesmo {@link #grupoTransferenciaId} e
 * {@link #direcaoTransferencia} opostas, uma por conta, mesmo valor/moeda/data/descrição e sem categoria. As
 * colunas são nulas nos tipos receita/despesa (CHECK da V012, espelhado aqui).</p>
 *
 * <p><b>Ajuste de saldo</b> (RF-014, F1-T07): uma linha {@link TipoLancamento#AJUSTE} com {@link #direcaoAjuste}
 * {@code POSITIVO}/{@code NEGATIVO}, conta obrigatória e sem categoria (CHECK da V013, espelhado aqui).</p>
 *
 * <p><b>Editável</b> (ADR-0008, RN-110): toda alteração passa pelo serviço com trilha em
 * {@code auditoria_financeira}. {@link #versao} é o controle otimista (RN-103) — a segunda gravação concorrente
 * recebe {@code CONFLITO_CONCORRENCIA} (409) e o cliente recarrega. A perna de transferência só é editada em par
 * pelo {@code TransferenciaService} e o ajuste só pela rota própria ({@code AjusteSaldoService}); a rota individual
 * de lançamento recusa os dois.</p>
 *
 * <p><b>Futuro:</b> {@code conta_id}/{@code categoria_id} são nulos no banco para a compra no cartão (F2); para os
 * tipos desta tarefa o CHECK e o serviço exigem conta (a transferência e o ajuste exigem e não têm categoria). As
 * FKs compostas da V011 exigem o mesmo espaço ({@code ON DELETE RESTRICT}); os campos de cartão/parcelamento
 * entram com suas tarefas.</p>
 */
@Entity
@Table(name = "lancamentos")
// Espelha os CHECKs da V011/V012/V013 no H2 dos testes rápidos (o Hibernate não mapeia as FKs compostas nem os
// índices parciais).
@Check(name = "ck_lancamentos_tipo", constraints = "tipo IN ('RECEITA', 'DESPESA', 'TRANSFERENCIA', 'AJUSTE')")
@Check(name = "ck_lancamentos_valor_positivo", constraints = "valor_centavos > 0")
@Check(name = "ck_lancamentos_conta_obrigatoria",
    constraints = "tipo NOT IN ('RECEITA', 'DESPESA') OR conta_id IS NOT NULL")
@Check(name = "ck_lancamentos_categoria_obrigatoria",
    constraints = "tipo NOT IN ('RECEITA', 'DESPESA') OR categoria_id IS NOT NULL")
@Check(name = "ck_lancamentos_transferencia_obrigatoria",
    constraints = "tipo <> 'TRANSFERENCIA' OR (grupo_transferencia_id IS NOT NULL"
        + " AND direcao_transferencia IS NOT NULL AND conta_id IS NOT NULL AND categoria_id IS NULL)")
@Check(name = "ck_lancamentos_transferencia_exclusiva",
    constraints = "(grupo_transferencia_id IS NULL AND direcao_transferencia IS NULL)"
        + " OR tipo = 'TRANSFERENCIA'")
@Check(name = "ck_lancamentos_direcao_transferencia",
    constraints = "direcao_transferencia IS NULL OR direcao_transferencia IN ('SAIDA', 'ENTRADA')")
@Check(name = "ck_lancamentos_ajuste_obrigatoria",
    constraints = "tipo <> 'AJUSTE' OR (direcao_ajuste IS NOT NULL"
        + " AND conta_id IS NOT NULL AND categoria_id IS NULL)")
@Check(name = "ck_lancamentos_ajuste_exclusiva",
    constraints = "direcao_ajuste IS NULL OR tipo = 'AJUSTE'")
@Check(name = "ck_lancamentos_direcao_ajuste",
    constraints = "direcao_ajuste IS NULL OR direcao_ajuste IN ('POSITIVO', 'NEGATIVO')")
public class LancamentoFinanceiro {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "espaco_id", nullable = false)
    private Long espacoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoLancamento tipo;

    @Column(nullable = false, length = 200)
    private String descricao;

    /** Centavos positivos (ADR-0003); o sinal vem do tipo (RN-012). */
    @Column(name = "valor_centavos", nullable = false)
    private long valorCentavos;

    /** {@code moeda CHAR(3)} da conta; {@code CHAR} é o tipo JDBC esperado na validação. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String moeda = "BRL";

    /** Data de competência/ocorrência ({@code DATE}, sem fuso — RN-080). */
    @Column(nullable = false)
    private LocalDate data;

    /** {@code NULL} = pendente; preenchido = pago (RF-031). */
    @Column(name = "pago_em")
    private LocalDate pagoEm;

    /** Conta do espaço; nula apenas nos tipos futuros (cartão/transferência). */
    @Column(name = "conta_id")
    private Long contaId;

    /** Categoria do espaço; nula apenas na transferência (e nos tipos futuros de cartão). */
    @Column(name = "categoria_id")
    private Long categoriaId;

    /**
     * Identificador do par de pernas (UUID gerado pelo servidor, RN-020); nulo fora de transferência. Não há FK:
     * o grupo não é uma entidade, é a chave de agrupamento das duas linhas (índice único parcial da V012 garante
     * uma perna por direção).
     */
    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "grupo_transferencia_id")
    private UUID grupoTransferenciaId;

    /** Direção da perna de transferência ({@code SAIDA} na origem, {@code ENTRADA} no destino); nula fora dela. */
    @Enumerated(EnumType.STRING)
    @Column(name = "direcao_transferencia", length = 7)
    private DirecaoTransferencia direcaoTransferencia;

    /**
     * Direção do ajuste de saldo ({@code POSITIVO} = entrada, {@code NEGATIVO} = saída — RN-012); nula fora do tipo
     * {@code AJUSTE} (F1-T07, V013).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "direcao_ajuste", length = 8)
    private DirecaoAjuste direcaoAjuste;

    /** Texto livre do usuário (TEXT); limite de 2000 aplicado na borda/serviço. */
    @Column(columnDefinition = "TEXT")
    private String observacao;

    /** Autoria técnica; a trilha guarda o ator de negócio. */
    @Column(name = "criado_por")
    private Long criadoPor;

    @Column(name = "atualizado_por")
    private Long atualizadoPor;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm = Instant.now();

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm = Instant.now();

    /** Controle otimista (RN-103): {@code versao INTEGER NOT NULL DEFAULT 0} na V011. */
    @Version
    @Column(nullable = false)
    private Integer versao = 0;

    public LancamentoFinanceiro() {
    }

    public boolean pago() {
        return pagoEm != null;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEspacoId() { return espacoId; }
    public void setEspacoId(Long espacoId) { this.espacoId = espacoId; }
    public TipoLancamento getTipo() { return tipo; }
    public void setTipo(TipoLancamento tipo) { this.tipo = tipo; }
    public String getDescricao() { return descricao; }
    public void setDescricao(String descricao) { this.descricao = descricao; }
    public long getValorCentavos() { return valorCentavos; }
    public void setValorCentavos(long valorCentavos) { this.valorCentavos = valorCentavos; }
    public String getMoeda() { return moeda; }
    public void setMoeda(String moeda) { this.moeda = moeda; }
    public LocalDate getData() { return data; }
    public void setData(LocalDate data) { this.data = data; }
    public LocalDate getPagoEm() { return pagoEm; }
    public void setPagoEm(LocalDate pagoEm) { this.pagoEm = pagoEm; }
    public Long getContaId() { return contaId; }
    public void setContaId(Long contaId) { this.contaId = contaId; }
    public Long getCategoriaId() { return categoriaId; }
    public void setCategoriaId(Long categoriaId) { this.categoriaId = categoriaId; }
    public UUID getGrupoTransferenciaId() { return grupoTransferenciaId; }
    public void setGrupoTransferenciaId(UUID grupoTransferenciaId) {
        this.grupoTransferenciaId = grupoTransferenciaId;
    }
    public DirecaoTransferencia getDirecaoTransferencia() { return direcaoTransferencia; }
    public void setDirecaoTransferencia(DirecaoTransferencia direcaoTransferencia) {
        this.direcaoTransferencia = direcaoTransferencia;
    }
    public DirecaoAjuste getDirecaoAjuste() { return direcaoAjuste; }
    public void setDirecaoAjuste(DirecaoAjuste direcaoAjuste) { this.direcaoAjuste = direcaoAjuste; }
    public String getObservacao() { return observacao; }
    public void setObservacao(String observacao) { this.observacao = observacao; }
    public Long getCriadoPor() { return criadoPor; }
    public void setCriadoPor(Long criadoPor) { this.criadoPor = criadoPor; }
    public Long getAtualizadoPor() { return atualizadoPor; }
    public void setAtualizadoPor(Long atualizadoPor) { this.atualizadoPor = atualizadoPor; }
    public Instant getCriadoEm() { return criadoEm; }
    public void setCriadoEm(Instant criadoEm) { this.criadoEm = criadoEm; }
    public Instant getAtualizadoEm() { return atualizadoEm; }
    public void setAtualizadoEm(Instant atualizadoEm) { this.atualizadoEm = atualizadoEm; }
    public Integer getVersao() { return versao; }
    public void setVersao(Integer versao) { this.versao = versao; }
}
