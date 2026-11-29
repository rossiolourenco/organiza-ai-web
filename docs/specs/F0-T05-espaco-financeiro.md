# Spec F0-T05: Espaço financeiro (`espacos`/`espaco_membros`, criação automática e exclusão de conta)

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: cria a primeira migration do módulo e o
> dono dos dados financeiros, sem nenhuma tabela financeira de negócio, sem tela e sem cálculo de dinheiro.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-api` implementada e concluída em 2026-11-29
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T05 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-001 (espaço financeiro do usuário), RNF-16 (isolamento) · **Regras:** nenhuma RN de
  dinheiro se aplica (RN-100 a 103 são de escrita financeira com `Idempotency-Key`, ver §4) · **ADRs:** 0005,
  0006, 0004, 0007
- **Sub-tarefas:** `F0-T05-api` (organiza-ai-web, **concluída nesta entrega**). Web e Mobile **não se
  aplicam** nesta tarefa (coluna `—` no roadmap): o consumo do espaço ativo começa na F1-T01.
- **Depende de:** F0-T03 ✅ (feature flag e 404 de `/api/financas/**`), F0-T02 ✅ (Problem Details).

## 1. Problema e objetivo

O ADR-0005 decidiu que os dados financeiros pertencem a um **espaço** (`espaco_id`), e não ao usuário, para
que o compartilhamento familiar da Fase 4 não exija migrar todas as tabelas depois. Nada disso existe ainda:
não há tabela `espacos`, nenhum usuário tem espaço, e o fluxo de exclusão de conta (`DELETE /api/usuarios/conta`)
não sabe que dados financeiros podem existir. A F0-T06 (RLS) e a F1-T01 (primeiro CRUD financeiro) dependem
deste alicerce.

**Objetivo:** entregar (a) a migration aditiva `V006` com `espacos` e `espaco_membros` exatamente como no
`MODELO-DE-DADOS.md`, (b) a entidade/repositório/serviço que cria o **espaço pessoal no primeiro acesso ao
módulo de forma idempotente** (inclusive com requisições concorrentes), (c) um gatilho explícito e observável
para "primeiro acesso ao módulo" e (d) a cobertura do espaço no fluxo existente de exclusão de conta, sem
mudar status, corpo ou contrato dele. Sucesso observável: dois acessos simultâneos criam **um** espaço; um
segundo acesso nunca duplica; apagar a conta não deixa espaço órfão nem remove dados de terceiros; Tarefas e
Admin não mudam.

## 2. Usuários e cenários

- **Pessoa (web/app, Fase 1):** "na primeira vez que abro Finanças o sistema já me dá um espaço pronto; nunca
  vejo erro de 'espaço não encontrado' nem espaço duplicado".
- **Pessoa com dois aparelhos:** "abro Finanças no celular e no notebook ao mesmo tempo e caio no mesmo
  espaço, sem duplicar dado".
- **Dono do produto/operação:** "a V006 é aditiva e roda igual no PostgreSQL 17 e no H2 dos testes; nenhuma
  tabela de Tarefas é tocada e o deploy da API com essa versão exige a V006 aplicada antes (`ddl-auto=validate`)".
- **Titular que exclui a conta (LGPD):** "ao excluir minha conta, meu espaço pessoal e os vínculos saem
  junto; se eu era só participante de um espaço de outra pessoa, ele continua para os demais".
- **Desenvolvedor (F0-T06/F1-T01):** "o serviço já é o ponto único de criação do espaço pessoal, com teste de
  concorrência, e o núcleo continua sem importar `financas`".
- **Suporte:** "com Finanças desligada, `GET /api/financas/espaco` responde o mesmo 404 de rota inexistente e
  não cria nada no banco".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | A migration `V006__financas_base.sql` cria `espacos` e `espaco_membros` conforme `MODELO-DE-DADOS.md` (colunas, `CHECK` de `papel`, PK composta, FKs), de forma aditiva e idempotente | Must |
| RF-02 | `espacos.dono_usuario_id` é único: cada usuário tem no máximo um espaço enquanto só existir o espaço pessoal | Must |
| RF-03 | O espaço pessoal (`nome="Espaço pessoal"`, `moeda_padrao='BRL'`, `fuso='America/Sao_Paulo'`, `dia_inicio_mes=1`) é criado no primeiro acesso ao módulo, junto do vínculo `DONO` em `espaco_membros`, na mesma transação | Must |
| RF-04 | A criação é idempotente e segura sob concorrência: N chamadas simultâneas produzem exatamente um `espacos` e um `espaco_membros` e todas devolvem o mesmo `id` | Must |
| RF-05 | `GET /api/financas/espaco` (Bearer) devolve o espaço pessoal do usuário autenticado e é o gatilho de criação | Must |
| RF-06 | Com a flag `app.modulos.financas.habilitado` desligada, `GET /api/financas/espaco` responde 404 `NAO_ENCONTRADO` (guard da F0-T03) e **não** cria espaço | Must |
| RF-07 | `DELETE /api/usuarios/conta` remove os espaços em que o usuário é o único `DONO` (com os vínculos de `espaco_membros`) e o retira dos demais espaços, sem mudar status/corpo/contrato do endpoint | Must |
| RF-08 | Um usuário nunca lê nem herda o espaço de outro (isolamento no código; a RLS entra na F0-T06) | Must |
| RF-09 | O núcleo não importa `financas`: a exclusão de conta chama uma interface do núcleo implementada pelo módulo | Must |
| RF-10 | Nenhuma rota, tela ou comportamento de Tarefas, Conta ou Admin muda (exceto a remoção dos dados financeiros na exclusão da conta, que não tem efeito visível hoje) | Must |

## 4. Regras de negócio

Nenhuma RN de `REGRAS-DE-NEGOCIO.md` se aplica diretamente: não há dinheiro, saldo, parcela, fatura nem
cálculo. **RN-100 a RN-103** tratam de `Idempotency-Key` em **escritas financeiras** (lançamento,
transferência, fatura) — não há rota de escrita financeira nesta tarefa; a idempotência aqui é uma invariante
de banco (restrição única + releitura), não um contrato HTTP com chave. As regras abaixo são **regras de
contrato (RC)** desta spec, rastreadas nos nomes dos testes.

- **RC-01** `espacos.dono_usuario_id` → `usuarios(id)` com `UNIQUE`, sem `ON DELETE CASCADE`: o fluxo de
  exclusão de conta é explícito e deve tratar o espaço antes de apagar o usuário. Um cascade silencioso aqui
  apagaria, na Fase 4, o espaço compartilhado de outras pessoas. `espaco_membros` usa `ON DELETE CASCADE` nas
  duas FKs (vínculo é dado derivado do par espaço×usuário).
- **RC-02** Identificação do espaço pessoal: `espacos.dono_usuario_id` é a chave natural (único). Enquanto só
  existir o espaço pessoal, "meu espaço" = "espaço do qual sou dono". Quando a Fase 4 criar espaços
  compartilhados, a unicidade vira índice parcial (`WHERE pessoal`) numa migration própria e o
  `EspacoAtual` passa a resolver por associação — mudança de modelo prevista, não feita aqui (D22).
- **RC-03** Idempotência: leitura por `dono_usuario_id`; se não existe, inserção em transação própria
  (`REQUIRES_NEW`) com `espaco` + vínculo `DONO` atômicos. Conflito de unicidade (`uk_espacos_dono_usuario`) é
  **esperado** sob concorrência: a requisição perdedora relê e devolve o espaço vencedor. Nunca há dois espaços,
  nunca há espaço sem vínculo `DONO` e nunca um `500` por corrida normal.
- **RC-04** O vínculo criado é `papel='DONO'`; `EDITOR`/`LEITOR` só nascem na Fase 4. `espaco_id` nunca vem do
  cliente nesta tarefa: o único espaço é resolvido pelo servidor a partir do usuário autenticado (ADR-0005).
- **RC-05** Dados do espaço pessoal são fixos e não pessoais: `nome="Espaço pessoal"` (não duplica nome/e-mail
  do titular), `moeda_padrao='BRL'`, `fuso='America/Sao_Paulo'`, `dia_inicio_mes=1` (limite 1–28, ADR-0009
  decide o rateio do mês). Alteração desses campos não tem UI e fica para a Fase 1/4.
- **RC-06** Exclusão de conta — "único dono": espaço cujo `dono_usuario_id` é o titular e que **não** tem outro
  vínculo `DONO` → apagado (vínculos junto). Espaço com outro `DONO` → `dono_usuario_id` passa para o `DONO`
  mais antigo (`criado_em`, desempate por `usuario_id`) e o vínculo do titular é removido. Em todos os espaços
  restantes, o vínculo do titular (`DONO`/`EDITOR`/`LEITOR`) é removido. Hoje só o caso "único dono" é
  alcançável (só existe espaço pessoal); o outro é a regra escrita do ADR-0005 para a Fase 4 e tem teste.
- **RC-07** Sem exceção observável no fluxo de conta: `DELETE /api/usuarios/conta` continua `204` sem corpo,
  com os mesmos erros (`400` senha incorreta, `401` sessão, `409` último SUPER_ADMIN). A remoção financeira
  roda na mesma transação; falha nela desfaz a exclusão (fail closed) e responde `500` genérico.
- **RC-08** Migration aditiva, `IF NOT EXISTS`, sem DROP/renomeação, compatível com H2 modo PostgreSQL
  (`BIGSERIAL`, `CHECK`, `UNIQUE`, FK, índices) — o que for só PostgreSQL (RLS) é da F0-T06 (D21). Nenhuma
  tabela do módulo Tarefas é tocada.
- **RC-09** Nomes em português sem acento no banco e no código (ADR-0004); JSON em `camelCase` seguindo o
  contrato do projeto (`moedaPadrao`, `diaInicioMes`).
- **RC-10** Sem dependência nova, sem cache, sem job: a criação acontece na requisição do primeiro acesso.

## 5. Fora de escopo

- Políticas RLS, `ContextoEspacoRls`, usuário de banco sem `BYPASSRLS` e testes de RLS (F0-T06). A V006 **não**
  cria política; `espacos`/`espaco_membros` ficam sem RLS até lá (D21).
- Qualquer tabela financeira de negócio (`contas_financeiras`, `categorias_financeiras`, `lancamentos`, …):
  Fase 1; a cópia da V006 no Postgres é só `espacos`/`espaco_membros`.
- `EspacoAtual` com múltiplos espaços, convite/membros, papéis `EDITOR`/`LEITOR`, troca de espaço, renomear
  espaço, configurações de moeda/fuso/dia de início (Fase 4 / F1-T01).
- Exportação LGPD dos dados financeiros (F3-T07); aqui só a exclusão de conta (ADR-0005).
- Consumo do espaço pelo web/app, telas, textos e componentes (F0-T08/F1-T01).
- `Idempotency-Key` e auditoria financeira (F0-T07).

## 6. Critérios de aceite

- [x] **CA1** — Dado usuário autenticado e Finanças ligada, quando chama `GET /api/financas/espaco` pela
  primeira vez, então 200 com `{id, nome:"Espaço pessoal", moedaPadrao:"BRL", fuso:"America/Sao_Paulo",
  diaInicioMes:1}` e o banco passa a ter exatamente 1 `espacos` e 1 `espaco_membros` (`papel='DONO'`) para ele.
- [x] **CA2** — Dado que o espaço já existe, quando chama de novo (outra requisição/aparelho), então devolve o
  **mesmo** `id` e não cria linha nova.
- [x] **CA3** — Dadas 6 chamadas concorrentes do mesmo usuário (barreira + threads), quando terminam, então
  todas devolvem o mesmo `id`, `espacos` tem 1 linha e `espaco_membros` tem 1 linha; nenhuma recebe `500`.
- [x] **CA4** — Dados dois usuários, quando cada um resolve o seu espaço, então os `id` são diferentes e
  nenhum enxerga o espaço do outro (`GET` sempre usa a sessão, nunca parâmetro do cliente).
- [x] **CA5** — Dado `app.modulos.financas.habilitado=false`, quando autenticado chama
  `GET /api/financas/espaco`, então 404 `NAO_ENCONTRADO` Problem Details (mesmo corpo do guard da F0-T03) e
  nenhum espaço é criado.
- [x] **CA6** — Dado chamada sem `Authorization` (ou token inválido), quando chama a rota (com a flag ligada),
  então 401 `NAO_AUTENTICADO` e nenhum espaço é criado (autenticação antes do guard e antes do controller).
- [x] **CA7** — Dado usuário com espaço pessoal, quando `DELETE /api/usuarios/conta` com a senha correta,
  então 204, o usuário, o `espacos` e o `espaco_membros` dele somem e os de outro usuário continuam intactos.
- [x] **CA8** — Dado usuário **sem** espaço (nunca acessou Finanças), quando exclui a conta, então 204 como
  hoje (regressão do fluxo existente).
- [x] **CA9** — Dado um espaço com dois `DONO` (o titular e outra pessoa), quando o titular exclui a conta,
  então o espaço **permanece** com `dono_usuario_id` do outro `DONO`, o vínculo do titular sai e um `LEITOR`
  do mesmo espaço continua.
- [x] **CA10** — Dado PostgreSQL 17 com o runbook (`schema.sql` + V002…V006) e `ddl-auto=validate`, quando o
  contexto sobe e os testes rodam, então `espacos`/`espaco_membros` existem, `uk_espacos_dono_usuario` recusa o
  segundo espaço do mesmo dono, o `CHECK` recusa `papel` inválido, a FK de `espaco_membros` cascateia na
  exclusão do espaço e o fluxo de exclusão de conta remove o espaço pessoal.
- [x] **CA11** — Dada a migration em H2 modo PostgreSQL, quando `MigrationTests` aplica `schema.sql` + V005 +
  V006, então as tabelas existem, os dados anteriores são preservados e o `CHECK`/`UNIQUE` funcionam.
- [x] **CA12** — O teste de arquitetura continua verde: nenhum arquivo do núcleo importa
  `br.com.organizaai.backend.financas` (a exclusão de conta usa interface no núcleo).
- [x] **CA-tarefas** — `GET /api/tarefas`, `/api/categorias`, `/api/habitos`, `/api/produtividade`,
  `GET /api/modulos`, Admin e a suíte existente seguem verdes; nenhum teste enfraquecido.
- [x] **CA-flag** — Com a flag desligada a rota nova responde 404 e não cria dado (CA5).

> Não há critério com valores em reais: não há campo monetário nem cálculo. Arredondamento e parcelas pertencem
> à F0-T07/F1-T04.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (qualquer conta ativa; sem RBAC extra). O espaço vem da sessão;
  nenhum `usuarioId`/`espacoId` do cliente é aceito. Recurso de outro usuário é inalcançável por construção
  (não há rota por id). A rota nasce protegida pelo guard da flag (404 com o módulo desligado). RLS é a segunda
  camada e entra na F0-T06. **Residual:** com a flag desligada, um método diferente de `GET` na mesma rota cai no
  405 do `ErrosApi` (o guard é `HandlerInterceptor` e só roda com handler); a correção de 405/415 é a pendência
  já registrada da F0-T03 para a F1-T01.
- **Dados pessoais e retenção:** nenhum dado pessoal novo — o espaço só guarda `dono_usuario_id` (FK) e
  configurações fixas. A exclusão de conta cobre o novo dado (CA7–CA9), cumprindo o direito de eliminação.
- **Performance:** uma consulta por `dono_usuario_id` (índice único) no caminho quente; a criação acontece uma
  vez na vida do usuário. Sem N+1, sem cache, sem job.
- **Concorrência:** restrição única no banco é a autoridade; a transação de criação é curta (2 inserts) e a
  corrida normal é resolvida por releitura, sem lock global nem espera longa.
- **Compatibilidade:** nenhuma rota existente muda; a V006 é aditiva. **Deploy:** a API com esta versão exige a
  V006 aplicada antes (mesmo runbook da V002–V005); a branch 3.3.1 não contém esta mudança.
- **Observabilidade:** nenhum log novo em caminho feliz; conflito de unicidade é tratado em silêncio (é
  esperado). Erro inesperado continua no `ErrosApi` (500 genérico com `correlationId`).

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/espaco` | — (Bearer) | 200 `{"id":1,"nome":"Espaço pessoal","moedaPadrao":"BRL","fuso":"America/Sao_Paulo","diaInicioMes":1}` | 401 `NAO_AUTENTICADO`; 404 `NAO_ENCONTRADO` (flag desligada); 500 `ERRO_INTERNO` |
| DELETE | `/api/usuarios/conta` | `{"senha":"..."}` (inalterado) | 204 sem corpo (inalterado) | inalterados: 400/401/409/500 |

`Content-Type` do sucesso: `application/json`. Sem corpo, query ou parâmetro no `GET`. A rota é a única
novidade de contrato desta tarefa; é **aditiva** e nenhum cliente a consome ainda (o consumo é F1-T01).

### 8.2 Exemplos

**200 — primeiro acesso (cria o espaço) e acessos seguintes (mesmo `id`)** (`GET /api/financas/espaco`):
```json
{
  "id": 42,
  "nome": "Espaço pessoal",
  "moedaPadrao": "BRL",
  "fuso": "America/Sao_Paulo",
  "diaInicioMes": 1
}
```

**401 — sem sessão** (sem `Authorization`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-autenticado",
  "title": "Não autenticado",
  "status": 401,
  "detail": "Sessão expirada. Entre novamente.",
  "message": "Sessão expirada. Entre novamente.",
  "code": "NAO_AUTENTICADO",
  "instance": "/api/financas/espaco"
}
```

**404 — Finanças desligada** (`app.modulos.financas.habilitado=false`, resposta do `ModuloFinancasInterceptor`
da F0-T03; idêntica ao 404 de rota inexistente):
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-encontrado",
  "title": "Não encontrado",
  "status": 404,
  "detail": "Recurso não encontrado.",
  "message": "Recurso não encontrado.",
  "code": "NAO_ENCONTRADO",
  "instance": "/api/financas/espaco"
}
```

**204 — exclusão de conta** (`DELETE /api/usuarios/conta`, corpo e status inalterados; agora também remove o
espaço pessoal):
```http
DELETE /api/usuarios/conta
Authorization: Bearer <token>
Content-Type: application/json

{"senha":"Senha-atual-2026"}

HTTP/1.1 204 No Content
```

## 9. Impacto por camada

- **API**
  - `database/migrations/V006__financas_base.sql` (novo): `espacos` (`id`, `nome`, `dono_usuario_id` FK +
    `UNIQUE`, `moeda_padrao CHAR(3)`, `fuso`, `dia_inicio_mes SMALLINT CHECK 1–28`, `criado_em`) e
    `espaco_membros` (`espaco_id` + `usuario_id` FKs `ON DELETE CASCADE`, `papel VARCHAR(10) CHECK
    IN ('DONO','EDITOR','LEITOR')`, `criado_em`, PK `(espaco_id, usuario_id)`) + índices do modelo. **Sem
    política RLS** (D21). Aditiva, `IF NOT EXISTS`.
  - `database/migrations/README.md` (alterado): ordem de aplicação passa a incluir a V006 e a descrição da
    tarefa, com o aviso de que a RLS chega na F0-T06.
  - `backend/.../financas/model/Espaco.java`, `MembroEspaco.java`, `PapelEspaco.java` (novos): entidades JPA do
    módulo. `donoUsuarioId`/`espacoId`/`usuarioId` como `Long` (padrão de `Planejamento`, sem `@ManyToOne`);
    `@IdClass(MembroEspacoId)` para a PK composta.
  - `backend/.../financas/repository/EspacoRepository.java`, `MembroEspacoRepository.java` (novos): consultas
    por `donoUsuarioId` e por `usuarioId`; exclusões em massa com `@Modifying` (sem `findAll` sem filtro).
  - `backend/.../financas/service/EspacoPessoalService.java` (novo): `garantirPessoal(usuarioId)` —
    idempotente, relê em conflito de unicidade.
  - `backend/.../financas/service/CriacaoEspacoPessoal.java` (novo): `@Transactional(REQUIRES_NEW)` com os dois
    inserts atômicos (`espaco` + vínculo `DONO`).
  - `backend/.../financas/service/ExclusaoContaFinancas.java` (novo): implementa
    `config/ExclusaoContaModulo` do núcleo (RC-06).
  - `backend/.../financas/controller/EspacoFinanceiroController.java` + `financas/dto/EspacoResponse.java`
    (novos): `GET /api/financas/espaco`, DTO na borda, sem entidade serializada.
  - `backend/.../config/ExclusaoContaModulo.java` (novo, núcleo): interface `void excluirDadosDoUsuario(Long
    usuarioId)`, mesmo padrão de `ModuloHabilitado` (núcleo enumera sem importar `financas`).
  - `backend/.../service/ContaService.java` (alterado): recebe `List<ExclusaoContaModulo>` e executa os hooks
    na mesma transação, antes de `usuarios.delete`; status, corpo e erros do endpoint não mudam.
  - `application.properties`: **nada muda** (a flag já existe).
  - `src/test`: `EspacoFinanceiroApiTests`, `EspacoFinanceiroFlagDesligadaTests`, `EspacoPessoalServiceTests`,
    `ExclusaoContaEspacoTests`, `MigrationTests` (V006) e `PostgresIntegrationTests` (V006 no initdb + testes).
- **Web:** nenhuma mudança (coluna `—`); o consumo é F1-T01.
- **Mobile:** nenhuma mudança (coluna `—`).
- **Skills:** `ds-database` + `ds-code-java` + `organiza-financas-backend` + `ds-security` + `ds-privacy` +
  `ds-testing`.
- **Threat model:** não nesta tarefa (F0-T09). Os riscos tratados aqui: criação duplicada por concorrência
  (restrição única), espaço de outro usuário (resolução pela sessão) e dado órfão na exclusão de conta.
- **ADR:** nenhuma nova. ADR-0005 decide o espaço e a exclusão; ADR-0006 a RLS (F0-T06); ADR-0007 os erros. A
  única decisão que a Fase 4 revisa (unicidade de `dono_usuario_id`) está registrada em D22.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| `GET /api/financas/espaco` cria 1 espaço + 1 vínculo `DONO` e devolve os campos fixos | API | integração HTTP (H2) | RF-03/05, CA1, RC-04/RC-05 |
| Segunda chamada devolve o mesmo `id` e não duplica linhas | API | integração HTTP (H2) | RF-04, CA2, RC-03 |
| 6 chamadas concorrentes → 1 espaço, 1 vínculo, mesmo `id`, sem 500 | Serviço | JUnit + threads | RF-04, CA3, RC-03 |
| Dois usuários → dois espaços distintos; cada um só vê o próprio | API | integração HTTP (H2) | RF-05/08, CA4, RC-04 |
| Flag desligada → 404 `NAO_ENCONTRADO` e nada criado | API | integração HTTP (H2) | RF-06, CA5, CA-flag |
| Sem token → 401 e nada criado | API | integração HTTP (H2) | RF-05, CA6 |
| Exclusão de conta com espaço pessoal → 204, usuário/espaço/vínculo removidos, outro usuário intacto | API | integração HTTP (H2) | RF-07, CA7, RC-06/RC-07 |
| Exclusão de conta sem espaço → 204 (regressão) | API | integração HTTP (H2) | RF-07, CA8 |
| Espaço com dois `DONO`: titular sai, espaço fica com o outro dono, `LEITOR` permanece | Serviço/API | JUnit + H2 | RF-07, CA9, RC-06 |
| V006 em H2: tabelas, `UNIQUE`, `CHECK` e dados anteriores preservados | repo | JUnit JDBC | RF-01/02, CA11, RC-08 |
| V006 no PostgreSQL real: `validate`, `UNIQUE`, `CHECK`, cascade e exclusão de conta | repo | Testcontainers | RF-01/02/07, CA10, RC-01/RC-08 |
| Núcleo não importa `financas` | API | JUnit | RF-09, CA12 |
| Suíte existente (Tarefas, Admin, Conta, Módulos) verde | API | suíte existente | RF-10, CA-tarefas |
| Gate `--backend` e `--postgres` | repo | script | DoD |

Execução em 2026-11-29: `bash scripts/verify-premium.sh --backend` **verde** — **144 testes H2**, 0
falhas/erros/skips (6 de `EspacoFinanceiroApiTests`, 3 de `EspacoFinanceiroFlagDesligadaTests` — inclui a
exclusão de conta com a flag desligada —, 6 de `EspacoPessoalServiceTests` — inclui conflito real determinístico
e violação de FK relançada —, 5 de `EspacoPessoalClassificacaoTests`, 2 de `EspacoMapeamentoTests` (mapeamento e
DDL da V006), 2 de `ExclusaoContaEspacoTests`, além do `MigrationTests` com a V006). O teste de concorrência (6
threads) roda no H2 com a mesma restrição única do PostgreSQL; o de mapeamento (`EspacoMapeamentoTests`) foi
validado por mutação (sem `@JdbcTypeCode`, acusa `expected 1 but was 12`) e lê a V006 para garantir que os dois
lados declaram os mesmos tipos;
o teste de arquitetura (`ArquiteturaModulosTests`) continua verde com o hook `ExclusaoContaModulo` no núcleo.

`bash scripts/verify-premium.sh --postgres` **falhou no ambiente** (não no código): o container `ryuk` não sobe
(`mkdir /Users/.../docker.sock: operation not supported`) e os **11 testes de `PostgresIntegrationTests` foram
ignorados** pelo Testcontainers; o gate reprova exatamente por isso ("teste PostgreSQL foi ignorado (Docker
indisponível?)"). O `initdb` do teste já inclui a V006 e os testes novos (tabelas/constraints, idempotência,
exclusão de conta e espaço compartilhado) **não puderam ser executados** aqui — precisam rodar no CI/na máquina
com Docker (`.auto/config.sh`). Nenhuma evidência de `ddl-auto=validate` com a V006 foi obtida neste ambiente.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções e motivo) em
`docs/auto/DECISOES-F0.md` (seção F0-T05-api, D21–D30):

- **D21 — Escopo e RLS:** só `-api`; `espacos`/`espaco_membros` nascem sem política e a RLS fica com a F0-T06,
  dona de RLS, do `ContextoEspacoRls` e do usuário de banco (exceção explícita ao "política na mesma migration"
  da ARQUITETURA §3, decidida pelo orquestrador e registrada).
- **D22 — Identificação do espaço pessoal:** `dono_usuario_id` com `UNIQUE` (um espaço por dono enquanto só
  existe o pessoal); a Fase 4 troca por índice parcial quando houver espaço compartilhado.
- **D23 — Gatilho da criação automática:** `GET /api/financas/espaco` (Bearer, sob o guard da flag), em vez de
  criar em login/cadastro — cumpre "primeiro acesso ao módulo" do ADR-0005, não pesa o login de quem não usa
  Finanças e dá à F1-T01 o resolutor do espaço ativo.
- **D24 — Idempotência:** restrição única + transação `REQUIRES_NEW` + releitura no conflito (portável em H2 e
  PostgreSQL; sem `ON CONFLICT` específico de PostgreSQL e sem lock global).
- **D25 — Exclusão de conta:** interface `ExclusaoContaModulo` no núcleo (padrão de `ModuloHabilitado`), hooks
  na mesma transação antes de apagar o usuário; dono único apaga o espaço, dono com outro `DONO` transfere a
  posse. `dono_usuario_id` sem cascade (falha alto em vez de apagar dado de terceiros).
- **D26 — Dados fixos do espaço pessoal:** `"Espaço pessoal"`, `BRL`, `America/Sao_Paulo`, dia 1; sem dado
  pessoal duplicado e sem tela de configuração nesta tarefa.
- **D27 — Tipos no Java (substituído por D28 na revisão):** primeira tentativa com `columnDefinition`.
- **D28 — Tipos JDBC com `@JdbcTypeCode` (correção da revisão):** `moedaPadrao` com
  `@JdbcTypeCode(SqlTypes.CHAR)` e `diaInicioMes` como `Short` com `@JdbcTypeCode(SqlTypes.SMALLINT)`, sem
  `columnDefinition`; `EspacoResponse.diaInicioMes` continua `int`. `EspacoMapeamentoTests` assere os tipos JDBC
  esperados (`CHAR`, `SMALLINT`, `TIMESTAMP_WITH_TIMEZONE`, `BIGINT`) e falha se alguém voltar a `VARCHAR`.
- **D29 — Conflito real, classificação e retry (correção da revisão):** só `uk_espacos_dono_usuario`/SQLState
  23505 é tratado como corrida (FK/CHECK/PK relançados); releitura com 3 tentativas e `Thread.onSpinWait()`; teste
  determinístico do conflito via `@MockitoSpyBean` com transação própria da vencedora.
- **D30 — README, V005 e índice (correção da revisão):** README passa a registrar a validação em PostgreSQL 17
  como **pendente** (pré-requisito do release), a ordem inclui a V005 e a V006 renumeradas, e o
  `idx_espacos_dono_usuario` redundante saiu da V006.
