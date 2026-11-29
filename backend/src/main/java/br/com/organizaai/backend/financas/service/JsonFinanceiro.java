package br.com.organizaai.backend.financas.service;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;

/**
 * Serialização canônica e hash do corpo de uma requisição financeira (RN-100/101).
 *
 * <p>O hash precisa ser o mesmo para o <b>mesmo conteúdo</b>, independentemente da ordem dos campos no JSON
 * enviado pelo cliente (o binding do Spring já perde essa ordem). Por isso o objeto é convertido para uma árvore
 * de {@code Map}/{@code List}/escalares e serializado de forma determinística: campos de objeto em ordem
 * alfabética, sem espaços, arrays na ordem original, números sem escala supérflua. O hash é o SHA-256 (64
 * caracteres hexadecimais), o mesmo tamanho de {@code chaves_idempotencia.hash_requisicao CHAR(64)}. A
 * <b>operação</b> entra antes do corpo: a mesma chave reutilizada em outra operação é conflito, não replay.</p>
 *
 * <p>O envelope gravado em {@code resposta} é {@code {"status":<int>,"corpo":<json|null>,"headers":{...}}} — a
 * coluna é {@code JSONB} e o modelo não tem coluna de status; guardar o status e os headers próprios da resposta
 * (ex.: {@code Location} de um 201) mantém o replay idêntico sem alterar o modelo de dados. Envelopes gravados
 * antes do campo {@code headers} continuam legíveis (mapa vazio).</p>
 */
public final class JsonFinanceiro {

    /** Nome de header aceito no envelope: token HTTP simples, sem CR/LF/espaço. */
    private static final java.util.regex.Pattern NOME_HEADER = java.util.regex.Pattern.compile(
        "^[A-Za-z0-9-]{1,64}$");

    /** Teto do valor de header: nenhum header próprio da API chega perto e o envelope não vira vetor de tamanho. */
    private static final int VALOR_HEADER_MAXIMO = 1024;

    private static final JsonMapper JSON = JsonMapper.builder()
        // Um decimal no corpo não pode virar double na ida e volta: o hash compararia valores arredondados.
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .build();

    private JsonFinanceiro() {
    }

    /**
     * SHA-256 hexadecimal da <b>operação + JSON canônico</b> do corpo.
     *
     * <p>A operação (ex.: {@code "lancamentos.criar"}) entra no hash porque a chave é única por espaço
     * (RN-100): reutilizá-la em outra operação é uso indevido e precisa virar
     * {@code CHAVE_IDEMPOTENCIA_REUTILIZADA} (422), nunca replay da primeira resposta.</p>
     */
    public static String hashCanonico(String operacao, Object requisicao) {
        if (operacao == null || operacao.isBlank()) {
            throw new IllegalStateException("Operação obrigatória no hash de idempotência.");
        }
        return sha256(operacao + "\n" + canonico(requisicao));
    }

    /** JSON canônico (campos ordenados, sem espaços) do valor convertido. */
    public static String canonico(Object valor) {
        StringBuilder texto = new StringBuilder();
        escrever(JSON.convertValue(valor, Object.class), texto);
        return texto.toString();
    }

    /** JSON do valor como seria enviado ao cliente (para gravar a resposta). */
    public static String paraJson(Object valor) {
        return JSON.writeValueAsString(valor);
    }

    /** Lê um JSON gravado (envelope de resposta). */
    public static JsonNode ler(String json) {
        return JSON.readTree(json);
    }

    /** Envelope da resposta original: status HTTP + corpo (ou {@code null}) e sem headers próprios. */
    public static String envelope(int status, Object corpo) {
        return envelope(status, corpo, Map.of());
    }

