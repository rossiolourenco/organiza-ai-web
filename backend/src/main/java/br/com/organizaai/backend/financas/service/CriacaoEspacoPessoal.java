package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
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
 *
 * <p>Por ser uma transação nova, ela precisa do próprio contexto de RLS (F0-T06): o usuário é definido antes do
 * {@code INSERT} de {@code espacos} (política de bootstrap por {@code dono_usuario_id}) e o id do espaço recém-
 * criado antes do vínculo em {@code espaco_membros} (política de escrita por {@code espaco_id}).</p>
 */
@Component
public class CriacaoEspacoPessoal {

    private final EspacoRepository espacos;
    private final MembroEspacoRepository membros;
    private final ContextoEspacoRls contextoRls;
    private final CategoriasPadraoService categoriasPadrao;

    public CriacaoEspacoPessoal(EspacoRepository espacos, MembroEspacoRepository membros,
                                ContextoEspacoRls contextoRls, CategoriasPadraoService categoriasPadrao) {
        this.espacos = espacos;
        this.membros = membros;
        this.contextoRls = contextoRls;
        this.categoriasPadrao = categoriasPadrao;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Espaco criar(Long usuarioId) {
        contextoRls.definirUsuario(usuarioId);
        Espaco espaco = new Espaco();
        espaco.setNome(EspacoPessoalService.NOME_ESPACO_PESSOAL);
        espaco.setDonoUsuarioId(usuarioId);
        // Flush explícito: o conflito de uk_espacos_dono_usuario acontece aqui, dentro do try do chamador.
        Espaco salvo = espacos.saveAndFlush(espaco);
        contextoRls.definirEspaco(salvo.getId());
        membros.save(new MembroEspaco(salvo.getId(), usuarioId, PapelEspaco.DONO));
        // RF-021: o conjunto padrão nasce com o espaço e é editável como qualquer categoria (F1-T02). Qualquer
        // violação na semeadura é erro real e desfaz esta transação inteira (espaço, vínculo e categorias).
        categoriasPadrao.criarParaEspaco(salvo.getId());
        return salvo;
    }
}
