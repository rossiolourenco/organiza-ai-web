# Spec F0-T03: Feature flag do módulo Finanças e `GET /api/modulos`

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: não cria tela, rota de negócio nem migration.

- **Status:** Concluída
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T03 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-15, RNF-14 · **Regras:** nenhuma RN do módulo se aplica (ver §4) · **ADRs:** 0002, 0011, 0007
- **Sub-tarefas:** `F0-T03-api` (organiza-ai-web). `F0-T03-web` e `F0-T03-mobile` **não se aplicam** (D1, §11): a
  coluna Web/Mobile do roadmap está `—` e os clientes só consomem `GET /api/modulos` na F0-T04.
- **Depende de:** F0-T02 ✅ (Problem Details, usado no 404 da flag desligada).

## 1. Problema e objetivo

O módulo Finanças vai nascer dentro da mesma API (ADR-0002), mas precisa ficar **desligado** até o 4.0: nenhuma
rota `/api/financas/**` pode responder com o módulo desligado, e os clientes (web e app) precisam saber se
Finanças está habilitado antes de mostrar o seletor de módulo (ADR-0011). Hoje não existe flag, não existe
`GET /api/modulos` e nada impede que uma classe do núcleo importe `br.com.organizaai.backend.financas` — regra
de dependência da ARQUITETURA §2 que até agora só está escrita.

**Objetivo:** entregar (a) a feature flag `app.modulos.financas.habilitado` (padrão `false`) com um ponto único
de leitura no módulo, (b) o endpoint autenticado `GET /api/modulos` que anuncia Tarefas e Finanças, (c) o bloqueio
404 de qualquer rota `/api/financas/**` com a flag desligada e (d) o teste de arquitetura que falha se o núcleo
passar a depender de `financas`. Sucesso observável: nenhuma mudança de comportamento nas rotas existentes; a flag
ligada/desligada é observável por teste; um import de `financas` no núcleo quebra a suíte.

## 2. Usuários e cenários

- **Web (F0-T04):** "chamo `GET /api/modulos` e só mostro o seletor `Tarefas | Finanças` quando `financas=true`".
- **App (F0-T04):** mesmo contrato de `GET /api/modulos` na mesma conta e sessão.
- **Dono do produto/operação:** "ligo Finanças por variável de ambiente no ambiente que eu quiser
  (`MODULOS_FINANCAS_HABILITADO=true`), sem deploy de código e sem afetar Tarefas".
- **Desenvolvedor:** "se eu importar `financas` no núcleo, o build falha com uma mensagem clara".
- **Suporte:** "com Finanças desligada, `/api/financas/...` responde o mesmo 404 de rota inexistente — não
  vaza que o módulo existe".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | A flag `app.modulos.financas.habilitado` existe, tem padrão `false`, é sobrescrevível por `MODULOS_FINANCAS_HABILITADO` e trata valor vazio como `false` e valor não reconhecido como falha de inicialização | Must |
| RF-02 | `GET /api/modulos` (Bearer obrigatório) responde `200 application/json` com `{"tarefas": true, "financas": <flag>}` | Must |
| RF-03 | Com a flag desligada, toda requisição autenticada a `/api/financas` e `/api/financas/**` responde `404` Problem Details `NAO_ENCONTRADO` com `message="Recurso não encontrado."` | Must |
| RF-04 | Com a flag ligada, `/api/financas/**` segue para o controller normalmente (nada bloqueia) | Must |
| RF-05 | Teste de arquitetura falha se qualquer arquivo de `br.com.organizaai.backend` **fora** de `financas` importar `br.com.organizaai.backend.financas` | Must |
| RF-06 | `financas.dominio` continua Java puro: teste de arquitetura falha se importar Spring, JPA, Jackson ou qualquer coisa fora de `java.*` e do próprio pacote | Must |
| RF-07 | Nenhuma rota de Tarefas, Conta ou Admin muda de status, corpo ou comportamento | Must |

## 4. Regras de negócio

Nenhuma RN de `REGRAS-DE-NEGOCIO.md` se aplica: não há dinheiro, saldo, parcela nem cálculo nesta tarefa.
As regras abaixo são **regras de contrato (RC)** desta spec, rastreadas nos nomes dos testes.

- **RC-01** O nome da flag é contrato de operação: `app.modulos.financas.habilitado` (propriedade Spring) e
  `MODULOS_FINANCAS_HABILITADO` (variável de ambiente). Renomear exige atualizar esta spec e o guia de deploy.
- **RC-02** Padrão `false` em **todos** os perfis (`application.properties`); ligar é decisão de ambiente, nunca
  do código (ADR-0002).
