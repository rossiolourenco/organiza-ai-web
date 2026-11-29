package br.com.organizaai.backend.config;

/**
 * Dados de um módulo que precisam sair quando o titular exclui a própria conta
 * ({@code DELETE /api/usuarios/conta}, ADR-0005).
 *
 * <p>O núcleo invoca as implementações no fluxo existente sem importar o pacote do módulo — a dependência é de
 * mão única, do módulo para o núcleo, pelo mesmo motivo de {@link ModuloHabilitado} (ARQUITETURA §2.2). A
 * implementação roda na mesma transação da exclusão da conta: se falhar, a exclusão inteira é desfeita
 * (fail closed, RC-07).</p>
 */
public interface ExclusaoContaModulo {

    /**
     * Remove os dados do usuário nos módulos, antes de a linha de {@code usuarios} ser apagada.
     *
     * @param usuarioId titular que está excluindo a conta
     */
    void excluirDadosDoUsuario(Long usuarioId);
}
