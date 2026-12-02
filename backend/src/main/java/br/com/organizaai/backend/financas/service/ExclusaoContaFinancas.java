package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.config.ExclusaoContaModulo;
import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.repository.MembroEspacoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Cobre o espaço financeiro na exclusão de conta (ADR-0005, RC-06).
 *
 * <p>Espaço cujo dono é o titular e que não tem outro {@code DONO} é apagado com os vínculos. Espaço com outro
 * {@code DONO} (Fase 4) passa a posse para o {@code DONO} mais antigo e o titular sai. Em todos os espaços o
 * vínculo do titular é removido. Roda na transação da {@code ContaService}.</p>
 *
 * <p>Com a RLS (F0-T06), o contexto é definido em duas etapas: o usuário do titular antes de listar os próprios
 * espaços e o espaço de cada iteração antes de ler/transferir/apagar — o espaço em contexto é o que permite
 * alcançar a linha de {@code espacos} e os vínculos de um espaço que já não será do titular.</p>
 */
@Service
public class ExclusaoContaFinancas implements ExclusaoContaModulo {

    private final EspacoRepository espacos;
    private final MembroEspacoRepository membros;
    private final CategoriaFinanceiraRepository categorias;
    private final LancamentoFinanceiroRepository lancamentos;
    private final ContextoEspacoRls contextoRls;

    public ExclusaoContaFinancas(EspacoRepository espacos, MembroEspacoRepository membros,
                                 CategoriaFinanceiraRepository categorias,
                                 LancamentoFinanceiroRepository lancamentos,
                                 ContextoEspacoRls contextoRls) {
        this.espacos = espacos;
        this.membros = membros;
        this.categorias = categorias;
        this.lancamentos = lancamentos;
        this.contextoRls = contextoRls;
    }

    @Override
    @Transactional
    public void excluirDadosDoUsuario(Long usuarioId) {
        contextoRls.definirUsuario(usuarioId);
        List<Espaco> proprios = espacos.findAllByDonoUsuarioId(usuarioId);
        for (Espaco espaco : proprios) {
            contextoRls.definirEspaco(espaco.getId());
            List<Long> outrosDonos = membros.buscarOutrosComPapel(espaco.getId(), PapelEspaco.DONO, usuarioId);
            if (outrosDonos.isEmpty()) {
                // As FKs de lancamentos para conta/categoria são RESTRICT (V011): os lançamentos saem antes das
                // filhas/raízes de categoria e do espaço (que apaga as contas por CASCADE). A ordem filhas →
                // raízes da FK autorreferente (V010) é mantida; cobre também o H2 (sem FK) e a LGPD.
                lancamentos.removerDoEspaco(espaco.getId());
                categorias.removerTodasDoEspaco(espaco.getId());
                membros.removerVinculosDoEspaco(espaco.getId());
                espacos.delete(espaco);
            } else {
                // A política de UPDATE de `espacos` só aceita a troca de dono quando o espaço está marcado na
                // variável `app.transferencia_posse` (V007): o titular deixa de ser dono na mesma transação.
                contextoRls.definirTransferenciaDePosse(espaco.getId());
                espaco.setDonoUsuarioId(outrosDonos.get(0));
                // Flush imediato: a marca abaixo vale só para UM espaço. Se o UPDATE ficasse para o flush final
                // do método, `app.transferencia_posse` já apontaria para o último espaço do laço e o WITH CHECK
                // falharia no titular com mais de um espaço (Fase 4).
                espacos.saveAndFlush(espaco);
            }
        }
        // Remove o titular dos espaços restantes (DONO transferido, EDITOR ou LEITOR).
        // O flush garante que as exclusões de espaço cheguem ao banco antes de a conta ser apagada:
        // `espacos.dono_usuario_id` não tem cascade e a FK falharia se a ordem se invertesse.
        espacos.flush();
        membros.removerVinculosDoUsuario(usuarioId);
    }
}
