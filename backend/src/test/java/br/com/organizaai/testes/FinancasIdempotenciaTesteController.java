package br.com.organizaai.testes;

import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.IdempotenciaFinanceira;
import br.com.organizaai.backend.security.UsuarioAtual;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.sql.PreparedStatement;
import java.util.Map;

/**
 * Rota financeira de teste da idempotência (F0-T07). Vive só em {@code src/test}, importada com {@code @Import}
 * pelo {@code IdempotenciaFinanceiraApiTests}: ainda não existe rota de criação real (F1-T01) e o efeito precisa
 * ser observável no banco. A "criação" grava uma linha em {@code auditoria_financeira} (o mesmo padrão que toda
 * criação financeira seguirá) e devolve o id dela.
 */
@RestController
public class FinancasIdempotenciaTesteController {

    private static final String EFEITO = """
        insert into auditoria_financeira (espaco_id, ator_usuario_id, entidade, entidade_id, operacao)
        values (?, ?, 'LANCAMENTO', ?, 'CRIAR')
        """;

    private final EspacoPessoalService espacos;
    private final IdempotenciaFinanceira idempotencia;
    private final UsuarioAtual atual;
    private final JdbcTemplate jdbc;

    public FinancasIdempotenciaTesteController(EspacoPessoalService espacos,
                                               IdempotenciaFinanceira idempotencia, UsuarioAtual atual,
                                               JdbcTemplate jdbc) {
        this.espacos = espacos;
        this.idempotencia = idempotencia;
        this.atual = atual;
        this.jdbc = jdbc;
    }

    @PostMapping("/api/financas/teste-idempotencia")
    public ResponseEntity<Object> criar(@RequestHeader(name = "Idempotency-Key", required = false) String chave,
                                        @RequestBody Map<String, Object> corpo) {
        long usuarioId = atual.id();
        long espacoId = espacos.garantirPessoal(usuarioId).getId();
        long entidadeId = numero(corpo.get("valorCentavos"));

        IdempotenciaFinanceira.Resposta resposta = idempotencia.executar(
            usuarioId, espacoId, chave, corpo, 201, () -> efeito(espacoId, usuarioId, entidadeId));
        return ResponseEntity.status(resposta.status()).body(resposta.corpo());
    }

    private Map<String, Object> efeito(long espacoId, long usuarioId, long entidadeId) {
        KeyHolder chave = new GeneratedKeyHolder();
        jdbc.update(conexao -> {
            PreparedStatement comando = conexao.prepareStatement(EFEITO, new String[] {"id"});
            comando.setLong(1, espacoId);
            comando.setLong(2, usuarioId);
            comando.setLong(3, entidadeId);
            return comando;
        }, chave);
        long id = chave.getKey().longValue();
        return Map.of("id", id, "valorCentavos", entidadeId);
    }

    private static long numero(Object valor) {
        return valor instanceof Number numero ? numero.longValue() : 0L;
    }
}
