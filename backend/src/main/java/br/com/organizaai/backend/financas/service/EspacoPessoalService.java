package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Resolve o espaço pessoal do usuário, criando-o no primeiro acesso ao módulo (ADR-0005, RC-03).
 *
 * <p>Idempotente e seguro sob concorrência: a autoridade é a restrição única
 * {@code uk_espacos_dono_usuario}. A requisição que perde a corrida recebe
 * {@link DataIntegrityViolationException} de {@link CriacaoEspacoPessoal} e relê o espaço da vencedora. Não é
 * {@code @Transactional} de propósito: a releitura não pode herdar a transação abortada.</p>
 */
@Service
public class EspacoPessoalService {

    /** Nome padrão do espaço pessoal: fixo e sem dado pessoal duplicado (RC-05). */
    public static final String NOME_ESPACO_PESSOAL = "Espaço pessoal";

    private final EspacoRepository espacos;
    private final CriacaoEspacoPessoal criacao;

    public EspacoPessoalService(EspacoRepository espacos, CriacaoEspacoPessoal criacao) {
        this.espacos = espacos;
        this.criacao = criacao;
    }

    /**
     * Devolve o espaço pessoal do usuário. Cria (uma única vez) quando ainda não existe.
     *
     * @throws IllegalStateException usuário nulo (erro de programação) ou espaço ausente depois de um
     *                               conflito de criação (estado inconsistente) — ambos viram 500 genérico
     */
    public Espaco garantirPessoal(Long usuarioId) {
        if (usuarioId == null) {
            throw new IllegalStateException("usuário obrigatório para resolver o espaço pessoal");
        }
        return espacos.findByDonoUsuarioId(usuarioId).orElseGet(() -> criarOuRecuperar(usuarioId));
    }

    private Espaco criarOuRecuperar(Long usuarioId) {
        try {
            return criacao.criar(usuarioId);
        } catch (DataIntegrityViolationException conflito) {
            // Corrida esperada no primeiro acesso: outra requisição criou o espaço primeiro.
            return espacos.findByDonoUsuarioId(usuarioId).orElseThrow(() -> new IllegalStateException(
                "Espaço pessoal não encontrado após conflito de criação.", conflito));
        }
    }
}
