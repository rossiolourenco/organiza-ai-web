package br.com.organizaai.testes;

import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.ErroDominio;
import jakarta.validation.constraints.Min;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import java.util.List;

/**
 * Controller exclusivo de testes: fica fora de {@code br.com.organizaai.backend}, portanto
 * não é alcançado pelo component scan da aplicação. Só existe em {@code src/test}.
 */
@RestController
@RequestMapping("/api/teste-erros")
public class ErrosTesteController {

    @GetMapping("/parametro")
    public String parametro(@RequestParam("valor") @Min(1) int valor) {
        return "ok:" + valor;
    }

    @GetMapping("/dominio")
    public String dominio() {
        throw new ErroDominioDeTeste();
    }

    @GetMapping("/dominio-invalido")
    public String dominioInvalido() {
        throw new ErroDominioInvalidoDeTeste();
    }

    @GetMapping("/dominio-status-204")
    public String dominioStatus204() {
        throw new ErroDominioStatus204DeTeste();
    }

    @GetMapping("/dominio-campos-desordenados")
    public String dominioCamposDesordenados() {
        throw new ErroDominioCamposDesordenadosDeTeste();
    }

    @GetMapping("/dominio-sem-campos")
    public String dominioSemCampos() {
        throw new ErroDominioSemCamposDeTeste();
    }

    @GetMapping("/dominio-500")
    public String dominio500() {
        throw new ErroDominio500DeTeste();
    }

    @GetMapping("/dominio-503")
    public String dominio503() {
        throw new ErroDominio503DeTeste();
    }

    @GetMapping("/inesperado")
    public String inesperado() {
        throw new RuntimeException("segredo interno");
    }

    @GetMapping("/numero-invalido")
    public String numeroInvalido() {
        throw new NumberFormatException("For input string: \"abc\"");
    }

    @GetMapping("/argumento-sem-mensagem")
    public String argumentoSemMensagem() {
        throw new IllegalArgumentException();
    }

    @GetMapping("/argumento-vazio")
    public String argumentoVazio() {
        throw new IllegalArgumentException("   ");
    }

    @GetMapping("/argumento-com-mensagem")
    public String argumentoComMensagem() {
        throw new IllegalArgumentException("Mensagem legada mantida.");
    }

    @GetMapping("/status-404")
    public String status404() {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Registro não encontrado.");
    }

    @GetMapping("/status-400-sem-motivo")
    public String status400SemMotivo() {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @GetMapping("/status-422")
    public String status422() {
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Escolha contas diferentes para a transferência.");
    }

    @GetMapping("/status-418")
    public String status418() {
        throw new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, "Sou um bule.");
    }

    @GetMapping("/status-500")
    public String status500() {
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
            "select * from usuarios where email = 'pessoa@exemplo.com'");
    }

    @GetMapping("/integracao")
    public String integracao() {
        throw new DataIntegrityViolationException(
            "duplicate key value violates unique constraint usuarios_email_key");
    }

    @PostMapping("/validacao-global")
    public String validacaoGlobal(@Valid @RequestBody ValidacaoGlobalRequest requisicao) {
        return "ok:" + requisicao.nome();
    }

    static final class ErroDominioDeTeste extends ErroDominio {
        ErroDominioDeTeste() {
            super("TRANSFERENCIA_MESMA_CONTA", 422, "Contas iguais",
                "Escolha contas diferentes para a transferência.",
                List.of(new ErroCampo("contaDestinoId", "Escolha contas diferentes")));
        }
    }

    static final class ErroDominioInvalidoDeTeste extends ErroDominio {
        ErroDominioInvalidoDeTeste() {
            super("ERRO_INVALIDO", 999, "Inválido", "não deve vazar", List.of());
        }
    }

    static final class ErroDominioStatus204DeTeste extends ErroDominio {
        ErroDominioStatus204DeTeste() {
            super("STATUS_INVALIDO", 204, "Sucesso indevido", "não deve vazar", List.of());
        }
    }

    static final class ErroDominioCamposDesordenadosDeTeste extends ErroDominio {
        ErroDominioCamposDesordenadosDeTeste() {
            super("DADOS_DO_DOMINIO_INVALIDOS", 422, "Dados do domínio",
                "Revise os campos informados.",
                List.of(new ErroCampo("zCampo", "z mensagem"),
                    new ErroCampo("aCampo", "a mensagem")));
        }
    }

    static final class ErroDominioSemCamposDeTeste extends ErroDominio {
        ErroDominioSemCamposDeTeste() {
            super("TRANSFERENCIA_MESMA_CONTA", 422, null,
                "Escolha contas diferentes para a transferência.", List.of());
        }
    }

    static final class ErroDominio500DeTeste extends ErroDominio {
        ErroDominio500DeTeste() {
            super("FALHA_INTERNA", 500, "Falha",
                "select * from usuarios where email = 'pessoa@exemplo.com'", List.of());
        }
    }

    static final class ErroDominio503DeTeste extends ErroDominio {
        ErroDominio503DeTeste() {
            super("SERVICO_INDISPONIVEL", 503, "Indisponível", "detalhe interno", List.of());
        }
    }
}
