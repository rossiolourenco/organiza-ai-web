package br.com.organizaai.backend.financas.dominio;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Erro de negócio do módulo Finanças (ADR-0007). Java puro: sem Spring/JPA, para que o
 * domínio continue testável sem contexto. O status HTTP é um {@code int} e é convertido
 * em Problem Details pelo {@code ErrosFinancasApi}.
 */
public abstract class ErroDominio extends RuntimeException {

    /** RC-02: code público em UPPER_SNAKE_CASE, sem acento e sem espaços. */
    private static final Pattern CODIGO_VALIDO = Pattern.compile("^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)*$");

    private final String codigo;
    private final int status;
    private final String titulo;
    private final List<ErroCampo> campos;

    protected ErroDominio(String codigo, int status, String mensagem) {
        this(codigo, status, null, mensagem, List.of());
    }

    protected ErroDominio(String codigo, int status, String titulo, String mensagem,
                          List<ErroCampo> campos) {
        super(mensagem);
        if (codigo == null || codigo.isBlank()) {
            throw new IllegalStateException("codigo obrigatório");
        }
        if (!CODIGO_VALIDO.matcher(codigo).matches()) {
            throw new IllegalStateException("codigo deve estar em UPPER_SNAKE_CASE: " + codigo);
        }
        this.codigo = codigo;
        this.status = status;
        this.titulo = titulo;
        this.campos = campos == null ? List.of() : List.copyOf(campos);
    }

    public String codigo() {
        return codigo;
    }

    public int status() {
        return status;
    }

    public String titulo() {
        return titulo;
    }

    public List<ErroCampo> campos() {
        return campos;
    }
}
