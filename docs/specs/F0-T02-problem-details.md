# Spec F0-T02: Problem Details compatível em toda a API

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: não cria tela, rota de negócio nem migration.

- **Status:** Concluída
- **Data:** 2026-11-28 · **Aprovada em:** 2026-11-28 · **Responsável:** dono do produto
- **Tarefa:** F0-T02 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-13, RNF-14, RNF-15, RNF-09, RNF-10 · **Regras:** nenhuma RN do módulo se aplica (ver §4) · **ADRs:** 0007, 0004, 0002
- **Sub-tarefas:** `F0-T02-api` (organiza-ai-web). `F0-T02-web` e `F0-T02-mobile` **não se aplicam** (decisão D3, §11).
- **Depende de:** F0-T01 ✅. **O deploy em produção da API com esta mudança só acontece depois do 3.3.1 publicado**: o 3.3.1 sai da branch `release/3.3.1`, que não recebe esta mudança; a `main` pode avançar para a 4.0.

## 1. Problema e objetivo

Hoje a API responde erro como `{"message": "..."}` em `application/json`, sem `code` estável, sem `errors[]` por campo e sem formato único:

- `config/ErrosApi.java` tem 6 handlers que devolvem `Map.of("message", ...)` (linhas 20–52);
- `config/AutorizacaoFilter.java` escreve `{"message":"..."}` à mão para 401/403 (linhas 79–83);
- `security/AutenticacaoService.login` devolve `Map.of("message", ...)` em 401/403/429 (`erro()`, linha 149);
- ~30 `ResponseStatusException` em Tarefas, Admin, Conta e `UsuarioAtual` levam o texto da exceção direto ao cliente;
- rota inexistente, 405 e 415 caem no catch-all `@ExceptionHandler(Exception.class)` e tendem a virar **500 "Erro interno"** (a confirmar com teste no plano).

O web lê `erro.error?.message` em todas as telas e o app lê `body.message` em um único ponto (`organiza-ai/src/services/api.ts:29`). Nenhum dos dois lê `code` ou `errors[]` hoje.

**Objetivo:** toda resposta de erro da API em Problem Details (RFC 9457), com `message` preservado (compatibilidade 3.3.1), `code` estável e `errors[]` por campo, sem quebrar Tarefas, Admin, web ou app. Sucesso observável: qualquer erro de qualquer rota responde `application/problem+json` com o formato e os códigos da §8, e os textos atuais continuam iguais.

## 2. Usuários e cenários

- **Web (Angular 3.3.1):** "quando uma tela falha, continuo mostrando a mesma mensagem de hoje" (`erro.error?.message`).
- **App (Expo 3.3.1):** "quando uma chamada falha, continuo lendo `body.message`" (`api.ts`).
- **Admin:** "as mensagens de permissão, conflito e validação continuam as mesmas".
- **Suporte/desenvolvedor:** "com `code` e `correlationId` consigo distinguir validação, permissão, conflito e erro interno sem depender do texto".
- **Finanças (F1+):** "consigo lançar `ErroDominio` com código específico (`TRANSFERENCIA_MESMA_CONTA`) e campos, sem tocar no handler do núcleo".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | Toda resposta de erro gerada pela aplicação em `/api/**` (advice, filtro de autenticação e login) usa `application/problem+json` com `type`, `title`, `status`, `detail`, `message`, `code` e `instance` | Must |
| RF-02 | `message` é idêntico ao texto atual em todo erro existente (web, app, Admin e login) — ADR-0007 | Must |
| RF-03 | `code` é estável: derivado do status nos erros legados e específico em `ErroDominio` | Must |
| RF-04 | Validação de bean devolve `errors[]` por campo, ordenado, mantendo `message` genérico | Must |
| RF-05 | 401/403 do `AutorizacaoFilter`, do `UsuarioAtual`/`ContaService` e 401/403/429 do login usam o mesmo formato e codes próprios | Must |
| RF-06 | 404 de rota inexistente, 405 e 415 usam o mesmo formato (hoje viram 500) | Must |
| RF-07 | `ErroDominio` abstrata (código, status, título e campos) com handler no módulo Finanças, sem importar Spring no domínio | Must |
| RF-08 | 500 sem detalhe interno, com `correlationId` na resposta e no log | Must |
| RF-09 | `instance` contém só o path, nunca a query string | Must |
| RF-10 | Mensagens padrão do Bean Validation em pt-BR (RNF-09), sem texto em inglês em `errors[]` | Must |