- **RC-03** `GET /api/modulos` é autenticado e não exige RBAC além de sessão válida e conta ativa (o seletor de
  módulo é de qualquer usuário). Não vira rota pública.
- **RC-04** Contrato do corpo: objeto JSON cujas chaves são IDs de módulo (`tarefas`, `financas`), com `boolean`;
  `tarefas` é sempre `true` (módulo do núcleo, sem flag). Novos módulos acrescentam chaves, sem quebrar clientes.
- **RC-05** Flag desligada = 404, nunca 403/451: o módulo desligado é indistinguível de rota inexistente para quem
  está autenticado (não revela roadmap nem existência de recurso). A resposta é idêntica à do 404 de rota
  inexistente do `ErrosApi` — mesmo `status`, `code`, `title`, `type`, `message`, `detail` e **o mesmo
  `Content-Type` exato** (`application/problem+json`, sem charset), com `instance` do path (ADR-0007).
- **RC-06** O bloqueio da flag roda **depois** do `AutorizacaoFilter`: sem token ou com token inválido → 401
  (não 404). A ordem é garantida por teste.
- **RC-07** A flag é lida uma vez por processo (bean imutável). Mudar exige reinício do backend — suficiente para
  um kill switch de release e mais simples de auditar.
- **RC-08** Sem dependência nova (nada de ArchUnit): o teste de arquitetura lê os fontes com `java.nio.file`.
- **RC-09** Sem migration, entidade, repositório ou tabela nesta tarefa (MODELO-DE-DADOS §1 não é tocado).
- **RC-10** `/api/modulos` não é cacheável por CDN: herda `Cache-Control: no-store` do `AutorizacaoFilter`;
  nenhum header novo é necessário, verificado por teste.
- **RC-11** Leitura da flag: ausente, vazio, espaços ou só NBSP → `false` (não derruba o boot); `true`/`false` sem
  diferenciar caixa → valor; qualquer outro texto → `IllegalStateException` no startup citando a propriedade e a
  variável (fail closed e barulhento, D8). Usa `strip()`/`isBlank()` com NBSP normalizado, não `trim()`.
- **RC-12** IDs de módulo são contrato público: `ModulosController` normaliza (`strip()` + minúsculas com
  `Locale.ROOT`) e valida o formato `^[a-z][a-z0-9-]*$`; `id` nulo, fora do formato, duplicado após a normalização
  ou reservado (`tarefas`, sem diferenciar caixa/espaços) falha a inicialização em vez de sobrescrever o valor no
  JSON (D9). A chave exposta é sempre a normalizada.

## 5. Fora de escopo

- Seletor de módulo, rotas e telas de Finanças no web/app (F0-T04).
- Qualquer rota `/api/financas/**` real: nesta tarefa só existe uma rota **de teste** em `src/test` para provar o
  bloqueio da flag. A primeira rota real nasce na F0-T05/F1-T01 e já passa pelo mesmo interceptor.
- Guard de flag em `@Scheduled`/jobs (F2-T05) e em rotas fora de `/api/financas/**` (nenhuma existe).
- Rate limit, auditoria de acesso à flag, telemetria de módulo e OpenAPI/versionamento `/v1` (dívidas P2).
- Ler `GET /api/modulos` no web/app e cache local do último módulo (F0-T04).

## 6. Critérios de aceite

- [x] **CA1** — Dado usuário autenticado e flag com o padrão, quando `GET /api/modulos`, então 200
  `application/json` com `tarefas: true` e `financas: false` (contrato aditivo: outras chaves podem existir) e
  `Cache-Control: no-store`.
- [x] **CA2** — Dado `MODULOS_FINANCAS_HABILITADO=true` (ou `app.modulos.financas.habilitado=true`), quando
  `GET /api/modulos`, então 200 com `{"tarefas": true, "financas": true}`.
- [x] **CA3** — Dado `GET /api/modulos` sem `Authorization` ou com token inválido, quando chamo, então 401
  `application/problem+json` com `code=NAO_AUTENTICADO` (filtro atual, sem novo caminho público).
- [x] **CA4** — Dada rota `/api/financas/**` (rota de teste) com a flag desligada, quando autenticado,
  então 404 com `code=NAO_ENCONTRADO`, `message="Recurso não encontrado."`, `instance` do path, `Content-Type`
  literal `application/problem+json` (sem charset) e **`status`, `code`, `title`, `type`, `message`, `detail` e
  `Content-Type` idênticos** aos do controle `GET /api/nao-existe` (fora do prefixo guardado, que chega ao
  `ErrosApi` sem passar pelo `FinancasWebConfig`); sem token ou com token inválido → 401 (auth antes da flag).