    /**
     * Envelope da resposta original: status HTTP + corpo (ou {@code null}) + headers próprios da resposta.
     *
     * @param headers headers a reproduzir no replay (ex.: {@code Location}); validados por
     *                {@link #cabecalhosValidos(Map)}
     */
    public static String envelope(int status, Object corpo, Map<String, String> headers) {
        Map<String, String> validos = cabecalhosValidos(headers);
        return "{\"status\":" + status + ",\"corpo\":" + (corpo == null ? "null" : paraJson(corpo))
            + ",\"headers\":" + (validos.isEmpty() ? "{}" : paraJson(validos)) + "}";
    }

    /**
     * Valida os headers que podem ser gravados/reproduzidos: nome no formato de token HTTP e valor sem CR/LF,
     * com teto de tamanho. Falha alto em nome/valor inválido (erro de programação do servidor, nunca 4xx do
     * cliente) para não gravar header inesperado no replay.
     *
     * @throws IllegalStateException nome fora do formato, valor com CR/LF ou acima do teto
     */
    public static Map<String, String> cabecalhosValidos(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) {
            return Map.of();
        }
        Map<String, String> validos = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            String nome = header.getKey();
            String valor = header.getValue();
            if (nome == null || !NOME_HEADER.matcher(nome).matches()) {
                throw new IllegalStateException("Header de replay inválido: " + nome);
            }
            if (valor == null || valor.indexOf('\r') >= 0 || valor.indexOf('\n') >= 0) {
                throw new IllegalStateException("Valor de header de replay inválido: " + nome);
            }
            if (valor.length() > VALOR_HEADER_MAXIMO) {
                throw new IllegalStateException("Valor de header de replay longo demais: " + nome);
            }
            validos.put(nome, valor);
        }
        return Map.copyOf(validos);
    }

    static String sha256(String texto) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("SHA-256 indisponível na JVM.", falha);
        }
    }

    private static void escrever(Object valor, StringBuilder saida) {
        if (valor == null) {
            saida.append("null");
        } else if (valor instanceof Map<?, ?> mapa) {
            escreverObjeto(mapa, saida);
        } else if (valor instanceof Collection<?> itens) {
            escreverLista(itens, saida);
        } else if (valor instanceof Object[] itens) {
            escreverLista(java.util.Arrays.asList(itens), saida);
        } else if (valor instanceof String texto) {
            saida.append(paraJson(texto));
        } else if (valor instanceof Boolean || valor instanceof Integer || valor instanceof Long
            || valor instanceof Short || valor instanceof Byte || valor instanceof java.math.BigInteger) {
            saida.append(valor);
        } else if (valor instanceof java.math.BigDecimal decimal) {
            saida.append(decimal.stripTrailingZeros().toPlainString());
        } else if (valor instanceof Double || valor instanceof Float) {
            // Dinheiro nunca chega aqui como ponto flutuante (ADR-0003); normalizar pelo texto evita
            // diferenças de representação binária no hash, sem fazer cálculo.
            saida.append(new java.math.BigDecimal(valor.toString()).stripTrailingZeros().toPlainString());
        } else {
            // Enums/Temporal/etc.: a forma textual estável do próprio Jackson.
            saida.append(paraJson(valor.toString()));
        }
    }

    private static void escreverObjeto(Map<?, ?> mapa, StringBuilder saida) {
        java.util.TreeMap<String, Object> ordenado = new java.util.TreeMap<>();
        for (Map.Entry<?, ?> entrada : mapa.entrySet()) {
            ordenado.put(String.valueOf(entrada.getKey()), entrada.getValue());
        }
        saida.append('{');
        boolean primeiro = true;
        for (Map.Entry<String, Object> entrada : ordenado.entrySet()) {
            if (!primeiro) {
                saida.append(',');
            }
            primeiro = false;
            saida.append(paraJson(entrada.getKey())).append(':');
            escrever(entrada.getValue(), saida);
        }
        saida.append('}');
    }

    private static void escreverLista(Collection<?> itens, StringBuilder saida) {
        saida.append('[');
        int posicao = 0;
        for (Object item : itens) {
            if (posicao++ > 0) {
                saida.append(',');
            }
            escrever(item, saida);
        }
        saida.append(']');
    }
}