## 4. Regras de negócio

Nenhuma RN de `REGRAS-DE-NEGOCIO.md` se aplica: esta tarefa não calcula nem movimenta dinheiro; centavos, zero, negativo e arredondamento ficam na F0-T07 e nas specs de Finanças. As regras abaixo são **regras de contrato (RC)** desta spec, rastreadas nos nomes dos testes.

- **RC-01** `message` = `detail`, sempre string; nenhum erro do formato novo pode omitir `message` (ADR-0007; compatibilidade com web e app 3.3.1).
- **RC-02** `code` em `UPPER_SNAKE_CASE`, sem acento; é contrato público — criar ou renomear code exige atualizar a tabela da §8 e a spec.
- **RC-03** `title` fixo por status, em pt-BR; `ErroDominio` pode sobrescrever o título (ADR-0004, RNF-09).
- **RC-04** `type` = `https://organizaai.evox.net.br/erros/<code-em-kebab-case>` (ex.: `TRANSFERENCIA_MESMA_CONTA` → `.../erros/transferencia-mesma-conta`). É URI de documentação, não precisa resolver (ADR-0007).
- **RC-05** 4xx = erro do cliente; 5xx = erro do servidor; regra de negócio = 422 (ADR-0007).
- **RC-06** `errors[]` só em 400 de validação e em `ErroDominio` com campos; cada item é `{ "campo", "mensagem" }`, `campo` é o caminho (`nome`, `itens[0].tarefaId`) e erros globais usam `_global`; ordenar por `campo` e não incluir o valor rejeitado (minimização, RNF-05).
- **RC-07** 500 nunca inclui stack trace, nome de classe, SQL, mensagem da exceção ou dado pessoal; inclui `correlationId` (UUID) que também vai para o log (ADR-0007, RNF-10).
- **RC-08** `instance` = path da requisição sem query string, para não ecoar `usuarioId` e outros parâmetros (RNF-05). Ex.: erro em `GET /api/tarefas?usuarioId=999` → `"instance": "/api/tarefas"`.
- **RC-09** `Content-Type: application/problem+json` sempre; aceitar `Accept: application/json`, `Accept: application/problem+json` e `Accept: */*` sem transformar em 406.
- **RC-10** `ErroDominio` tem precedência sobre o handler genérico (ordem dos `@RestControllerAdvice`), garantida por teste; status fora de 4xx/5xx falha fechado em 500 `ERRO_INTERNO`.
- **RC-11** Nenhum texto de erro atual muda nesta tarefa; a única mudança de status é de casos hoje quebrados (500) para 404/405/415 (RF-06).
- **RC-12** `NumberFormatException` e `IllegalArgumentException` sem mensagem usam "Dados inválidos."; os demais `IllegalArgumentException` mantêm o texto atual (decisão D4).
- **RC-13** Código novo não pode voltar a devolver `Map.of("message", ...)`; usa o helper central ou `ErroDominio` (ADR-0007, regra do agente de IA).
- **RC-14** Nenhuma dependência nova: `ProblemDetail`, Jackson e Hibernate Validator já estão na stack (STACK.md).
- **RC-15** O `X-Correlation-Id` do cliente só é aceito se for UUID válido (até 36 caracteres); qualquer outro valor é ignorado e um UUID novo é gerado — o valor inválido nunca é refletido na resposta nem no log (RNF-10).

## 5. Fora de escopo

- Refatorar os ~30 `ResponseStatusException` existentes para `ErroDominio` com code específico (decisão D1; fica para F1+ quando cada caso for tocado).
- Subclasses concretas de `ErroDominio` (`TransferenciaMesmaContaException`, `LancamentoImutavelException`, …): criadas na primeira tarefa que as usar (F1-T04, F1-T03). A F0-T02 entrega a base e o handler.
- Implementar `errors[]` nas telas do web/app (F0-T08) e traduzir `code` em mensagens de UI.
- Header `Idempotency-Key`, idempotência e concorrência (F0-T07, RN-100 a RN-103).
- Feature flag e `GET /api/modulos` (F0-T03); nenhuma rota `/api/financas/**` existe nesta tarefa.
- Versionamento `/v1` e OpenAPI (dívida P2 do STACK).
- Testes de contrato no web e no app (decisão D3); validação manual entra no `/wrap-up`.
- 406 (`Accept` incompatível) e 413 (upload): não são alcançáveis hoje (sem `produces` e sem upload); a tarefa que os introduzir aplica o mesmo formato.
- Personalizar o `/error` do container (erro fora do MVC): fora do escopo; os caminhos atuais (advice, filtro e login) cobrem toda a aplicação. Se o container emitir erro próprio, ele não é contrato desta spec.
- Correlation distribuída/tracing (OpenTelemetry) e rate limit novo.

