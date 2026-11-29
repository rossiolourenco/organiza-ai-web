package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.MembroEspacoRepository;
import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.model.Papel;
import br.com.organizaai.backend.model.StatusConta;
import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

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

import static org.junit.jupiter.api.Assertions.*;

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
        assertEquals(1, espaco.getDiaInicioMes());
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
    @DisplayName("RC-04 — usuário nulo é erro de programação, não consulta ampla")
    void usuarioNuloFalha() {
        assertThrows(IllegalStateException.class, () -> servico.garantirPessoal(null));
    }
}
