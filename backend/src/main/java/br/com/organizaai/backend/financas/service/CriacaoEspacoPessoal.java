package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.MembroEspaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.MembroEspacoRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava o espaço pessoal e o vínculo {@code DONO} numa transação própria.
 *
 * <p>A transação separada é o que permite a {@link EspacoPessoalService} recuperar de uma corrida: o conflito
 * de unicidade aborta só esta transação, e a requisição perdedora relê o espaço gravado pela vencedora.</p>
 */
@Component
public class CriacaoEspacoPessoal {

    private final EspacoRepository espacos;
    private final MembroEspacoRepository membros;

    public CriacaoEspacoPessoal(EspacoRepository espacos, MembroEspacoRepository membros) {
        this.espacos = espacos;
        this.membros = membros;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Espaco criar(Long usuarioId) {
        Espaco espaco = new Espaco();
        espaco.setNome(EspacoPessoalService.NOME_ESPACO_PESSOAL);
        espaco.setDonoUsuarioId(usuarioId);
        // Flush explícito: o conflito de uk_espacos_dono_usuario acontece aqui, dentro do try do chamador.
        Espaco salvo = espacos.saveAndFlush(espaco);
        membros.save(new MembroEspaco(salvo.getId(), usuarioId, PapelEspaco.DONO));
        return salvo;
    }
}
