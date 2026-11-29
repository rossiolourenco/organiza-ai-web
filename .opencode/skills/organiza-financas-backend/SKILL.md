---
name: organiza-financas-backend
description: Complementa ds-code-java, ds-database e ds-api com a estrutura do módulo Finanças no backend Spring do Organiza Aí. Use ao criar ou alterar entidades, repositórios, services, controllers, migrations, RLS, auditoria, idempotência ou erros do módulo.
---

# Módulo Finanças no backend Spring

**Carregue antes `ds-code-java`, `ds-database` e `ds-api`.** Arquitetura em `docs/financas/ARQUITETURA.md`; modelo em `docs/financas/MODELO-DE-DADOS.md`.

## Onde fica cada coisa (`br.com.organizaai.backend.financas`)
| Pacote | Conteúdo | Regras |
|---|---|---|
| `dominio` | `Dinheiro`, `Moeda`, calculadoras (parcelas, fatura, saldo), `ErroDominio`/`ErroCampo` e subclasses | Java puro: sem Spring/JPA; status HTTP como `int` |
| `model` | Entidades JPA com `espacoId`, `@Version` onde houver edição | Nunca retornadas pela API |
| `repository` | Spring Data; **todo método recebe `espacoId`** | Sem `findAll()` sem filtro |
| `service` | Casos de uso `@Transactional`, passam pelo `ContextoEspacoRls` | Auditoria e idempotência aqui |
| `dto` | `record`s de request/response com `jakarta.validation` | `valorCentavos` + `moeda` |
| `controller` | `/api/financas/**`; valida, resolve `EspacoAtual`, chama service | Sem regra de negócio |
| `config` | `ContextoEspacoRls`, `EspacoAtual`, `FeatureFlagFinancas`, idempotência, `ErrosFinancasApi` | — |

O núcleo (`controller`, `service`, `model`… da raiz) **nunca** importa `financas`. O módulo pode usar
do núcleo `Usuario`, `UsuarioAtual`, `AuditoriaService`, `RequisicaoInfo` e o helper `ProblemasApi`.

## Padrões
```java
// Erro de domínio (ADR-0007): convertido em Problem Details pelo ErrosFinancasApi.
// codigo em UPPER_SNAKE_CASE; status int; sem HttpStatus/Map.of no domínio.
public final class TransferenciaMesmaContaException extends ErroDominio {
    public TransferenciaMesmaContaException() {
        super("TRANSFERENCIA_MESMA_CONTA", 422, "Contas iguais",
              "Escolha contas diferentes para a transferência.",
              List.of(new ErroCampo("contaDestinoId", "Escolha contas diferentes")));
    }
}

// Service (ADR-0005/0006/0008, RN-100)
@Transactional
public TransferenciaResponse criar(Usuario usuario, String chaveIdempotencia, TransferenciaRequest req) {
    Long espacoId = espacoAtual.resolver(usuario);          // nunca vem do cliente
    contextoRls.aplicar(espacoId);                           // SET LOCAL app.espaco_id
    return idempotencia.executar(espacoId, chaveIdempotencia, req, () -> {
        var origem  = contas.buscar(espacoId, req.contaOrigemId())
            .orElseThrow(RecursoNaoEncontradoException::new);
        var destino = contas.buscar(espacoId, req.contaDestinoId())
            .orElseThrow(RecursoNaoEncontradoException::new);
        // regras puras do domínio → persistência das duas pernas → auditoria.registrar(...)
    });
}
```

## Erros e Problem Details (ADR-0007)
- **Finanças:** lance `ErroDominio` (subclasse) com `codigo` em `UPPER_SNAKE_CASE`, `status` **4xx**,
  `titulo` opcional e `List<ErroCampo>`; o `ErrosFinancasApi` (módulo) converte para Problem Details com
  precedência sobre o advice do núcleo.
- **Núcleo/404:** use `RecursoNaoEncontradoException` (404 `NAO_ENCONTRADO`). **Não** use
  `ResponseEntity.notFound()` em controller: ele devolve 404 sem corpo e fora do contrato.
- **Nunca** devolva `Map.of("message", ...)`; o `ProblemasApi` (núcleo) monta `type`/`title`/`status`/
  `detail`/`message`/`code`/`instance`/`errors` e o `ErrosApi`/`ErrosFinancasApi` respondem
  `application/problem+json`.
- `message` = `detail`; `instance` é só o path (sem query); `X-Correlation-Id` só UUID válido; o 500 é
  genérico, com `correlationId`, sem stack trace/SQL/mensagem interna.
- `ErroDominio` com status **5xx** falha fechado em 500 `ERRO_INTERNO`; `codigo`/`campos` inválidos são
  erro de programação (`IllegalStateException` → 500), não 400. Não use `HttpStatus` no domínio.
- No núcleo, `ResponseStatusException`/`IllegalArgumentException` continuam tratadas pelo `ErrosApi`;
  não há `ResponseEntity.notFound()` novo.

## Migrations (`database/migrations/V0xx__descricao.sql`)
- Aditivas, `IF NOT EXISTS`, compatíveis com H2 modo PostgreSQL quando possível; o que for só PostgreSQL (RLS, `GRANT`) fica em bloco separado testado com Testcontainers.
- Tabela financeira nova: `espaco_id` + índice + `ALTER TABLE ... ENABLE ROW LEVEL SECURITY` + `CREATE POLICY espaco_isolamento ... USING (espaco_id = current_setting('app.espaco_id', true)::bigint)`.
- `auditoria_financeira`: `GRANT INSERT, SELECT` (sem UPDATE/DELETE) ao usuário da aplicação.
- Atualizar `database/migrations/README.md` (ordem de aplicação e reversão) e `MigrationTests`.
- **Nunca aplicar migration**; você só escreve o arquivo.

## Testes
- Domínio: JUnit puro. Controllers: `@SpringBootTest` (RANDOM_PORT) + `HttpClient` no H2 (fluxo + Problem
  Details); o projeto não usa MockMvc.
- Isolamento, RLS, idempotência, concorrência: Testcontainers/PostgreSQL 17 (como `PostgresIntegrationTests`).
- Contrato: `message`, `code` (e `valorCentavos`/`moeda` quando houver dinheiro).
- Gate: `bash scripts/verify-premium.sh --backend` e `--postgres`.
