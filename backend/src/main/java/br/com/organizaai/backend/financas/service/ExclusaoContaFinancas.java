package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.config.ExclusaoContaModulo;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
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
 */
@Service
public class ExclusaoContaFinancas implements ExclusaoContaModulo {

    private final EspacoRepository espacos;
    private final MembroEspacoRepository membros;

    public ExclusaoContaFinancas(EspacoRepository espacos, MembroEspacoRepository membros) {
        this.espacos = espacos;
        this.membros = membros;
    }

    @Override
    @Transactional
    public void excluirDadosDoUsuario(Long usuarioId) {
        List<Espaco> proprios = espacos.findAllByDonoUsuarioId(usuarioId);
        for (Espaco espaco : proprios) {
            List<Long> outrosDonos = membros.buscarOutrosComPapel(espaco.getId(), PapelEspaco.DONO, usuarioId);
            if (outrosDonos.isEmpty()) {
                membros.removerVinculosDoEspaco(espaco.getId());
                espacos.delete(espaco);
            } else {
                espaco.setDonoUsuarioId(outrosDonos.get(0));
                espacos.save(espaco);
            }
        }
        // Remove o titular dos espaços restantes (DONO transferido, EDITOR ou LEITOR).
        // O flush garante que as exclusões de espaço cheguem ao banco antes de a conta ser apagada:
        // `espacos.dono_usuario_id` não tem cascade e a FK falharia se a ordem se invertesse.
        espacos.flush();
        membros.removerVinculosDoUsuario(usuarioId);
    }
}
