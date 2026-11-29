package br.com.organizaai.backend.financas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Espaço financeiro: dono dos dados do módulo Finanças (ADR-0005).
 *
 * <p>Enquanto só existe o espaço pessoal, {@code dono_usuario_id} é único ({@code uk_espacos_dono_usuario})
 * — é a chave que torna a criação automática idempotente. A Fase 4, ao criar espaços compartilhados, troca
 * a unicidade por índice parcial numa migration própria.</p>
 *
 * <p>Os tipos seguem o {@code MODELO-DE-DADOS.md} e são fixados por {@link JdbcTypeCode} (e não por
 * {@code columnDefinition}), porque o {@code ddl-auto=validate} compara o tipo JDBC esperado com o do banco:
 * {@code CHAR} para {@code moeda_padrao} e {@code SMALLINT} para {@code dia_inicio_mes}. Trocar o
 * {@link JdbcTypeCode} por {@code VARCHAR}/{@code INTEGER} quebra a subida contra PostgreSQL
 * ({@code bpchar}/{@code int2}); {@code EspacoMapeamentoTests} guarda essa decisão.</p>
 */
@Entity
@Table(name = "espacos", uniqueConstraints =
    @UniqueConstraint(name = "uk_espacos_dono_usuario", columnNames = "dono_usuario_id"))
public class Espaco {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String nome;

    @Column(name = "dono_usuario_id", nullable = false)
    private Long donoUsuarioId;

    /** {@code moeda_padrao CHAR(3)} do modelo; {@code CHAR} é o tipo JDBC esperado na validação. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "moeda_padrao", nullable = false, length = 3)
    private String moedaPadrao = "BRL";

    @Column(nullable = false, length = 40)
    private String fuso = "America/Sao_Paulo";

    /** {@code dia_inicio_mes SMALLINT} do modelo; {@code Short} + {@code SMALLINT} evitam o mismatch com int2. */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "dia_inicio_mes", nullable = false)
    private Short diaInicioMes = (short) 1;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm = Instant.now();

    public Espaco() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public Long getDonoUsuarioId() { return donoUsuarioId; }
    public void setDonoUsuarioId(Long donoUsuarioId) { this.donoUsuarioId = donoUsuarioId; }
    public String getMoedaPadrao() { return moedaPadrao; }
    public void setMoedaPadrao(String moedaPadrao) { this.moedaPadrao = moedaPadrao; }
    public String getFuso() { return fuso; }
    public void setFuso(String fuso) { this.fuso = fuso; }
    public Short getDiaInicioMes() { return diaInicioMes; }
    public void setDiaInicioMes(Short diaInicioMes) { this.diaInicioMes = diaInicioMes; }
    public Instant getCriadoEm() { return criadoEm; }
    public void setCriadoEm(Instant criadoEm) { this.criadoEm = criadoEm; }
}
