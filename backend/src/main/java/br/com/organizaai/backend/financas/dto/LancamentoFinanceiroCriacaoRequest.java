package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/**
 * Criação de lançamento de receita/despesa ({@code POST /api/financas/lancamentos}, F1-T03).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment); a entidade nunca é recebida do cliente.
 * {@code espacoId}/id do dono não existem aqui — vêm da sessão. O {@code tipo} é {@code String} com padrão para
 * o erro sair como {@code DADOS_INVALIDOS} com o campo; o serviço converte para
 * {@link br.com.organizaai.backend.financas.model.TipoLancamento} (só RECEITA/DESPESA nesta tarefa).</p>
 *
 * <p>{@code valorCentavos} é {@link JsonNode} validado por {@link CentavosInteiros#positivo()} ({@code > 0}):
 * decimal, string, zero, negativo e inteiro fora do {@code long} são 400, sem a coerção silenciosa do Jackson.
 * {@code data}/{@code pagoEm} são {@code AAAA-MM-DD} civis no ano 0001–9999 ({@link DataCalendarioIso});
 * {@code pagoEm} ausente/nulo = pendente. {@code contaId}/{@code categoriaId} são obrigatórios e validados no
 * espaço pelo serviço. {@code descricao} segue a defesa de texto das contas (NFC, sem
 * controle/invisíveis/`<`/`>`, ao menos uma letra/número, até 200); {@code observacao} é opcional, até 2000,
 * aceita `<`/`>` e recusa controle (exceto \n, \t e \r) e invisíveis. {@code moeda} é opcional: ausente assume a
 * da conta; presente precisa ser igual (D76).</p>
 */
public record LancamentoFinanceiroCriacaoRequest(

    @NotBlank(message = "Tipo obrigatório.")
    @Pattern(regexp = "RECEITA|DESPESA", message = "Tipo inválido. Use RECEITA ou DESPESA.")
    String tipo,

    @NotBlank(message = "Descrição obrigatória.")
    @Size(max = 200, message = "Descrição deve ter até 200 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Descrição deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String descricao,

    @NotNull(message = "Valor obrigatório.")
    @CentavosInteiros(positivo = true,
        message = "Informe o valor em centavos inteiros e maior que zero.")
    JsonNode valorCentavos,

    @NotNull(message = "Data obrigatória.")
    @DataCalendarioIso
    LocalDate data,

    @DataCalendarioIso
    LocalDate pagoEm,

    @NotNull(message = "Conta obrigatória.")
    @Positive(message = "Conta inválida.")
    Long contaId,

    @NotNull(message = "Categoria obrigatória.")
    @Positive(message = "Categoria inválida.")
    Long categoriaId,

    @Size(max = 2000, message = "Observação deve ter até 2000 caracteres.")
    @Pattern(regexp = "^[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\p{Cf}\\p{Cs}\\p{Co}]*$",
        message = "Observação não pode conter caracteres de controle ou invisíveis.")
    String observacao,

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda
) {
}