> **Atualização 2026-11-28 (BUG-01 resolvido):** os 15 `ResponseEntity.notFound()` de Tarefas/Categorias/Hábitos foram convertidos para `RecursoNaoEncontradoException` → 404 `NAO_ENCONTRADO` com `message="Registro não encontrado. Atualize a lista."`. Os três `criar` defensivos (usuário inexistente) também foram convertidos, mas não são alcançáveis por HTTP porque o filtro exige sessão válida.

## 6. Critérios de aceite

- [x] **CA1** — Dado `PUT /api/usuarios/perfil` autenticado com `{"nome":""}`, quando envio, então 400 `application/problem+json` com `code=DADOS_INVALIDOS`, `message="Confira os campos informados."` e `errors[]` contendo `campo=nome` com "Informe seu nome." e "O nome deve ter entre 2 e 100 caracteres."
- [x] **CA2** — Dado login com senha errada, quando envio, então 401 `CREDENCIAIS_INVALIDAS` com `message="E-mail ou senha incorretos."`; conta bloqueada → 403 `CONTA_INDISPONIVEL` com "Conta indisponível. Procure um administrador."; limite de tentativas → 429 `MUITAS_TENTATIVAS` com "Muitas tentativas. Aguarde alguns minutos e tente novamente." (textos de hoje).
- [x] **CA3** — Dada requisição sem `Authorization` para `GET /api/tarefas`, quando chamo, então 401 `NAO_AUTENTICADO` com `message="Sessão expirada. Entre novamente."`; com `usuarioId` de outro usuário → 403 `SEM_PERMISSAO` com "Acesso não permitido."; `Content-Type` problem+json nos dois.
- [x] **CA4** — Dado planejamento de Tarefas salvo com `versao=4`, quando envio `versao=3`, então 409 `CONFLITO` com `message="O plano foi alterado em outro dispositivo. Recarregue e tente novamente."` (não regressão de Tarefas).
- [x] **CA5** — Dado `GET /api/nao-existe` autenticado, quando chamo, então 404 `NAO_ENCONTRADO` com `message="Recurso não encontrado."` (hoje 500); `DELETE /api/usuarios/perfil` → 405 `METODO_NAO_PERMITIDO` com `message="Método não permitido para esta rota."`; `POST /api/tarefas` com `Content-Type: text/plain` → 415 `MIDIA_NAO_SUPORTADA` com `message="Envie o conteúdo como application/json."`; os três com `code` e `message` presentes, sem handler padrão do Boot.
- [x] **CA6** — Dado `ErroDominio` de teste com `codigo=TRANSFERENCIA_MESMA_CONTA`, `status=422` e `campos=[contaDestinoId]`, quando lançado, então 422 com `code`, `title="Contas iguais"`, `errors[]` e precedência sobre o handler genérico; `status=999` → 500 `ERRO_INTERNO` (fail closed).
- [x] **CA7** — Dada exceção inesperada, quando ocorre, então 500 `ERRO_INTERNO` com `message="Erro interno. Tente novamente mais tarde."`, `correlationId` presente e o mesmo id no log; nenhum stack trace, nome de classe, SQL ou mensagem original na resposta.
- [x] **CA8** — Dado erro em `GET /api/tarefas?usuarioId=999`, quando respondo, então `instance="/api/tarefas"` (sem `?usuarioId=999`).
- [x] **CA-correlacao** — Dado `X-Correlation-Id: abc` (inválido), quando ocorre um 500, então a resposta traz um UUID novo e o valor `abc` não aparece no corpo nem no log; com um UUID válido, ele é reutilizado.
- [x] **CA-limite** — `PlanejamentoRequest.itens` com 101 itens → 400 `DADOS_INVALIDOS` com `campo=itens`; 10 erros no mesmo payload aparecem ordenados; dois erros no mesmo campo não se sobrescrevem; `Accept: application/json` e `Accept: */*` não viram 406; payload de 1 MB em `/api` não vira 500.
- [x] **CA-isolamento** — 404 não revela recurso de outro usuário (não troca para 403); `instance` não ecoa query; 401/403 não incluem e-mail, token ou id de outro usuário; 500 não inclui dado pessoal.
- [x] **CA-flag** — A flag `app.modulos.financas.habilitado` nasce na F0-T03; nesta tarefa não existe rota `/api/financas/**` e nenhum comportamento de erro depende da flag. O teste de 404 com a flag desligada é entregue na F0-T03.
- [x] **CA-tarefas** — Todos os erros de Tarefas e Admin mantêm status e `message`; suíte existente e gate `bash scripts/verify-premium.sh` verdes; nenhum teste enfraquecido.
- [ ] **CA-compat** — Login e uma tela de Tarefas exercitados no navegador e uma chamada no app (ou emulador) continuam mostrando a mensagem do servidor (`message`) com o novo `Content-Type` (verificação manual do dono, pendente).
- [ ] **CA-deploy** — A branch pode ser mergeada na `main`, mas o deploy da API com esta mudança só acontece depois do 3.3.1 publicado (com o hotfix de segurança); pendente de entrega.

