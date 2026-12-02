package br.com.organizaai.backend.financas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Conta financeira do espaço (RF-010, RF-011, RF-013; {@code MODELO-DE-DADOS.md}, {@code V009}).
 *
 * <p>Pertence ao espaço ({@code espaco_id}), nunca ao usuário: a RLS da V009 filtra por {@code app.espaco_id} e
 * toda consulta do repositório recebe o espaço resolvido pelo servidor (ADR-0005, ADR-0006).</p>
 *
 * <p><b>Editável</b> (ADR-0008): toda alteração passa pelo serviço com trilha em {@code auditoria_financeira}.
 * {@link #versao} é o controle otimista (RN-103) — a segunda gravação concorrente recebe
 * {@code CONFLITO_CONCORRENCIA} (409) e o cliente recarrega.</p>
 *
 * <p><b>Tipos:</b> {@code moeda} é {@code CHAR(3)} no modelo e é fixada por {@link JdbcTypeCode} (mesmo motivo do
 * {@code Espaco}: o {@code ddl-auto=validate} compara o tipo JDBC esperado). As datas de negócio são
 * {@link LocalDate} ({@code DATE} sem fuso) e os instantes são {@link Instant} ({@code TIMESTAMPTZ}).
 * {@code saldo_inicial_centavos} aceita negativo (a conta pode começar no cheque especial, RN-010) e não é
 * calculado aqui — saldo realizado/previsto é a F1-T05.</p>
 */
@Entity
@Table(name = "contas_financeiras", uniqueConstraints = {
    // Destino da FK composta de lancamentos.conta_id (V011): a conta precisa ser do mesmo espaço.
    @UniqueConstraint(name = "uk_contas_financeiras_espaco_id",
        columnNames = {"espaco_id", "id"})
})
public class ContaFinanceira {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "espaco_id", nullable = false)
    private Long espacoId;

    @Column(nullable = false, length = 80)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoConta tipo;

    /** Centavos (ADR-0003); pode ser negativo e nunca passa por ponto flutuante. */
    @Column(name = "saldo_inicial_centavos", nullable = false)
    private long saldoInicialCentavos;

    /** Data de negócio ({@code DATE}, sem fuso): base do saldo realizado (RN-010). */
    @Column(name = "data_saldo_inicial", nullable = false)
    private LocalDate dataSaldoInicial;

    /** {@code moeda CHAR(3)} do modelo; {@code CHAR} é o tipo JDBC esperado na validação. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String moeda = "BRL";

    @Column(length = 7)
    private String cor;

    @Column(length = 40)
    private String icone;

    /** {@code NULL} = ativa; preenchido = arquivada (some das listas, mantém histórico — RF-013). */
    @Column(name = "arquivado_em")
    private Instant arquivadoEm;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm = Instant.now();

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm = Instant.now();

    /** Controle otimista (RN-103): {@code versao INTEGER NOT NULL DEFAULT 0} na V009. */
    @Version
    @Column(nullable = false)
    private Integer versao = 0;

    public ContaFinanceira() {
    }

    public boolean arquivada() {
        return arquivadoEm != null;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEspacoId() { return espacoId; }
    public void setEspacoId(Long espacoId) { this.espacoId = espacoId; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public TipoConta getTipo() { return tipo; }
    public void setTipo(TipoConta tipo) { this.tipo = tipo; }
    public long getSaldoInicialCentavos() { return saldoInicialCentavos; }

    /**
     * Centavos (ADR-0003); pode ser negativo (RN-010). O único caminho de escrita é o serviço, que valida o teto
     * seguro {@code [-(2^53 - 1), 2^53 - 1]} antes de gravar (DD-05); chamar o setter direto não valida.
     */
    public void setSaldoInicialCentavos(long saldoInicialCentavos) {
        this.saldoInicialCentavos = saldoInicialCentavos;
    }
    public LocalDate getDataSaldoInicial() { return dataSaldoInicial; }
    public void setDataSaldoInicial(LocalDate dataSaldoInicial) { this.dataSaldoInicial = dataSaldoInicial; }
    public String getMoeda() { return moeda; }
    public void setMoeda(String moeda) { this.moeda = moeda; }
    public String getCor() { return cor; }
    public void setCor(String cor) { this.cor = cor; }
    public String getIcone() { return icone; }
    public void setIcone(String icone) { this.icone = icone; }
    public Instant getArquivadoEm() { return arquivadoEm; }
    public void setArquivadoEm(Instant arquivadoEm) { this.arquivadoEm = arquivadoEm; }
    public Instant getCriadoEm() { return criadoEm; }
    public void setCriadoEm(Instant criadoEm) { this.criadoEm = criadoEm; }
    public Instant getAtualizadoEm() { return atualizadoEm; }
    public void setAtualizadoEm(Instant atualizadoEm) { this.atualizadoEm = atualizadoEm; }
    public Integer getVersao() { return versao; }
    public void setVersao(Integer versao) { this.versao = versao; }
}
