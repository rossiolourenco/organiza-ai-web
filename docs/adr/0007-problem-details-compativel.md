# ADR 0007: Erros em Problem Details compatível com o formato atual

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

A API responde erros como `{"message": "..."}` (`ErrosApi`). O dev-standards v2 exige Problem Details (RFC 9457). O web e o app atuais leem `message`. O Spring Boot tem suporte nativo (`ProblemDetail`).

## Decisão

- `ErrosApi` passa a responder `application/problem+json` em **toda a API**, com `type`, `title`, `status`, `detail` e as extensões `message` (igual a `detail`, para os clientes atuais), `code` e, em validação, `errors` por campo.
- Erros de domínio são **exceções tipadas** (idiomático em Spring, aceito pelo framework): `ErroDominio` (abstrata, com `codigo` e `status`) e subclasses como `TransferenciaMesmaContaException` (`TRANSFERENCIA_MESMA_CONTA`, 422), `RecursoNaoEncontradoException` (404), `LancamentoImutavelException` (422), `ConflitoConcorrenciaException` (409), `ChaveIdempotenciaReutilizadaException` (422).
- 400 para entrada malformada (Bean Validation), 422 para regra de negócio.
- Exceções inesperadas: 500 genérico, sem detalhe interno, registradas no log com correlação.

Exemplo:
```json
{
  "type": "https://organizaai.evox.net.br/erros/transferencia-mesma-conta",
  "title": "Contas iguais",
  "status": 422,
  "detail": "Escolha contas diferentes para a transferência.",
  "message": "Escolha contas diferentes para a transferência.",
  "code": "TRANSFERENCIA_MESMA_CONTA",
  "errors": [{ "campo": "contaDestinoId", "mensagem": "Escolha contas diferentes" }]
}
```

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Problem Details só em Finanças | Sem tocar o núcleo | Dois formatos na mesma API | Inconsistente |
| Manter `{message}` | Zero mudança | Viola o framework; sem `code` estável para os clientes | — |
| `Result<T,E>` (kit original, TS) | Explícito | Não idiomático em Java/Spring | Exceções tipadas são aceitas pelo framework |

## Consequências

- Positivas: um formato único e estável; clientes atuais continuam funcionando.
- Negativas / débito técnico assumido: campo `message` duplicado até os clientes migrarem para `detail`/`code`.
- O que fica mais difícil de mudar depois desta decisão? O contrato de erro.

## Regras para o agente de IA

- Nunca retornar `Map.of("message", ...)` em código novo; lançar `ErroDominio` ou usar o `ProblemDetail` central.
- Manter `message` até ADR futuro removê-lo; testes de contrato garantem o campo.
- Feito na F0-T02, com testes para web e mobile atuais.

## Referências

- `dev-standards/03-api-design/rest-api-standards.md` §3