> Não há critério com valores em reais nesta tarefa: não há campo monetário nem cálculo. Os limites de dinheiro (R$ 0,01, R$ 0,00, negativo, centavos ímpares) pertencem à F0-T07 e às specs de Finanças.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** RBAC e isolamento não mudam; 401/403 do filtro e do `UsuarioAtual` são preservados; erro não revela existência de recurso de outro usuário (404), detalhe interno (500) nem dado pessoal (RNF-05, SEGURANCA-LGPD §1).
- **Dados pessoais e retenção:** nenhum dado novo; `instance` sem query; `errors[]` sem valor rejeitado; log do 500 só com `correlationId` e stack trace no servidor (RNF-10).
- **Performance:** o caminho de erro não adiciona consulta ao banco; custo desprezível frente ao RNF-02 (< 300 ms p95 nas páginas principais).
- **Acessibilidade:** não há tela nesta tarefa; as mensagens são pt-BR e reaproveitadas pelo web/app (RNF-09).
- **Compatibilidade:** `message` idêntico; Angular 19 usa XHR `responseType: 'json'` e o app usa `fetch().json()`, que parseiam `application/problem+json`; a verificação manual do CA-compat é obrigatória.
- **Observabilidade:** 500 logado com `correlationId`; nenhum SQL/parâmetro em log (`spring.jpa.show-sql=false`).

## 8. Contrato da API

Não há rota nova: o contrato vale para **toda** resposta de erro gerada pela aplicação em `/api/**`, inclusive as geradas antes do controller (filtro de autenticação).

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| qualquer | `/api/**` | qualquer | sucesso **inalterado** | `application/problem+json` em qualquer erro |
| POST | `/api/usuarios/login` | `LoginRequest` | 200 sessão | 401 `CREDENCIAIS_INVALIDAS` · 403 `CONTA_INDISPONIVEL` · 429 `MUITAS_TENTATIVAS` |
| PUT | `/api/usuarios/perfil` | `PerfilRequest` | 200 `PerfilResponse` | 400 `DADOS_INVALIDOS` (com `errors[]`) · 401 `NAO_AUTENTICADO` |
| PUT | `/api/produtividade/planejamento` | `PlanejamentoRequest` | 200 `PlanejamentoResponse` | 400 `DADOS_INVALIDOS` · 409 `CONFLITO` |
| qualquer | rota inexistente | — | — | 404 `NAO_ENCONTRADO` · 405 `METODO_NAO_PERMITIDO` · 415 `MIDIA_NAO_SUPORTADA` |
| qualquer | qualquer rota | — | — | 500 `ERRO_INTERNO` (com `correlationId`) |

### 8.1 Codes por status (erros legados)

