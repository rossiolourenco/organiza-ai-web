package br.com.organizaai.backend.financas.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Atualização de categoria financeira ({@code PUT /api/financas/categorias/{id}}, F1-T02).
 *
 * <p>Substituição de nome, cor e ícone (RC-04). {@code natureza} e {@code categoriaPaiId} são opcionais e, se
 * enviados, precisam ser iguais aos atuais: a natureza é imutável (RN-071) e a relação pai/filha é definida na
 * criação (mover categoria entre níveis não está no escopo). {@code categoriaPaiId} explícito como {@code null}
 * numa filha também é divergência (a filha não vira raiz), enquanto na raiz o {@code null} explícito continua
 * válido. {@code versao} é obrigatória (RN-103): é a versão que o cliente leu e quer sobrescrever; divergência
 * vira 409 {@code CONFLITO_CONCORRENCIA}.</p>
 *
 * <p>É uma classe (e não um record) porque o {@link #setCategoriaPaiId(Long)} marca se o campo veio no JSON —
 * ausente e {@code null} explícito têm significados diferentes. Os accessors no estilo record mantêm o serviço
 * legível.</p>
 */
public class CategoriaFinanceiraAtualizacaoRequest {

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 60, message = "Nome deve ter até 60 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Nome deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    private String nome;

    @Pattern(regexp = "RECEITA|DESPESA",
        message = "Natureza inválida. Use RECEITA ou DESPESA.")
    private String natureza;

    @Positive(message = "Categoria pai inválida.")
    private Long categoriaPaiId;

    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Cor deve estar no formato #RRGGBB.")
    private String cor;

    @Size(max = 40, message = "Ícone deve ter até 40 caracteres.")
    @Pattern(regexp = "^$|^[a-z0-9][a-z0-9-]{0,39}$",
        message = "Ícone deve usar apenas minúsculas, números e hífen, até 40 caracteres.")
    private String icone;

    @NotNull(message = "Versão obrigatória.")
    @Min(value = 0, message = "Versão inválida.")
    private Integer versao;

    /** {@code true} quando o JSON trouxe {@code categoriaPaiId}, mesmo que o valor seja {@code null}. */
    @JsonIgnore
    private boolean categoriaPaiIdInformado;

    /** Construtor do Jackson. */
    public CategoriaFinanceiraAtualizacaoRequest() {
    }

    public String nome() {
        return nome;
    }

    public String natureza() {
        return natureza;
    }

    public Long categoriaPaiId() {
        return categoriaPaiId;
    }

    public boolean categoriaPaiIdInformado() {
        return categoriaPaiIdInformado;
    }

    public String cor() {
        return cor;
    }

    public String icone() {
        return icone;
    }

    public Integer versao() {
        return versao;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public void setNatureza(String natureza) {
        this.natureza = natureza;
    }

    /**
     * Setter chamado pelo Jackson quando (e somente quando) o campo aparece no JSON; o marcador é o que permite
     * recusar {@code null} explícito numa filha sem quebrar o cliente que omite o campo.
     */
    public void setCategoriaPaiId(Long categoriaPaiId) {
        this.categoriaPaiId = categoriaPaiId;
        this.categoriaPaiIdInformado = true;
    }

    public void setCor(String cor) {
        this.cor = cor;
    }

    public void setIcone(String icone) {
        this.icone = icone;
    }

    public void setVersao(Integer versao) {
        this.versao = versao;
    }
}
