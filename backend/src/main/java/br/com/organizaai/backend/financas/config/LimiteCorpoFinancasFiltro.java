package br.com.organizaai.backend.financas.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Limite real de bytes do corpo de {@code /api/financas/**} quando o tamanho não é declarado — o caso
 * {@code Transfer-Encoding: chunked} (F1-T03, R6/D1).
 *
 * <p>O {@link LimiteCorpoFinancasInterceptor} recusa pelo {@code Content-Length} antes do controller; sem esse
 * cabeçalho (chunked), o volume só era contido pelas constraints do parser. Este filtro fecha o residual: drena
 * no máximo {@link LimiteCorpoFinancasInterceptor#LIMITE_BYTES} + 1 bytes do corpo e, se passar do limite,
 * consulta a <b>mesma</b> cota das escritas — com cota livre responde o 413 {@code CORPO_MUITO_GRANDE} (Problem
 * Details) e consome uma escrita; com a cota esgotada responde 429 {@code MUITAS_REQUISICOES} +
 * {@code Retry-After} (o corpo grande não pode ser um caminho livre nem furar o rate limit). Dentro do limite, o
 * corpo é entregue ao MVC por um wrapper em memória — nenhuma requisição normal muda de comportamento.</p>
 *
 * <p><b>Ordem:</b> roda depois do {@code AutorizacaoFilter} (o filtro de autorização tem ordem explícita), então
 * sem token a resposta continua 401 antes de qualquer leitura do corpo; com a flag desligada o filtro não age e
 * o guard devolve o 404 de sempre. Como um cliente pode declarar {@code Content-Length} falso, o interceptor
 * continua validando o cabeçalho normalmente.</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 100)
public class LimiteCorpoFinancasFiltro extends OncePerRequestFilter {

    /** Só métodos que declaram corpo no contrato do módulo. */
    private static final Set<String> COM_CORPO = Set.of("POST", "PUT", "PATCH");

    /** Atributo definido pelo {@code AutorizacaoFilter} quando a sessão é válida. */
    private static final String ATRIBUTO_USUARIO = "usuarioAutenticado";

    private final FinancasDesligado desligado;
    private final LimiteCorpoFinancasInterceptor limiteCorpo;
    private final LimiteEscritasFinancas limiteEscritas;

    public LimiteCorpoFinancasFiltro(FinancasDesligado desligado, LimiteCorpoFinancasInterceptor limiteCorpo,
                                     LimiteEscritasFinancas limiteEscritas) {
        this.desligado = desligado;
        this.limiteCorpo = limiteCorpo;
        this.limiteEscritas = limiteEscritas;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        if (!deveLimitar(request)) {
            chain.doFilter(request, response);
            return;
        }
        byte[] corpo = new byte[LimiteCorpoFinancasInterceptor.LIMITE_BYTES + 1];
        int lidos = 0;
        try (InputStream entrada = request.getInputStream()) {
            int lido;
            while (lidos < corpo.length && (lido = entrada.read(corpo, lidos, corpo.length - lidos)) >= 0) {
                lidos += lido;
            }
        }
        if (lidos > LimiteCorpoFinancasInterceptor.LIMITE_BYTES) {
            if (!consumirCota(request, response)) {
                return;
            }
            limiteCorpo.responder413(request, response);
            return;
        }
        chain.doFilter(new CorpoEmMemoria(request, Arrays.copyOf(corpo, lidos)), response);
    }

    /** Limita só rota financeira com a flag ligada, método com corpo e tamanho desconhecido (chunked). */
    private boolean deveLimitar(HttpServletRequest request) {
        if (desligado.bloqueado() || !desligado.ehRotaFinanceira(request)) {
            return false;
        }
        String metodo = request.getMethod() == null ? "" : request.getMethod().toUpperCase(Locale.ROOT);
        return COM_CORPO.contains(metodo) && request.getContentLengthLong() < 0;
    }

    /**
     * O 413 de um corpo sem tamanho declarado também consome uma escrita (nunca é caminho livre).
     *
     * <p>A decisão é a mesma das demais escritas: se a cota já estourou, a resposta é 429 com {@code Retry-After}
     * (e não um 413 "de graça"). Como o filtro responde e não chama a cadeia, o interceptor não roda de novo —
     * a requisição conta <b>uma</b> vez.</p>
     *
     * @return {@code true} quando a requisição pode seguir para o 413; {@code false} quando já respondeu 429
     */
    private boolean consumirCota(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object autenticado = request.getAttribute(ATRIBUTO_USUARIO);
        if (!(autenticado instanceof Long usuarioId)) {
            return true;
        }
        LimiteEscritasFinancas.Decisao decisao;
        try {
            decisao = limiteEscritas.registrar(usuarioId);
        } catch (RuntimeException ignorada) {
            // O contador é acessório da resposta: uma falha nele não pode trocar o 413 por 500.
            return true;
        }
        if (decisao.permitido()) {
            return true;
        }
        limiteCorpo.responder429(request, response, decisao);
        return false;
    }

    /**
     * Requisição com o corpo já lido em memória: o MVC lê o mesmo JSON e vê o {@code Content-Length} real, sem
     * tocar no corpo original (que pode ter vindo em chunks).
     */
    static final class CorpoEmMemoria extends HttpServletRequestWrapper {

        private final byte[] corpo;

        CorpoEmMemoria(HttpServletRequest request, byte[] corpo) {
            super(request);
            this.corpo = corpo;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream entrada = new ByteArrayInputStream(corpo);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return entrada.read();
                }

                @Override
                public int read(byte[] destino, int inicio, int tamanho) {
                    return entrada.read(destino, inicio, tamanho);
                }

                @Override
                public boolean isFinished() {
                    return entrada.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    // Leitura síncrona: o MVC lê o corpo direto, sem listeners assíncronos.
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String codificacao = getCharacterEncoding();
            Charset charset = codificacao == null ? StandardCharsets.UTF_8 : Charset.forName(codificacao);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return corpo.length;
        }

        @Override
        public long getContentLengthLong() {
            return corpo.length;
        }
    }
}