| Status | `code` | `title` | Origem |
|---|---|---|---|
| 400 | `DADOS_INVALIDOS` | Dados inválidos | Bean Validation (`MethodArgumentNotValidException`); inclui `errors[]` |
| 400 | `REQUISICAO_INVALIDA` | Requisição inválida | JSON malformado, parâmetro ausente/tipo errado, `IllegalArgumentException` |
| 401 | `NAO_AUTENTICADO` | Não autenticado | Bearer ausente/expirado (`AutorizacaoFilter`, `UsuarioAtual`, `ContaService`) |
| 401 | `CREDENCIAIS_INVALIDAS` | Credenciais inválidas | Login com e-mail/senha incorretos |
| 403 | `SEM_PERMISSAO` | Acesso negado | RBAC, `usuarioId` divergente, admin sem papel |
| 403 | `CONTA_INDISPONIVEL` | Conta indisponível | Login/filtro com conta bloqueada, inativa ou excluída |
| 404 | `NAO_ENCONTRADO` | Não encontrado | Recurso ou rota inexistente |
| 405 | `METODO_NAO_PERMITIDO` | Método não permitido | Método HTTP não suportado na rota |
| 409 | `CONFLITO` | Conflito | Concorrência, duplicidade, integridade |
| 415 | `MIDIA_NAO_SUPORTADA` | Mídia não suportada | `Content-Type` não JSON |
| 422 | `REGRA_DE_NEGOCIO` | Regra de negócio | `ResponseStatusException(422)` sem `ErroDominio` |
| 422 | `<CODE_DO_DOMINIO>` | título do `ErroDominio` | `ErroDominio` (ex.: `TRANSFERENCIA_MESMA_CONTA`) |
| 429 | `MUITAS_TENTATIVAS` | Muitas tentativas | Rate limit de login |
| 500 | `ERRO_INTERNO` | Erro interno | Exceção inesperada ou status inválido de `ErroDominio`; inclui `correlationId` |
| outros 4xx | `ERRO_HTTP` | Erro | Fallback de `ResponseStatusException` não mapeado (título genérico em pt-BR, sem a frase do framework) |

`type` = `https://organizaai.evox.net.br/erros/<code-em-kebab-case>`; `instance` = path sem query (RC-04, RC-08). Em 5xx, `message`/`detail` são sempre o texto genérico, mesmo que a exceção traga `reason` (RC-07).

Mensagens: 404 de **rota inexistente** "Recurso não encontrado."; 404 de recurso de Tarefas/Categorias/Hábitos "Registro não encontrado. Atualize a lista."; demais 404 mantêm a mensagem atual (ex.: "Conta não encontrada."); 405 "Método não permitido para esta rota."; 415 "Envie o conteúdo como application/json.".

### 8.2 Exemplos

**400 — validação** (`PUT /api/usuarios/perfil` com `{"nome":""}`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/dados-invalidos",
  "title": "Dados inválidos",
  "status": 400,
  "detail": "Confira os campos informados.",
  "message": "Confira os campos informados.",
  "code": "DADOS_INVALIDOS",
  "instance": "/api/usuarios/perfil",
  "errors": [
    { "campo": "nome", "mensagem": "Informe seu nome." },
    { "campo": "nome", "mensagem": "O nome deve ter entre 2 e 100 caracteres." }
  ]
}
```

**401 — filtro de autenticação** (`GET /api/tarefas` sem Bearer):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-autenticado",
  "title": "Não autenticado",
  "status": 401,
  "detail": "Sessão expirada. Entre novamente.",
  "message": "Sessão expirada. Entre novamente.",
  "code": "NAO_AUTENTICADO",
  "instance": "/api/tarefas"
}
```

**403 — `usuarioId` de outro dono (filtro)** (`GET /api/tarefas?usuarioId=<outro>`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/sem-permissao",
  "title": "Acesso negado",
  "status": 403,
  "detail": "Acesso não permitido.",
  "message": "Acesso não permitido.",
  "code": "SEM_PERMISSAO",
  "instance": "/api/tarefas"
}
```

**404 — rota inexistente** (`GET /api/nao-existe`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-encontrado",
  "title": "Não encontrado",
  "status": 404,
  "detail": "Recurso não encontrado.",
  "message": "Recurso não encontrado.",
  "code": "NAO_ENCONTRADO",
  "instance": "/api/nao-existe"
}
```