- [x] **CA5** — Com a flag ligada, a mesma rota de teste responde 200 com o corpo do controller (o interceptor
  não interfere).
- [x] **CA6** — Dado um import de `br.com.organizaai.backend.financas` em qualquer classe do núcleo, quando a
  suíte roda, então `ArquiteturaModulosTests` falha nomeando o arquivo; `financas.dominio` não importa Spring/JPA.
- [x] **CA7** — O teste de arquitetura **não é vazio**: verifica no mínimo 30 arquivos do núcleo e no mínimo os 2
  arquivos de `financas.dominio` existentes (se o scan quebrar, o teste falha em vez de passar em silêncio).
- [x] **CA8** — Dado `app.modulos.financas.habilitado` ausente, vazio, só espaços ou só NBSP, quando o contexto
  sobe, então o boot não falha e `financas` sai `false`; com valor não reconhecido (`yes`), então o boot falha com
  mensagem que cita a propriedade e a variável (RC-11).
- [x] **CA9** — Dado um `ModuloHabilitado` com `id` reservado em qualquer caixa/espaço (`tarefas`, `Tarefas`,
  `TAREFAS`, `tarefas `), duplicado após normalização ou fora do formato (nulo, vazio, com espaço, acento ou
  maiúscula inválida), quando o contexto sobe, então `ModulosController` falha a inicialização; id com maiúscula
  válida é normalizado para a chave minúscula (RC-12).
- [x] **CA-tarefas** — `GET /api/tarefas` autenticado continua 200; suíte existente e gate `--backend` verdes;
  nenhum teste enfraquecido.
- [x] **CA-flag** — A flag desligada responde 404 e `GET /api/modulos` anuncia `financas=false` (CA1 e CA4).

> Não há critério com valores em reais: não há campo monetário nem cálculo. Limites de dinheiro pertencem à F0-T07.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** a flag não é segredo, mas não é pública: `/api/modulos` exige Bearer, como o resto de
  `/api/**`. Desligado = 404 (RC-05). Nenhum dado pessoal na resposta; nenhum RBAC novo.
- **Dados pessoais e retenção:** nenhum dado novo, nenhum log de usuário; a resposta não usa `usuarioId`.
- **Performance:** uma leitura de propriedade em memória e nenhuma consulta ao banco; custo desprezível (RNF-02).
- **Acessibilidade:** sem tela nesta tarefa; nomes de chave em inglês técnico (`tarefas`, `financas`) seguem o
  contrato de API do projeto (rotas em português, ADR-0004).
