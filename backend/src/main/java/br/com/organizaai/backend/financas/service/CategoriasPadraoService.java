package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Semeia o conjunto padrão de categorias na criação do espaço pessoal (RF-021, F1-T02).
 *
 * <p>Roda na mesma transação de {@link CriacaoEspacoPessoal} ({@code MANDATORY}): ou o espaço e as 36
 * categorias entram juntos, ou nada entra. A guarda por {@code count} é a proteção de idempotência:
 * {@link CriacaoEspacoPessoal} é o único chamador e só semeia um espaço recém-criado; excluir as padrão depois
 * não as recria porque a semeadura não é repetida fora da criação do espaço. O {@code flush} explícito no fim
 * fecha o lote antes do commit do chamador (com {@code IDENTITY}, cada {@code save} já executa o INSERT — o
 * {@code flush} não reduz idas ao banco).</p>
 *
 * <p>Duplicidade é erro de programação e <b>falha fechado</b>: se um chamador futuro vencer a guarda, a violação
 * de unicidade sobe como qualquer outra e a transação do chamador é desfeita por inteiro (espaço e categorias).
 * Não há tratamento de "já semeado": no PostgreSQL a transação já está abortada depois da violação, então
 * engolir o erro só trocaria a causa por uma falha de commit — a semeadura nunca mascara erro de verdade.</p>
 *
 * <p>Não escreve {@code auditoria_financeira}: o conjunto padrão é inicialização de sistema, não uma edição do
 * usuário (a trilha registra as operações que ele faz depois, via {@code CategoriaFinanceiraService}).</p>
 */
@Component
public class CategoriasPadraoService {

    private final CategoriaFinanceiraRepository categorias;

    public CategoriasPadraoService(CategoriaFinanceiraRepository categorias) {
        this.categorias = categorias;
    }

    /**
     * Cria as categorias padrão para um espaço vazio.
     *
     * @param espacoId espaço recém-criado; o contexto de RLS já foi definido pelo chamador
     * @throws IllegalStateException espaço nulo (erro de programação) — nunca cria linha órfã
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void criarParaEspaco(Long espacoId) {
        if (espacoId == null) {
            throw new IllegalStateException("Espaço obrigatório para criar as categorias padrão.");
        }
        if (categorias.countByEspacoId(espacoId) > 0) {
            return;
        }
        semear(espacoId);
    }

    /** Grava as 36 categorias e deixa um único flush explícito para o fim do lote. */
    private void semear(Long espacoId) {
        for (CategoriasPadrao.Raiz raiz : CategoriasPadrao.RAIZES) {
            CategoriaFinanceira principal = categorias.save(nova(espacoId, null, raiz.natureza(), raiz.item()));
            for (CategoriasPadrao.Item filha : raiz.item().subcategorias()) {
                categorias.save(nova(espacoId, principal.getId(), raiz.natureza(), filha));
            }
        }
        categorias.flush();
    }

    private static CategoriaFinanceira nova(Long espacoId, Long categoriaPaiId, NaturezaCategoria natureza,
                                            CategoriasPadrao.Item item) {
        CategoriaFinanceira categoria = new CategoriaFinanceira();
        categoria.setEspacoId(espacoId);
        categoria.setCategoriaPaiId(categoriaPaiId);
        categoria.setNome(item.nome());
        categoria.setNatureza(natureza);
        categoria.setCor(item.cor());
        categoria.setIcone(item.icone());
        return categoria;
    }
}