**405 — método não permitido** (`DELETE /api/usuarios/perfil`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/metodo-nao-permitido",
  "title": "Método não permitido",
  "status": 405,
  "detail": "Método não permitido para esta rota.",
  "message": "Método não permitido para esta rota.",
  "code": "METODO_NAO_PERMITIDO",
  "instance": "/api/usuarios/perfil"
}
```

**415 — mídia não suportada** (`POST /api/tarefas` com `Content-Type: text/plain`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/midia-nao-suportada",
  "title": "Mídia não suportada",
  "status": 415,
  "detail": "Envie o conteúdo como application/json.",
  "message": "Envie o conteúdo como application/json.",
  "code": "MIDIA_NAO_SUPORTADA",
  "instance": "/api/tarefas"
}
```

**409 — não regressão de Tarefas** (`PUT /api/produtividade/planejamento` com versão antiga):
```json
{
  "type": "https://organizaai.evox.net.br/erros/conflito",
  "title": "Conflito",
  "status": 409,
  "detail": "O plano foi alterado em outro dispositivo. Recarregue e tente novamente.",
  "message": "O plano foi alterado em outro dispositivo. Recarregue e tente novamente.",
  "code": "CONFLITO",
  "instance": "/api/produtividade/planejamento"
}
```

**422 — `ErroDominio`** (exemplo do formato; a rota só existe na F1-T04):
```json
{
  "type": "https://organizaai.evox.net.br/erros/transferencia-mesma-conta",
  "title": "Contas iguais",
  "status": 422,
  "detail": "Escolha contas diferentes para a transferência.",
  "message": "Escolha contas diferentes para a transferência.",
  "code": "TRANSFERENCIA_MESMA_CONTA",
  "instance": "/api/financas/transferencias",
  "errors": [{ "campo": "contaDestinoId", "mensagem": "Escolha contas diferentes" }]
}
```

**500 — erro interno**:
```json
{
  "type": "https://organizaai.evox.net.br/erros/erro-interno",
  "title": "Erro interno",
  "status": 500,
  "detail": "Erro interno. Tente novamente mais tarde.",
  "message": "Erro interno. Tente novamente mais tarde.",
  "code": "ERRO_INTERNO",
  "instance": "/api/tarefas",
  "correlationId": "8f14e45f-ceea-4b1e-9a0e-2b7c1c1d9c11"
}
```

> Formato e campos verificados por `ErrosContratoTests` + `ErrosContratoComplementoTests` (integração HTTP com H2) e cobertos no PostgreSQL por `PostgresIntegrationTests.errosDeAutenticacaoPermissaoERotaSaoProblemDetailsNoPostgreSQL`. O gate `--postgres` passou via Colima em 2026-11-28. Os caminhos de 422 e 500 são ilustrativos: o 422 real só existe na F1-T04 e o 500 pode ocorrer em qualquer rota.

## 9. Impacto por camada

