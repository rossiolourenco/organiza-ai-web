package br.com.organizaai.backend.config;

/**
 * Módulo da aplicação que pode ser ligado ou desligado por configuração (ADR-0002).
 *
 * <p>O núcleo enumera as implementações para montar {@code GET /api/modulos} sem importar o
 * pacote do módulo — a dependência é de mão única, do módulo para o núcleo (ARQUITETURA §2.2).</p>
 */
public interface ModuloHabilitado {

    /** Identificador público do módulo no contrato de {@code GET /api/modulos} (ex.: {@code financas}). */
    String id();

    /** {@code true} quando o módulo está ligado no ambiente atual. */
    boolean habilitado();
}
