package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/**
 * Criação de conta financeira ({@code POST /api/financas/contas}, F1-T01).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment) e validação declarativa; a entidade nunca é
 * recebida do cliente. {@code espacoId}/id do dono não existem aqui — vêm da sessão. O {@code tipo} é
 * {@code String} com padrão para o erro sair como {@code DADOS_INVALIDOS} com o campo, em vez de um JSON
 * ilegível; o serviço converte para {@link br.com.organizaai.backend.financas.model.TipoConta}.</p>
 *
 * <p>{@code saldoInicialCentavos} é um {@link JsonNode} validado por {@link CentavosInteiros}: só número inteiro
 * JSON dentro do intervalo de {@code long} e do <b>teto seguro dos clientes</b> {@code [-(2^53 - 1), 2^53 - 1]}
 * (aceita negativo, RN-010; DD-05); decimal, string e inteiro fora do intervalo são 400, sem a coerção silenciosa
 * do Jackson. {@code moeda} é opcional: ausente assume a do espaço;
 * presente precisa ser igual (D4). {@code dataSaldoInicial} é {@code AAAA-MM-DD} (DATE, sem fuso) e precisa caber
 * no ano 0001–9999 ({@link DataCalendarioIso}). O nome não aceita caracteres de controle, invisíveis (formato,
 * par substituto solto, uso privado) nem {@code <}/{@code >}, exige ao menos uma letra ou número e é normalizado
 * em NFC pelo serviço antes do {@code strip()} (acentos continuam válidos). O ícone é um slug minúsculo com
 * hífen (D19).</p>
 */
public record ContaFinanceiraCriacaoRequest(

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 80, message = "Nome deve ter até 80 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Nome deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String nome,

    @NotBlank(message = "Tipo obrigatório.")
    @Pattern(regexp = "CORRENTE|POUPANCA|CARTEIRA|INVESTIMENTO|OUTRA",
        message = "Tipo inválido. Use CORRENTE, POUPANCA, CARTEIRA, INVESTIMENTO ou OUTRA.")
    String tipo,

    @NotNull(message = "Saldo inicial obrigatório.")
    @CentavosInteiros(message = LimiteCentavos.MENSAGEM_SALDO_INICIAL)
    JsonNode saldoInicialCentavos,

    @NotNull(message = "Data do saldo inicial obrigatória.")
    @DataCalendarioIso
    LocalDate dataSaldoInicial,

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda,

    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Cor deve estar no formato #RRGGBB.")
    String cor,

    @Size(max = 40, message = "Ícone deve ter até 40 caracteres.")
    @Pattern(regexp = "^$|^[a-z0-9][a-z0-9-]{0,39}$",
        message = "Ícone deve usar apenas minúsculas, números e hífen, até 40 caracteres.")
    String icone
) {
}