- **API:**
  - `config/ErrosApi.java` reescrito sobre `ProblemDetail`, com handlers **explícitos** para `NoResourceFoundException` (404), `HttpRequestMethodNotSupportedException` (405), `HttpMediaTypeNotSupportedException` (415), `MethodArgumentNotValidException` (400 + `errors[]`), `HttpMessageNotReadableException`/`MissingServletRequestParameterException`/`MethodArgumentTypeMismatchException` (400), `ResponseStatusException`, `DataIntegrityViolationException` (409), `IllegalArgumentException` (400) e `Exception` (500). **Decisão: handlers explícitos, sem estender `ResponseEntityExceptionHandler` e sem `spring.mvc.problemdetails.enabled`** — o Boot não registra o handler padrão e 404/405/415/validação sempre saem com `message` e `code`. `@Order` só para o `ErroDominio` (financeiro antes do genérico). Copia os headers das exceções (`Allow` no 405, `Accept` no 415, `Retry-After` em `ResponseStatusException`).
  - `controller/TarefaController.java`, `CategoriaController.java`, `HabitoController.java` + `config/RecursoNaoEncontradoException.java`: os 15 `ResponseEntity.notFound()` convertidos para 404 `NAO_ENCONTRADO` com `message="Registro não encontrado. Atualize a lista."` (BUG-01).
  - `config/ProblemasApi.java` (novo): helper único que monta `ProblemDetail` com `type`/`title`/`status`/`detail`/`message`/`code`/`instance`/`errors`/`correlationId` e a sobrecarga `resposta(problema, headers)`, usado pelo advice e pelo filtro.
  - `config/CorsConfig.java`: `X-Correlation-Id` incluído em `setAllowedHeaders` para o preflight.
  - `config/AutorizacaoFilter.java`: 401/403 passam pelo helper e são serializados com Jackson (fim da concatenação manual de JSON); `Content-Type` problem+json. O path de autorização é o `UrlPathHelper.getPathWithinApplication` (decodificado, sem `;matrix`); paths em `/api` com `%`, `;`, `//`, `/./` ou `/../` retornam 400 `REQUISICAO_INVALIDA` antes do controller (hotfix de segurança de 2026-11-28).
  - `security/AutenticacaoService.java` + `controller/UsuarioController.java`: falhas de login passam a carregar `codigo` + `mensagem` (ex.: `ErroLogin(status, codigo, mensagem)`), o sucesso mantém o `Resultado(status, corpo)`; o controller monta o Problem Details.
  - `security/RequisicaoInfo.java`: `correlacao()` resolvida uma vez por requisição (atributo), reutilizada pela auditoria e pelo log do 500; o `X-Correlation-Id` do cliente só é aceito se for **UUID válido (até 36 caracteres)** — qualquer outro valor é ignorado e um UUID novo é gerado (nunca refletir o valor inválido).
  - `financas/dominio/ErroDominio.java` + `financas/dominio/ErroCampo.java` (puros: sem Spring/JPA, conforme ARQUITETURA §2 regra 1). `codigo`/`campos` inválidos lançam `IllegalStateException` (erro de programação → 500 genérico, não 400).
  - `financas/config/ErrosFinancasApi.java`: `@RestControllerAdvice` do módulo para `ErroDominio`, com precedência sobre o advice do núcleo; o núcleo continua sem importar `financas` (ARQUITETURA §2 regra 2). Status 5xx do domínio falham fechados em `ERRO_INTERNO` com `correlationId`; nunca devolvem `code`/`message` do domínio.
  - `application.properties`: apenas o locale fixo `pt_BR` (`spring.web.locale=pt_BR`, `spring.web.locale-resolver=fixed`). **Não ligar `spring.mvc.problemdetails.enabled`**: o `ErrosApi` cobre explicitamente os casos da §8.1 e o handler padrão do Boot não entra no caminho. O `LocalValidatorFactoryBean` do Spring 7 envolve o interpolador em `LocaleContextMessageInterpolator`, que lê o locale do MVC — as mensagens padrão do Bean Validation saem em pt-BR (confirmar com teste, RF-10).
  - **Sem migration, entidade ou repositório.** Nenhuma dependência nova.
- **Web:** nenhuma mudança de produção. `erro.error?.message` continua funcionando; `errors[]`/`code` serão consumidos na F0-T08. Sem teste novo (D3); verificação manual no CA-compat.
- **Mobile:** nenhuma mudança. `src/services/api.ts:29` lê `body.message`; `fetch().json()` parseia problem+json. Sem teste novo (D3); verificação manual no CA-compat.
- **Skills:** `ds-api` + `ds-security` + `ds-testing`; `ds-code-java` + `organiza-financas-backend` para `ErroDominio`/handler do módulo.
- **Threat model:** não nesta tarefa; o risco de vazamento de detalhe interno em 401/403/500 está coberto pelos CA-isolamento/CA7 e entra no threat model do módulo (F0-T09).
- **ADR:** nenhuma nova; ADR-0007 já decide o formato e D6 está aprovada (handler de `ErroDominio` no módulo, `ProblemasApi` no núcleo, preservando as regras 1 e 2 da ARQUITETURA §2).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Formato completo em 400/401/403/404/405/409/415/422/429/500 | API | integração HTTP | RF-01, RNF-13 |
| `message` igual ao texto atual em login, filtro, validação e conflito de Tarefas | API | integração HTTP | RF-02, RC-11 |
| `errors[]` ordenado, `campo` aninhado (`itens[0].tarefaId`), dois erros no mesmo campo e `message`/`code` presentes | API | integração HTTP | RF-04, RC-06 |
| Mensagem padrão de `@Positive` em `PlanejamentoItem.tarefaId` em pt-BR | API | integração HTTP | RF-10, RNF-09 |
| Login 401/403/429 com codes e textos | API | integração HTTP | RF-05 |
| Filtro 401/403 com `Content-Type` problem+json e JSON escapado | API | integração HTTP | RF-05 |
| 404/405/415 com `message` e `code` presentes (sem handler padrão do Boot) | API | integração HTTP | RF-06, RC-11 |
| 404 de recurso em Tarefas/Categorias/Hábitos com `message`/`code`/`type` e isolamento (404, não 403) | API | integração HTTP | RF-01/06, CA-isolamento, BUG-01 |
| Paths codificados/matrix/`//`/`..` não burlam o filtro (400/401); admin normal 403; rotas públicas 200 | API | integração HTTP | RF-05, hotfix de segurança |
| `ErroDominio` com precedência sobre o genérico e fail closed em status inválido | API | integração HTTP | RF-07, RC-10 |
| `ErroDominio` 5xx (500/503) → 500 `ERRO_INTERNO` com `correlationId`, sem vazar código/mensagem do domínio | API | integração HTTP | RC-07, RC-10 |
| 500 sem detalhe + `correlationId` no corpo e no log | API | integração HTTP + captura de log | RF-08, RC-07 |
| 405 com `Allow` e 415 com `Accept` preservados | API | integração HTTP | RF-06, RC-11 |
| Preflight CORS permite `X-Correlation-Id` | API | integração HTTP | RC-15 |
| `X-Correlation-Id` válido é reutilizado; inválido (texto, > 36 chars, UUID malformado) é ignorado e gera UUID novo | API | integração HTTP/JUnit | RF-08, RC-15 |
| `instance` sem query string | API | integração HTTP | RF-09, RC-08 |
| `Accept: application/json`, `application/problem+json` e `*/*` | API | integração HTTP | RC-09 |
| Não regressão de Tarefas/Admin (status + `message`) | API | suíte existente + integração HTTP | RNF-14, CA-tarefas |
| Leitura de `message` no web e no app com problem+json | Web/Mobile | manual | CA-compat |
| Gate | repo | `bash scripts/verify-premium.sh` | DoD |