- **Compatibilidade:** nenhuma rota existente muda; `GET /api/modulos` é aditivo, então web e app 3.3.1 ignoram.
- **Observabilidade:** nenhum log novo em caminho feliz; a flag desligada responde como rota inexistente e o
  `AutorizacaoFilter` mantém `Cache-Control: no-store` e os headers de segurança.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/modulos` | — (Bearer) | 200 `{"tarefas": true, "financas": false}` | 401 `NAO_AUTENTICADO` |
| qualquer | `/api/financas/**` com a flag desligada | — | — | 404 `NAO_ENCONTRADO` (Problem Details) |

`Content-Type` do sucesso: `application/json`. `GET /api/modulos` não recebe corpo, query nem parâmetros.

### 8.2 Exemplos

**200 — Finanças desligada (padrão)** (`GET /api/modulos` com Bearer):
```json
{
  "tarefas": true,
  "financas": false
}
```

**200 — Finanças ligada** (`MODULOS_FINANCAS_HABILITADO=true`):
```json
{
  "tarefas": true,
  "financas": true
}
```

**401 — sem sessão** (`GET /api/modulos` sem `Authorization`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-autenticado",
  "title": "Não autenticado",
  "status": 401,
  "detail": "Sessão expirada. Entre novamente.",
  "message": "Sessão expirada. Entre novamente.",
  "code": "NAO_AUTENTICADO",
  "instance": "/api/modulos"
}
```

**404 — módulo desligado** (`GET /api/financas/teste` autenticado, flag `false`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-encontrado",
  "title": "Não encontrado",
  "status": 404,
  "detail": "Recurso não encontrado.",
  "message": "Recurso não encontrado.",
  "code": "NAO_ENCONTRADO",
  "instance": "/api/financas/teste"
}
```

> O 404 acima foi verificado contra a rota de teste `FinancasTesteController` (só em `src/test`). O teste
> `ModulosApiTests.bloqueioIndistinguivelDeRotaInexistente` usa como controle `GET /api/nao-existe`, **fora** do
> prefixo guardado (`/api/financas`), provando que a referência vem do `ErrosApi` e não do próprio interceptor;
> exige mesmo `status`, `code`, `title`, `type`, `message`, `detail` e `Content-Type` exato
> (`application/problem+json`, sem charset, também fixado como literal no 404 bloqueado), variando apenas o
> `instance`. `ModulosComFlagLigadaTests` cobre a flag ligada (integração HTTP com H2).

### 8.3 Configuração

| Nome | Onde | Padrão | Efeito |
|---|---|---|---|
| `app.modulos.financas.habilitado` | propriedade Spring | `false` | Liga/desliga o módulo Finanças; ausente, vazio, espaços ou NBSP = `false`; qualquer outro valor além de `true`/`false` falha o boot (RC-11) |
| `MODULOS_FINANCAS_HABILITADO` | variável de ambiente | — | Sobrescreve a propriedade por ambiente |

## 9. Impacto por camada

- **API**
  - `config/ModuloHabilitado.java` (novo, núcleo): interface `id()` + `habilitado()` que o módulo implementa. É o
    único jeito de o núcleo anunciar um módulo sem importar `financas` (ARQUITETURA §2.2, ADR-0002).
  - `controller/ModulosController.java` (novo, núcleo): `GET /api/modulos` com Bearer; monta
    `tarefas=true` + cada `ModuloHabilitado`; normaliza e valida ids (formato, reservado, duplicado) no construtor
    e falha a inicialização (RC-12).
  - `financas/config/FeatureFlagFinancas.java` (novo): `@Component` que lê
    `app.modulos.financas.habilitado` como texto (RC-11: ausente/vazio/NBSP → `false`, inválido → falha o boot)
    uma vez e implementa `ModuloHabilitado` com `id="financas"`.
  - `financas/config/ModuloFinancasInterceptor.java` (novo): `HandlerInterceptor` que responde 404 Problem Details
    (`ProblemasApi` + `JsonMapper`, bytes UTF-8 e `Content-Type` sem charset) idêntico ao 404 do `ErrosApi`
    quando a flag está desligada.
  - `financas/config/FinancasWebConfig.java` (novo): `WebMvcConfigurer` registrando o interceptor em
    `/api/financas` e `/api/financas/**`. Interceptor (e não filtro servlet) porque roda depois do
    `AutorizacaoFilter` e só em handlers mapeados, sem disputa de ordem entre filtros.
  - `application.properties`: `app.modulos.financas.habilitado=${MODULOS_FINANCAS_HABILITADO:false}` e comentário
    apontando ADR-0002/ADR-0011. **Sem migration, entidade, repositório ou dependência nova.**
  - `src/test`: `FinancasTesteController` (rotas de teste `/api/financas` e `/api/financas/teste`),
    `ModulosApiTests`, `ModulosComFlagLigadaTests`, `ModulosControllerTests`, `FeatureFlagFinancasTests`,
    `ArquiteturaModulosTests`.
- **Web:** nenhuma mudança; o consumo de `GET /api/modulos` é a F0-T04.
- **Mobile:** nenhuma mudança; idem F0-T04.
- **Skills:** `ds-code-java` + `organiza-financas-backend` + `ds-security` + `ds-testing`.
- **Threat model:** não nesta tarefa. O risco tratado aqui (não revelar módulo desligado, não criar rota pública
  nova) entra no threat model do módulo (F0-T09).
- **ADR:** nenhuma nova. ADR-0002 (flag e `/api/modulos`), ADR-0011 (seletor depende do endpoint) e ADR-0007
  (404 em Problem Details) já decidem o necessário.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| `GET /api/modulos` com flag padrão → `tarefas:true`, `financas:false`, `application/json`, `Cache-Control: no-store` | API | integração HTTP | RF-02, CA1, RC-04/RC-10 |
| `GET /api/modulos` com a flag ligada → `financas=true` | API | integração HTTP | RF-01/02, CA2 |
| `GET /api/modulos` sem token e com token inválido → 401 `NAO_AUTENTICADO` problem+json | API | integração HTTP | RF-02, CA3, RC-03 |
| `/api/financas/**` autenticado com a flag desligada → 404 idêntico ao controle `/api/nao-existe` (fora do guard; `Content-Type` literal e comparado) | API | integração HTTP | RF-03, CA4, RC-05 |
| `/api/financas/**` sem token e com token inválido → 401 (auth antes da flag) | API | integração HTTP | RC-06 |
| `/api/financas/**` com a flag ligada → 200 do controller | API | integração HTTP | RF-04, CA5 |
| Flag ausente/vazia/NBSP não derruba o boot e vale `false`; valor inválido falha o boot com mensagem da propriedade | API | JUnit + `ApplicationContextRunner` | RF-01, CA8, RC-11 |
| `ModuloHabilitado` com id reservado em qualquer caixa, duplicado após normalização ou fora do formato falha a inicialização; id com caixa é normalizado | API | JUnit | CA9, RC-12 |
| Núcleo não importa `financas` (scan de fontes, contagem mínima) | API | JUnit | RF-05, CA6/CA7 |
| `financas.dominio` sem Spring/JPA/Jackson | API | JUnit | RF-06 |
| `GET /api/tarefas` autenticado continua 200 | API | integração HTTP | RF-07, CA-tarefas |
| Gate `--backend` e `--postgres` | repo | script | DoD |

Execução final em 2026-11-29: `bash scripts/verify-premium.sh --backend` verde — **120 testes H2**, 0
falhas/erros/skips (22 novos: 6 de contrato/flag desligada, 2 de flag ligada, 3 de arquitetura, 5 de ids do
controller e 6 da leitura da flag). O teste de arquitetura foi verificado por mutação: um `import` temporário de
`financas` em `ModulosController` reprovou o teste nomeando o arquivo e foi revertido antes do gate. As duas
rodadas de correções da revisão acrescentaram: o 404 indistinguível com controle **fora** do prefixo guardado
(`/api/nao-existe`) e `Content-Type` literal/comparado, a leitura tolerante da flag (ausente/vazio/NBSP = `false`,
inválido falha o boot), a normalização/validação de ids e o `Cache-Control: no-store`. `--postgres` **não rodou
neste ambiente**: o Colima falha ao montar o socket para o Ryuk (`operation not supported`) e a variável
`TESTCONTAINERS_RYUK_DISABLED=true` não pode ser exportada no shell do modo Desktop; os 8 testes PostgreSQL foram
ignorados pelo Testcontainers. Não há migration nem SQL nesta tarefa; o gate `--postgres` deve ser reexecutado pelo
orquestrador/CI com a variável definida (`.auto/config.sh`).

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (detalhe e alternativas em
`docs/auto/DECISOES-F0.md`):

- **D1 — Sub-tarefas:** só `F0-T03-api`. Web e Mobile não se aplicam; o consumo do endpoint fica na F0-T04.
- **D2 — Dono do endpoint:** `GET /api/modulos` no núcleo, com a interface `ModuloHabilitado` implementada pelo
  módulo; corpo `{"tarefas": true, "financas": <flag>}`. Mantém o núcleo sem import de `financas` e deixa o
  contrato extensível a módulos futuros.
- **D3 — Autenticação:** Bearer obrigatório para qualquer conta ativa, sem RBAC adicional; nenhum caminho público
  novo no `AutorizacaoFilter` (menor mudança, RC-03).
- **D4 — Padrão da flag:** `false` em todos os perfis; ligar é decisão de ambiente via
  `MODULOS_FINANCAS_HABILITADO` (RC-02).
- **D5 — Desligado = 404:** interceptor em `/api/financas/**` respondendo o mesmo 404 de rota inexistente, depois
  da autenticação (RC-05/RC-06).
- **D6 — Teste de arquitetura sem dependência nova:** leitura dos fontes com `java.nio.file`, com contagem mínima
  para não passar vazio (RC-08, CA7).
- **D8 — Leitura da flag (correção da revisão):** ausente/vazio/espaços/só NBSP → `false` (com `strip()`/`isBlank()`
  e NBSP normalizado, não `trim()`); `true`/`false` sem diferenciar caixa; qualquer outro texto falha o boot com
  mensagem citando a propriedade e a variável (RC-11).
- **D9 — Ids de módulo (correção da revisão):** `ModulosController` normaliza (`strip()` + minúsculas) e valida
  `^[a-z][a-z0-9-]*$`; id inválido, duplicado após normalização ou reservado (`tarefas`, em qualquer caixa) falha
  a inicialização; a chave exposta é a normalizada (RC-12).
- **D10 — Guard × 405/415 (adiado):** uma rota financeira mapeada com a flag desligada ainda pode responder
  405/415 em vez de 404. Não há rota real hoje; a correção (rota condicional à flag ou filtro pós-autenticação)
  fica para a F1-T01, antes da primeira rota `/api/financas/**` real. O CORS também precisa incluir
  `Idempotency-Key` antes da primeira escrita (F1-T01/F0-T07). Registrado em `docs/auto/DECISOES-F0.md` e no
  `PROGRESS.md`.
