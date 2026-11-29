package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.CategoriaArquivadaException;
import br.com.organizaai.backend.financas.dominio.CategoriaComSubcategoriasException;
import br.com.organizaai.backend.financas.dominio.CategoriaDuplicadaException;
import br.com.organizaai.backend.financas.dominio.CategoriaNaoEncontradaException;
import br.com.organizaai.backend.financas.dominio.ConflitoConcorrenciaException;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.NaturezaIncompativelException;
import br.com.organizaai.backend.financas.dominio.NivelCategoriaInvalidoException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraAtualizacaoRequest;
import br.com.organizaai.backend.financas.dto.CategoriaFinanceiraCriacaoRequest;
import br.com.organizaai.backend.financas.model.CategoriaFinanceira;
import br.com.organizaai.backend.financas.model.EntidadeAuditada;
import br.com.organizaai.backend.financas.model.NaturezaCategoria;
import br.com.organizaai.backend.financas.model.OperacaoAuditoria;
import br.com.organizaai.backend.financas.repository.CategoriaFinanceiraRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.text.Collator;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Casos de uso das categorias financeiras (RF-020..022, F1-T02).
 *
 * <p>Todo método abre transação, define o contexto de RLS (<code>app.usuario_id</code>/<code>app.espaco_id</code>)
 * e só enxerga o espaço do usuário autenticado — o {@code espacoId} vem do servidor, nunca do cliente (ADR-0005,
 * ADR-0006). Categoria (ou categoria pai) de outro espaço é indistinguível de inexistente: 404
 * {@code NAO_ENCONTRADO}.</p>
 *
 * <p><b>Hierarquia:</b> no máximo dois níveis (RN-070); a filha herda a natureza da raiz (RN-071) e a relação
 * pai/filha é fixada na criação. O nome é único por espaço, pai e natureza; além da pré-checagem, os índices da
 * V010 decidem a corrida e a violação nomeada vira 409 {@code CATEGORIA_DUPLICADA}.</p>
 *
 * <p><b>Concorrência:</b> o {@code PUT} exige a {@code versao} lida pelo cliente (RN-103) e a gravação usa
 * {@code @Version}; duas transações com a mesma versão fazem uma receber 409 {@code CONFLITO_CONCORRENCIA} em vez
 * de sobrescrever. Arquivar/desarquivar também usam {@code saveAndFlush} para a edição concorrente virar 409.</p>
 *
 * <p><b>Raiz arquivada sem filha ativa:</b> o arquivamento da raiz trava a linha com {@code PESSIMISTIC_WRITE} e
 * a criação de filha (e o desarquivamento de filha) trava o pai com {@code PESSIMISTIC_READ}. As duas operações
 * se serializam: quem chega depois enxerga o estado commitado e recebe 409, então uma filha ativa nunca nasce sob
 * raiz arquivada por corrida. O {@code RESTRICT} da V010 continua sendo a rede do SQL manual.</p>
 *
 * <p><b>Auditoria:</b> criação, edição, arquivamento e exclusão gravam na trilha append-only (ADR-0008) na mesma
 * transação; arquivar é {@code ALTERAR}. Nenhuma linha é apagada ou alterada na trilha por este serviço.</p>
 */
@Service
public class CategoriaFinanceiraService {

    /** Mesmo limite do DTO/coluna: defesa em profundidade para chamadas internas. */
    private static final int NOME_MAXIMO = 60;