Execução final em 2026-11-28: `bash scripts/verify-premium.sh --backend` verde — **98 testes H2**, 0 falhas/erros/skips. `--postgres` verde via Colima (`DOCKER_HOST=unix://$HOME/.colima/default/docker.sock`, `TESTCONTAINERS_RYUK_DISABLED=true`) — **8 testes PostgreSQL**, 0 falhas/skips. BUG-01 resolvido; correções da revisão aplicadas; hotfix de segurança do `AutorizacaoFilter` (path codificado/matrix) confirmado por teste que falhava antes (200 sem token) e corrigido.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-28** pelo dono do produto; decisões:

- **D1 — Code dos erros legados:** `code` genérico derivado do status no `ErrosApi`; `message` atual mantido; os ~30 `ResponseStatusException` não são refatorados nesta tarefa.
- **D2 — Cobertura:** Problem Details em toda a API, inclusive 401/403 do filtro, login, 404 de rota, 405 e 415 (hoje 500).
- **D3 — Testes de contrato:** só no backend (integração HTTP prova o `message` que web e app leem); `-web`/`-mobile` não se aplicam e a linha do roadmap foi ajustada.
- **D4 — Texto dos 400:** mensagens atuais mantidas em `message`/`detail`; `NumberFormatException` e mensagem nula usam "Dados inválidos.".
- **D5 — Ordem com o 3.3.1:** implementar e mergear na `main` normalmente; o 3.3.1 sai da `release/3.3.1` sem esta mudança e o deploy da API com Problem Details só acontece depois do 3.3.1 (registrado em `Depende de`; pendência no `PROGRESS.md`).
- **D6 — Local do `ErroDominio`:** `financas.dominio` (puro) + handler em `financas/config`, preservando as regras 1 e 2 da ARQUITETURA §2; sem ADR nova.
- **D7 — Correlação:** `correlationId` só no 500 (corpo e log), resolvido uma vez por requisição; `X-Correlation-Id` do cliente só é aceito se UUID válido (até 36 caracteres), qualquer outro valor é ignorado e gera UUID novo; não vai nos demais erros.
- **D8 — Locale:** mensagens padrão do Bean Validation em pt-BR via locale fixo, cobertas por teste.
- **D9 — Handler dos erros do Spring:** handlers explícitos no `ErrosApi` (`NoResourceFoundException`, `HttpRequestMethodNotSupportedException`, `HttpMediaTypeNotSupportedException` e validação), **sem** `spring.mvc.problemdetails.enabled` e **sem** estender `ResponseEntityExceptionHandler`; 404/405/415/validação sempre com `message` e `code`, cobertos por teste.
