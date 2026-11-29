package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.MembroEspaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.MembroEspacoRepository;
import br.com.organizaai.backend.financas.service.CriacaoEspacoPessoal;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.model.Papel;
import br.com.organizaai.backend.model.StatusConta;
import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * F0-T05 — idempotência e concorrência do espaço pessoal (RC-03, CA1–CA3), sem HTTP.
 *
 * <p>A concorrência é exercitada no H2 com a mesma restrição única que o PostgreSQL usa: a requisição perdedora
 * recebe violação de unicidade e relê o espaço da vencedora.</p>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_servico;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=20000",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class EspacoPessoalServiceTests {

    @Autowired
    EspacoPessoalService servico;

    @Autowired
    EspacoRepository espacos;

    @Autowired
    MembroEspacoRepository membros;

    @Autowired
    UsuarioRepository usuarios;

    @MockitoSpyBean
    CriacaoEspacoPessoal criacao;

    @MockitoSpyBean
    ContextoEspacoRls contextoRls;

    @Autowired
    PlatformTransactionManager transacoes;

    Usuario usuario() {
        Usuario novo = new Usuario();
        novo.setNome("DEMO Espaço");
        novo.setEmail(UUID.randomUUID() + "@demo.invalid");
        novo.setSenha("hash-sem-uso-no-teste");
        novo.setPapel(Papel.USER);
        novo.setStatus(StatusConta.ATIVO);
        return usuarios.save(novo);
    }

    @Test
    @DisplayName("RF-03/CA1 — o espaço pessoal nasce com os padrões e o vínculo DONO")
    void criaEspacoComPadroesEVinculoDono() {
        Usuario dono = usuario();

        Espaco espaco = servico.garantirPessoal(dono.getId());

        assertNotNull(espaco.getId());
        assertEquals(EspacoPessoalService.NOME_ESPACO_PESSOAL, espaco.getNome());
        assertEquals("BRL", espaco.getMoedaPadrao());
        assertEquals("America/Sao_Paulo", espaco.getFuso());
        assertEquals((short) 1, espaco.getDiaInicioMes().shortValue());
        assertEquals(dono.getId(), espaco.getDonoUsuarioId());
        assertEquals(PapelEspaco.DONO, membros
            .findById(new br.com.organizaai.backend.financas.model.MembroEspacoId(espaco.getId(), dono.getId()))
            .orElseThrow().getPapel());
        assertEquals(1, espacos.findAllByDonoUsuarioId(dono.getId()).size());
    }

    @Test
    @DisplayName("RF-04/CA2 — chamar de novo devolve o mesmo espaço, sem duplicar")
    void idempotenteEmChamadasSequenciais() {
        Usuario dono = usuario();

        Espaco primeiro = servico.garantirPessoal(dono.getId());
        Espaco segundo = servico.garantirPessoal(dono.getId());

        assertEquals(primeiro.getId(), segundo.getId());
        assertEquals(1, espacos.findAllByDonoUsuarioId(dono.getId()).size());
        assertEquals(1, membros.buscarOutrosComPapel(primeiro.getId(), PapelEspaco.DONO, -1L).size());
    }

    @Test
    @DisplayName("RF-04/CA3 — 6 chamadas concorrentes criam um único espaço e devolvem o mesmo id")
    void concorrenciaCriaUmUnicoEspaco() throws Exception {
        Usuario dono = usuario();
        int chamadas = 6;
        CyclicBarrier barreira = new CyclicBarrier(chamadas);
        ExecutorService executor = Executors.newFixedThreadPool(chamadas);
        List<Future<Long>> resultados = new ArrayList<>();
        try {
            for (int i = 0; i < chamadas; i++) {
                resultados.add(executor.submit(() -> {
                    barreira.await(10, TimeUnit.SECONDS);
                    return servico.garantirPessoal(dono.getId()).getId();
                }));
            }
            Set<Long> ids = new HashSet<>();
            for (Future<Long> resultado : resultados) {
                ids.add(resultado.get(30, TimeUnit.SECONDS));
            }
            assertEquals(1, ids.size(), "todas as chamadas devolvem o mesmo espaço: " + ids);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, espacos.findAllByDonoUsuarioId(dono.getId()).size(), "um único espaço no banco");
        assertEquals(1, membros.buscarOutrosComPapel(
            espacos.findByDonoUsuarioId(dono.getId()).orElseThrow().getId(), PapelEspaco.DONO, -1L).size(),
            "um único vínculo DONO");
    }

    @Test
    @DisplayName("RF-04/RC-03 — conflito de unicidade real entra no tratamento e devolve o espaço vencedor")
    void conflitoDeUnicidadeEhTratadoComoCorrida() {
        Usuario dono = usuario();
        AtomicLong vencedor = new AtomicLong();
        // Simula a corrida de forma determinística: outra requisição grava e comita o espaço entre a leitura
        // do serviço e a criação desta (transação própria), e a criação real falha na restrição única.
        doAnswer(invocacao -> {
            gravarVencedor(dono.getId(), vencedor);
            return invocacao.callRealMethod();
        }).when(criacao).criar(dono.getId());

        Espaco espaco = servico.garantirPessoal(dono.getId());

        assertEquals(vencedor.get(), espaco.getId(), "a requisição perdedora devolve o espaço da vencedora");
        assertEquals(1, espacos.findAllByDonoUsuarioId(dono.getId()).size(), "sem duplicar o espaço");
        assertEquals(1, membros.buscarOutrosComPapel(espaco.getId(), PapelEspaco.DONO, -1L).size());
    }

    @Test
    @DisplayName("RC-03 — violação que não é unicidade é relançada e não vira 'conflito de criação'")
    void violacaoDiferenteDeUnicidadeEhRelancada() {
        Usuario dono = usuario();
        doThrow(new DataIntegrityViolationException("FK de usuário inexistente",
            new SQLException("violação de chave estrangeira", "23503")))
            .when(criacao).criar(dono.getId());

        DataIntegrityViolationException erro = assertThrows(DataIntegrityViolationException.class,
            () -> servico.garantirPessoal(dono.getId()));

        assertTrue(erro.getMessage().contains("FK de usuário inexistente"));
        assertEquals(0, espacos.findAllByDonoUsuarioId(dono.getId()).size(), "nada foi criado");
    }

    @Test
    @DisplayName("RC-04 — usuário nulo é erro de programação, não consulta ampla")
    void usuarioNuloFalha() {
        assertThrows(IllegalStateException.class, () -> servico.garantirPessoal(null));
    }

    @Test
    @DisplayName("RF-08/CA8 — o usuário e o espaço criado entram no contexto de RLS")
    void defineContextoRls() {
        Usuario dono = usuario();

        Espaco espaco = servico.garantirPessoal(dono.getId());

        verify(contextoRls, atLeastOnce()).definirUsuario(dono.getId());
        verify(contextoRls, atLeastOnce()).definirEspaco(espaco.getId());
    }

    /**
     * Grava o espaço do "vencedor" em transação própria (REQUIRES_NEW): o {@code doAnswer} roda dentro da
     * transação de {@link CriacaoEspacoPessoal}, então sem a transação separada a linha seria desfeita pelo
     * rollback da criação que falha na restrição única.
     */
    private void gravarVencedor(Long usuarioId, AtomicLong vencedor) {
        TransactionTemplate novaTransacao = new TransactionTemplate(transacoes);
        novaTransacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        novaTransacao.executeWithoutResult(status -> {
            Espaco espaco = new Espaco();
            espaco.setNome(EspacoPessoalService.NOME_ESPACO_PESSOAL);
            espaco.setDonoUsuarioId(usuarioId);
            Espaco salvo = espacos.saveAndFlush(espaco);
            membros.save(new MembroEspaco(salvo.getId(), usuarioId, PapelEspaco.DONO));
            vencedor.set(salvo.getId());
        });
    }
}