    /** Caracteres que um nome de categoria não pode ter (mesma defesa da conta, F1-T01/D24). */
    private static final Pattern NOME_INVALIDO =
        Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]");

    /** Nome precisa ter conteúdo real: ao menos uma letra ou número. */
    private static final Pattern NOME_UTIL = Pattern.compile("[\\p{L}\\p{N}]");

    /** Ícone é um slug: minúsculas, números e hífen, 1–40. */
    private static final Pattern ICONE_VALIDO = Pattern.compile("[a-z0-9][a-z0-9-]{0,39}");

    /** Cor no formato #RRGGBB (mesmo padrão da conta e da tela). */
    private static final Pattern COR_VALIDA = Pattern.compile("#[0-9A-Fa-f]{6}");

    /** SQLState de violação de chave estrangeira (PostgreSQL/H2). */
    private static final String SQLSTATE_CHAVE_ESTRANGEIRA = "23503";

    /** SQLState de violação de unicidade (PostgreSQL/H2). */
    private static final String SQLSTATE_UNICIDADE = "23505";

    /**
     * Nomes exatos das restrições de unicidade de nome da V010 (e do Hibernate no H2). Só elas viram
     * {@code CATEGORIA_DUPLICADA}; outras unicidades (ex.: {@code uk_categorias_financeiras_espaco_id}) sobem.
     */
    private static final Set<String> RESTRICOES_NOME = Set.of(
        "uk_categorias_financeiras_nome", "uk_categorias_financeiras_raiz");

    /** Trecho entre aspas da mensagem do banco (H2 e PostgreSQL citam a restrição violada). */
    private static final Pattern NOME_ENTRE_ASPAS = Pattern.compile("\"([^\"]+)\"");

    /** H2 acrescenta {@code _INDEX_<n>} ao nome do índice gerado a partir da constraint. */
    private static final Pattern SUFIXO_INDICE_H2 = Pattern.compile("_index_\\d+$");

    /** Token aceitável como nome de restrição (depois de normalizado). */
    private static final Pattern NOME_RESTRICAO = Pattern.compile("[a-z][a-z0-9_]{3,}");

    private final CategoriaFinanceiraRepository categorias;
    private final ContextoEspacoRls contextoRls;
    private final AuditoriaFinanceiraService auditoria;

    public CategoriaFinanceiraService(CategoriaFinanceiraRepository categorias,
                                      ContextoEspacoRls contextoRls,
                                      AuditoriaFinanceiraService auditoria) {
        this.categorias = categorias;
        this.contextoRls = contextoRls;
        this.auditoria = auditoria;
    }

    /** Lista as categorias do espaço; por padrão só as ativas (a arquivada "some das listas", RF-08). */
    @Transactional(readOnly = true)
    public List<CategoriaFinanceira> listar(Long usuarioId, Long espacoId, boolean incluirArquivadas) {
        definirContexto(usuarioId, espacoId);
        List<CategoriaFinanceira> encontradas = incluirArquivadas
            ? categorias.findByEspacoId(espacoId)
            : categorias.findByEspacoIdAndArquivadoEmIsNull(espacoId);
        return ordenar(encontradas);
    }

    /** Categoria do espaço ou 404 (inclusive para id de outro espaço). */
    @Transactional(readOnly = true)
    public CategoriaFinanceira buscar(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        return carregar(id, espacoId);
    }

    /**
     * Cria a categoria com a natureza informada. Idempotência e resposta de replay são responsabilidade do
     * controller (via {@code IdempotenciaFinanceira}), que envolve este método na mesma transação do efeito +
     * chave.
     */
    @Transactional
    public CategoriaFinanceira criar(Long usuarioId, Long espacoId, CategoriaFinanceiraCriacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        NaturezaCategoria natureza = natureza(dados.natureza());
        CategoriaFinanceira pai = paiDaCriacao(espacoId, dados.categoriaPaiId(), natureza);
        String nome = nome(dados.nome());
        exigirNomeUnico(espacoId, pai == null ? null : pai.getId(), nome, natureza, null);

        CategoriaFinanceira categoria = new CategoriaFinanceira();
        categoria.setEspacoId(espacoId);
        categoria.setCategoriaPaiId(pai == null ? null : pai.getId());
        categoria.setNome(nome);
        categoria.setNatureza(natureza);
        categoria.setCor(cor(dados.cor()));
        categoria.setIcone(icone(dados.icone()));
        categoria = gravar(categoria);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CATEGORIA_FINANCEIRA, categoria.getId(),
            OperacaoAuditoria.CRIAR, null, retrato(categoria));
        return categoria;
    }

    /**
     * Substitui nome, cor e ícone (RC-04) com controle otimista pela {@code versao} enviada. Natureza e
     * categoria pai são imutáveis: se enviadas, precisam ser iguais às atuais.
     */
    @Transactional
    public CategoriaFinanceira atualizar(Long usuarioId, Long espacoId, Long id,
                                         CategoriaFinanceiraAtualizacaoRequest dados) {
        definirContexto(usuarioId, espacoId);
        CategoriaFinanceira categoria = carregar(id, espacoId);
        if (categoria.arquivada()) {
            throw new CategoriaArquivadaException();
        }
        if (dados.natureza() != null && natureza(dados.natureza()) != categoria.getNatureza()) {
            throw new NaturezaIncompativelException(
                "A natureza da categoria não pode ser alterada.");
        }
        // `null` explícito numa filha também é divergência (o campo veio no JSON): a filha não vira raiz. Na
        // raiz, `null` explícito continua válido; omitir o campo não muda nada.
        if (dados.categoriaPaiIdInformado()
            && !Objects.equals(dados.categoriaPaiId(), categoria.getCategoriaPaiId())) {
            throw valorInvalido("categoriaPaiId", "A categoria pai não pode ser alterada.");
        }
        if (!Objects.equals(dados.versao(), categoria.getVersao())) {
            throw new ConflitoConcorrenciaException();
        }
        String nome = nome(dados.nome());
        exigirNomeUnico(espacoId, categoria.getCategoriaPaiId(), nome, categoria.getNatureza(),
            categoria.getId());

        Map<String, Object> antes = retrato(categoria);
        categoria.setNome(nome);
        categoria.setCor(cor(dados.cor()));
        categoria.setIcone(icone(dados.icone()));
        categoria.setAtualizadoEm(Instant.now());
        categoria = gravar(categoria);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CATEGORIA_FINANCEIRA, categoria.getId(),
            OperacaoAuditoria.ALTERAR, antes, retrato(categoria));
        return categoria;
    }

    /**
     * Arquiva (RF-08) ou desarquiva. Idempotente: repetir o estado atual devolve a categoria sem nova linha de
     * trilha. Arquivar uma raiz exige que nenhuma filha esteja ativa (RC-05); desarquivar uma filha exige a raiz
     * ativa.
     */
    @Transactional
    public CategoriaFinanceira definirArquivamento(Long usuarioId, Long espacoId, Long id, boolean arquivada) {
        definirContexto(usuarioId, espacoId);
        // A trava de escrita na própria linha (a raiz, no arquivamento) impede que a criação de filha veja o pai
        // como ativo enquanto o arquivamento está em andamento (a criação trava o pai com PESSIMISTIC_READ).
        CategoriaFinanceira categoria = carregarParaEscrita(id, espacoId);
        if (categoria.arquivada() == arquivada) {
            return categoria;
        }
        if (arquivada) {
            if (categoria.raiz()
                && categorias.existsByEspacoIdAndCategoriaPaiIdAndArquivadoEmIsNull(espacoId, id)) {
                throw new CategoriaComSubcategoriasException(
                    "Arquive as subcategorias antes de arquivar a categoria principal.");
            }
        } else if (!categoria.raiz()) {
            // Desarquivar uma filha sob raiz arquivada: a trava de leitura no pai serializa com o arquivamento
            // da raiz (que a trava de escrita), fechando a mesma corrida da criação.
            CategoriaFinanceira pai = carregarParaLeitura(categoria.getCategoriaPaiId(), espacoId);
            if (pai.arquivada()) {
                throw new CategoriaArquivadaException(
                    "A categoria pai está arquivada. Desarquive-a antes.");
            }
        }
        Map<String, Object> antes = retrato(categoria);
        categoria.setArquivadoEm(arquivada ? Instant.now() : null);
        categoria.setAtualizadoEm(Instant.now());
        categoria = gravar(categoria);
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CATEGORIA_FINANCEIRA, categoria.getId(),
            OperacaoAuditoria.ALTERAR, antes, retrato(categoria));
        return categoria;
    }

    /**
     * Exclui a categoria (204). Não há lançamentos ainda; a partir da F1-T03 a FK de
     * {@code lancamentos.categoria_id} será {@code RESTRICT} e este caminho passará a responder 409 quando
     * houver histórico (mesma decisão da conta, RC-05 da F1-T01). Uma raiz com filhas (ativas ou arquivadas) é
     * 409: nenhuma exclusão em cascata silenciosa.
     */
    @Transactional
    public void excluir(Long usuarioId, Long espacoId, Long id) {
        definirContexto(usuarioId, espacoId);
        CategoriaFinanceira categoria = carregar(id, espacoId);
        if (categorias.existsByEspacoIdAndCategoriaPaiId(espacoId, id)) {
            throw new CategoriaComSubcategoriasException();
        }
        Map<String, Object> antes = retrato(categoria);
        try {
            categorias.delete(categoria);
            categorias.flush();
        } catch (OptimisticLockingFailureException perdida) {
            // Outra transação excluiu/alterou a categoria entre o carregamento e o flush: o @Version evita o
            // DELETE cego (0 linhas) e a resposta é 409, nunca 500.
            throw new ConflitoConcorrenciaException();
        } catch (DataIntegrityViolationException integridade) {
            if (chaveEstrangeira(integridade)) {
                // Uma filha foi criada entre a pré-checagem e o DELETE (FK RESTRICT da V010): 409, não 500.
                throw new CategoriaComSubcategoriasException();
            }
            throw integridade;
        }
        auditoria.registrar(usuarioId, espacoId, EntidadeAuditada.CATEGORIA_FINANCEIRA, id,
            OperacaoAuditoria.EXCLUIR, antes, null);
    }

    private CategoriaFinanceira paiDaCriacao(Long espacoId, Long paiId, NaturezaCategoria natureza) {
        if (paiId == null) {
            return null;
        }
        // Trava de leitura no pai: se um arquivamento concorrente da raiz estiver em andamento (trava de
        // escrita), espera o commit e enxerga a raiz já arquivada — a filha não nasce sob raiz arquivada.
        CategoriaFinanceira pai = carregarParaLeitura(paiId, espacoId);
        if (!pai.raiz()) {
            throw new NivelCategoriaInvalidoException();
        }
        if (pai.arquivada()) {
            throw new CategoriaArquivadaException(
                "A categoria pai está arquivada. Desarquive-a antes.");
        }
        if (pai.getNatureza() != natureza) {
            throw new NaturezaIncompativelException(
                "A natureza da subcategoria precisa ser igual à da categoria pai.");
        }
        return pai;
    }

    private CategoriaFinanceira carregar(Long id, Long espacoId) {
        if (id == null) {
            throw new CategoriaNaoEncontradaException();
        }
        return categorias.findByIdAndEspacoId(id, espacoId).orElseThrow(CategoriaNaoEncontradaException::new);
    }

    /** Carrega com trava pessimista de escrita (arquivamento da raiz). */
    private CategoriaFinanceira carregarParaEscrita(Long id, Long espacoId) {
        if (id == null) {
            throw new CategoriaNaoEncontradaException();
        }
        return categorias.findByIdAndEspacoIdComTravaDeEscrita(id, espacoId)
            .orElseThrow(CategoriaNaoEncontradaException::new);
    }

    /** Carrega o pai com trava pessimista de leitura (criação/desarquivamento de filha). */
    private CategoriaFinanceira carregarParaLeitura(Long id, Long espacoId) {
        if (id == null) {
            throw new CategoriaNaoEncontradaException();
        }
        return categorias.findByIdAndEspacoIdComTravaDeLeitura(id, espacoId)
            .orElseThrow(CategoriaNaoEncontradaException::new);
    }

    private CategoriaFinanceira gravar(CategoriaFinanceira categoria) {
        try {
            return categorias.saveAndFlush(categoria);
        } catch (OptimisticLockingFailureException perdida) {
            throw new ConflitoConcorrenciaException();
        } catch (DataIntegrityViolationException integridade) {
            if (duplicadaPorNome(integridade)) {
                throw new CategoriaDuplicadaException();
            }
            if (chaveEstrangeira(integridade)) {
                // O pai sumiu entre a checagem e o INSERT: o recurso deixou de existir (404), sem 500.
                throw new CategoriaNaoEncontradaException();
            }
            throw integridade;
        }
    }

    private void exigirNomeUnico(Long espacoId, Long paiId, String nome, NaturezaCategoria natureza,
                                 Long idAtual) {
        boolean existe = idAtual == null
            ? (paiId == null
                ? categorias.existsByEspacoIdAndCategoriaPaiIdIsNullAndNomeAndNatureza(
                    espacoId, nome, natureza)
                : categorias.existsByEspacoIdAndCategoriaPaiIdAndNomeAndNatureza(
                    espacoId, paiId, nome, natureza))
            : (paiId == null
                ? categorias.existsByEspacoIdAndCategoriaPaiIdIsNullAndNomeAndNaturezaAndIdNot(
                    espacoId, nome, natureza, idAtual)
                : categorias.existsByEspacoIdAndCategoriaPaiIdAndNomeAndNaturezaAndIdNot(
                    espacoId, paiId, nome, natureza, idAtual));
        if (existe) {
            throw new CategoriaDuplicadaException();
        }
    }

    private void definirContexto(Long usuarioId, Long espacoId) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);
    }

    /**
     * Ordena para a lista: despesas antes de receitas, raízes por nome (collator pt-BR, acentos no lugar) e
     * cada filha logo depois da raiz, por nome. Categorias cujo pai não veio no filtro (dado inconsistente) vão
     * para o fim, nunca somem da resposta.
     */
    static List<CategoriaFinanceira> ordenar(List<CategoriaFinanceira> categorias) {
        Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"));
        collator.setStrength(Collator.PRIMARY);
        Comparator<String> porNome = (a, b) -> collator.compare(a == null ? "" : a, b == null ? "" : b);
        Comparator<CategoriaFinanceira> porNaturezaENome = Comparator
            .comparingInt(CategoriaFinanceiraService::ordemNatureza)
            .thenComparing(CategoriaFinanceira::getNome, porNome);

        List<CategoriaFinanceira> raizes = new ArrayList<>();
        Map<Long, List<CategoriaFinanceira>> filhas = new HashMap<>();
        for (CategoriaFinanceira categoria : categorias) {
            if (categoria.raiz()) {
                raizes.add(categoria);
            } else {
                filhas.computeIfAbsent(categoria.getCategoriaPaiId(), pai -> new ArrayList<>())
                    .add(categoria);
            }
        }
        raizes.sort(porNaturezaENome);

        List<CategoriaFinanceira> ordenadas = new ArrayList<>(categorias.size());
        Set<Long> incluidas = new HashSet<>();
        for (CategoriaFinanceira raiz : raizes) {
            ordenadas.add(raiz);
            incluidas.add(raiz.getId());
            List<CategoriaFinanceira> subcategorias =
                new ArrayList<>(filhas.getOrDefault(raiz.getId(), List.of()));
            subcategorias.sort(Comparator.comparing(CategoriaFinanceira::getNome, porNome));
            for (CategoriaFinanceira filha : subcategorias) {
                ordenadas.add(filha);
                incluidas.add(filha.getId());
            }
        }
        categorias.stream()
            .filter(categoria -> !incluidas.contains(categoria.getId()))
            .sorted(porNaturezaENome)
            .forEach(ordenadas::add);
        return ordenadas;
    }

    /** Despesas primeiro na lista (o enum não garante a ordem de apresentação). */
    private static int ordemNatureza(CategoriaFinanceira categoria) {
        return categoria.getNatureza() == NaturezaCategoria.DESPESA ? 0 : 1;
    }

    private static String nome(String nome) {
        String limpo = nome == null ? ""
            : Normalizer.normalize(nome, Normalizer.Form.NFC).strip();
        if (limpo.isEmpty() || limpo.length() > NOME_MAXIMO) {
            throw valorInvalido("nome", "Nome obrigatório, até 60 caracteres.");
        }
        if (NOME_INVALIDO.matcher(limpo).find()) {
            throw valorInvalido("nome",
                "Nome não pode conter caracteres invisíveis, de controle, '<' ou '>'.");
        }
        if (!NOME_UTIL.matcher(limpo).find()) {
            throw valorInvalido("nome", "Nome deve ter ao menos uma letra ou número.");
        }
        return limpo;
    }

    private static NaturezaCategoria natureza(String natureza) {
        if (natureza == null) {
            throw valorInvalido("natureza", "Natureza obrigatória.");
        }
        try {
            return NaturezaCategoria.valueOf(natureza.strip());
        } catch (IllegalArgumentException invalida) {
            throw valorInvalido("natureza", "Natureza inválida.");
        }
    }

    private static String cor(String cor) {
        String limpo = textoOpcional(cor);
        if (limpo != null && !COR_VALIDA.matcher(limpo).matches()) {
            throw valorInvalido("cor", "Cor deve estar no formato #RRGGBB.");
        }
        return limpo;
    }

    private static String icone(String icone) {
        String limpo = textoOpcional(icone);
        if (limpo != null && !ICONE_VALIDO.matcher(limpo).matches()) {
            throw valorInvalido("icone",
                "Ícone deve usar apenas minúsculas, números e hífen, até 40 caracteres.");
        }
        return limpo;
    }

    private static String textoOpcional(String valor) {
        if (valor == null) {
            return null;
        }
        String limpo = valor.strip();
        return limpo.isEmpty() ? null : limpo;
    }

    /** Erro de entrada com campo, para o serviço manter o mesmo {@code errors[]} da borda (ADR-0007). */
    private static ValorInvalidoException valorInvalido(String campo, String mensagem) {
        return new ValorInvalidoException(mensagem, List.of(new ErroCampo(campo, mensagem)));
    }

    /**
     * A violação de integridade é a unicidade de nome da V010 (e não outra coisa)? Exige SQLState {@code 23505}
     * **e** o nome exato de uma das restrições de nome — a mensagem sozinha (ou um prefixo genérico) não basta.
     */
    static boolean duplicadaPorNome(Throwable falha) {
        return sqlState(falha, SQLSTATE_UNICIDADE)
            && nomesRestricao(falha).stream().anyMatch(RESTRICOES_NOME::contains);
    }

    /**
     * A violação é de chave estrangeira (pai removido entre a checagem e a gravação, ou filha criada antes do
     * DELETE)? Exige SQLState {@code 23503} **e** um nome de constraint terminando em {@code _fkey}; a menção a
     * {@code categoria_pai_id} ou a {@code fk_} no texto não é prova suficiente.
     */
    static boolean chaveEstrangeira(Throwable falha) {
        return sqlState(falha, SQLSTATE_CHAVE_ESTRANGEIRA)
            && nomesRestricao(falha).stream().anyMatch(nome -> nome.endsWith("_fkey"));
    }

    /** Todos os nomes de restrição citados na falha (Hibernate, H2 e PostgreSQL), normalizados. */
    static Set<String> nomesRestricao(Throwable falha) {
        Set<String> nomes = new java.util.LinkedHashSet<>();
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof ConstraintViolationException hibernate
                && hibernate.getConstraintName() != null) {
                adicionarNome(nomes, hibernate.getConstraintName());
            }
            String mensagem = causa.getMessage();
            if (mensagem != null) {
                Matcher aspas = NOME_ENTRE_ASPAS.matcher(mensagem);
                while (aspas.find()) {
                    for (String token : aspas.group(1).split("[^A-Za-z0-9_.]+")) {
                        adicionarNome(nomes, token);
                    }
                }
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return nomes;
    }

    private static void adicionarNome(Set<String> nomes, String bruto) {
        String nome = bruto.trim().toLowerCase(Locale.ROOT);
        int ponto = nome.lastIndexOf('.');
        if (ponto >= 0) {
            nome = nome.substring(ponto + 1);
        }
        nome = SUFIXO_INDICE_H2.matcher(nome).replaceFirst("");
        if (NOME_RESTRICAO.matcher(nome).matches()) {
            nomes.add(nome);
        }
    }

    private static boolean sqlState(Throwable falha, String esperado) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            String estado = null;
            if (causa instanceof ConstraintViolationException hibernate) {
                estado = hibernate.getSQLState();
            } else if (causa instanceof SQLException sql) {
                estado = sql.getSQLState();
            }
            if (esperado.equals(estado)) {
                return true;
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return false;
    }

    /**
     * Retrato do registro para a trilha: só campos simples e serializáveis (sem entidade, sem associação).
     * Instantes viram texto ISO para o snapshot não depender do módulo de data do Jackson.
     */
    private static Map<String, Object> retrato(CategoriaFinanceira categoria) {
        Map<String, Object> retrato = new LinkedHashMap<>();
        retrato.put("id", categoria.getId());
        retrato.put("nome", categoria.getNome());
        retrato.put("natureza", categoria.getNatureza() == null ? null : categoria.getNatureza().name());
        retrato.put("categoriaPaiId", categoria.getCategoriaPaiId());
        retrato.put("cor", categoria.getCor());
        retrato.put("icone", categoria.getIcone());
        retrato.put("arquivada", categoria.arquivada());
        retrato.put("arquivadoEm",
            categoria.getArquivadoEm() == null ? null : categoria.getArquivadoEm().toString());
        retrato.put("versao", categoria.getVersao());
        return retrato;
    }
}
