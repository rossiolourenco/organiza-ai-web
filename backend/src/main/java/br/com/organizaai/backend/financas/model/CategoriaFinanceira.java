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
import org.hibernate.annotations.Check;

import java.time.Instant;

/**
 * Categoria financeira de receita ou despesa (RF-020..022; {@code MODELO-DE-DADOS.md}, {@code V010}).
 *
 * <p>Pertence ao espaço ({@code espaco_id}), nunca ao usuário: a RLS da V010 filtra por {@code app.espaco_id}
 * e toda consulta do repositório recebe o espaço resolvido pelo servidor (ADR-0005, ADR-0006).</p>
 *
 * <p><b>Hierarquia:</b> {@link #categoriaPaiId} nulo é raiz; preenchido é filha de uma raiz (máximo dois níveis,
 * RN-070). A filha herda a natureza da raiz (RN-071) e a relação pai/filha não muda depois da criação. A FK do
 * pai é {@code RESTRICT} (nunca apaga filhas em cascata) e a FK composta da V010 exige que o pai seja do mesmo
 * espaço; o serviço recusa excluir uma raiz com filhas. A exclusão do espaço apaga as categorias pelo
 * {@code ON DELETE CASCADE} da FK de {@code espaco_id}, depois de {@code ExclusaoContaFinancas} remover as
 * filhas e as raízes (LGPD).</p>
 *
 * <p><b>Editável</b> (ADR-0008): toda alteração passa pelo serviço com trilha em {@code auditoria_financeira}.
 * {@link #versao} é o controle otimista (RN-103; ARQUITETURA §3 — toda entidade financeira editável nasce com
 * {@code @Version}). A unicidade de nome por espaço/pai/natureza é garantida pelos índices da V010 e pela
 * pré-checagem do serviço.</p>
 */
@Entity
@Table(name = "categorias_financeiras", uniqueConstraints = {
    @UniqueConstraint(name = "uk_categorias_financeiras_nome",
        columnNames = {"espaco_id", "categoria_pai_id", "nome", "natureza"}),
    // Destino da FK composta do PostgreSQL: o par (espaco_id, id) identifica a categoria dentro do espaço.
    @UniqueConstraint(name = "uk_categorias_financeiras_espaco_id",
        columnNames = {"espaco_id", "id"})
})
// Espelha o CHECK da V010 no H2 (o Hibernate não mapeia a FK composta): a categoria nunca é pai de si mesma.
@Check(name = "ck_categorias_financeiras_pai_proprio",
    constraints = "categoria_pai_id IS NULL OR categoria_pai_id <> id")
public class CategoriaFinanceira {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "espaco_id", nullable = false)
    private Long espacoId;

    /** {@code NULL} = raiz; preenchido = filha de uma raiz (dois níveis, RN-070). */
    @Column(name = "categoria_pai_id")
    private Long categoriaPaiId;

    @Column(nullable = false, length = 60)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private NaturezaCategoria natureza;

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

    /** Controle otimista (RN-103): {@code versao INTEGER NOT NULL DEFAULT 0} na V010. */
    @Version
    @Column(nullable = false)
    private Integer versao = 0;

    public CategoriaFinanceira() {
    }

    public boolean raiz() {
        return categoriaPaiId == null;
    }

    public boolean arquivada() {
        return arquivadoEm != null;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEspacoId() { return espacoId; }
    public void setEspacoId(Long espacoId) { this.espacoId = espacoId; }
    public Long getCategoriaPaiId() { return categoriaPaiId; }
    public void setCategoriaPaiId(Long categoriaPaiId) { this.categoriaPaiId = categoriaPaiId; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public NaturezaCategoria getNatureza() { return natureza; }
    public void setNatureza(NaturezaCategoria natureza) { this.natureza = natureza; }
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
