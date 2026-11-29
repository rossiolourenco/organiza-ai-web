# Spec F0-T09: Threat model do módulo Finanças (API, Web e Mobile)

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de documentação de segurança da Fase 0: produz o threat model STRIDE
> do módulo a partir do que foi entregue nas F0-T03 a F0-T08. **Nenhum código de produção, migration, dependência
> ou mudança de contrato**; o artefato é `docs/financas/THREAT-MODEL.md`.

- **Status:** Aprovada (modo autônomo, 2026-11-29)
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T09 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-14 (segurança), RNF-15 (LGPD), RNF-16 (isolamento) · **Regras:** RN-100 a RN-103 (rastreadas
  no documento) · **ADRs:** 0002, 0003, 0005, 0006, 0007, 0008, 0009, 0011
- **Sub-tarefas:** `F0-T09-api` + `F0-T09-web` (**esta entrega**, um único documento que cobre API e os dois
  clientes) · `F0-T09-mobile` (**pendente**, revisão/assinatura da seção Mobile no repositório `organiza-ai`).
- **Depende de:** F0-T02 ✅ (Problem Details), F0-T03 ✅ (flag e `/api/modulos`), F0-T04-web ✅ (seletor), F0-T05 ✅
  (espaço/V006), F0-T06 ✅ (RLS/V007/roles), F0-T07 ✅ (dinheiro/trilha/idempotência/V008), F0-T08-web ✅ (clientes).

## 1. Problema e objetivo

A Fase 0 fechou as fundações do módulo Finanças (isolamento, RLS, role de runtime, idempotência, trilha append-only,
flag e clientes), mas o risco está espalhado entre specs, ADRs e `PROGRESS.md`, sem um documento único que responda
"quais ameaças existem, o que as mitiga, o que foi aceito e o que falta". O `dev-standards` exige threat model em
feature que toca dinheiro, dados pessoais, autenticação e permissões, e a `SEGURANCA-LGPD.md` já aponta para
`docs/financas/THREAT-MODEL.md` (F0-T09). Sem ele, a Fase 1 começa a criar rotas de escrita sem um mapa de ameaças
e sem saber quais testes de segurança são pré-requisito.

**Objetivo:** entregar o threat model STRIDE do módulo, **rastreável ao código desta fase**, com: fluxo de dados,
ativos, tabela S/T/R/I/D/E (ameaça, mitigação e status), riscos aceitos com "revisar em", itens que dependem de
decisão do dono, seções Web e Mobile, e a lista de testes de segurança existentes (com o nome da classe) e
faltantes (com a fase dona). Sucesso observável: cada mitigação da tabela aponta um teste existente ou uma fase; o
documento cobre isolamento/RLS, contexto, roles, idempotência, trilha/PII, retenção, token no `localStorage`, flag,
405/415, backup, erro sem detalhe, exportação e integrações futuras.

## 2. Usuários e cenários

- **Pessoa:** "meus dados financeiros não aparecem para outra conta, nem por um filtro esquecido".
- **Dono do produto/segurança:** "vejo num só lugar o que está mitigado, o que aceitei e o que falta antes da 4.0".
- **Desenvolvedor (F1-T01):** "sei quais testes de segurança preciso escrever junto da primeira rota de escrita".
- **Auditor/revisor:** "consigo rastrear cada ameaça a uma classe de teste, a uma fase ou a um risco aceito".
- **Time do app (`organiza-ai`):** "sei o que validar no cliente e o que a parte `-mobile` precisa assinar".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | Existe `docs/financas/THREAT-MODEL.md` seguindo o template STRIDE (`dev-standards/04-security/threat-model-template.md`), com data, escopo e fora de escopo | Must |
| RF-02 | O documento descreve o fluxo de dados da escrita, da leitura, do boot, da exclusão de conta e do backup, com as fronteiras de confiança | Must |
| RF-03 | Lista os ativos (dados financeiros, espaço, sessão, trilha, chaves de idempotência, segredos/roles, backup, disponibilidade, flag) | Must |
| RF-04 | A tabela STRIDE tem, por categoria, ameaça + mitigação + status; cada status é `Mitigado`, `Mitigado (PG/CI)`, `Parcial (fase)`, `Planejado (fase)`, `Futuro (fase)` ou `Aceito (R#)` | Must |
| RF-05 | Cobre, no mínimo: isolamento por `espaco_id` + RLS (`V007`), bootstrap do espaço, contexto definido no servidor (`ContextoEspacoRls`), role `organiza_ai_app` sem dono/`BYPASSRLS` e verificação de startup, `Idempotency-Key` (hash por operação, replay, 422, corrida), `auditoria_financeira` append-only, PII da trilha (IP/UA), retenção/expurgo, `localStorage` do token, flag (404 de módulo desligado), 405/415 ainda revelando rota, backup com `BYPASSRLS` e erro sem detalhe interno | Must |
| RF-06 | Registra as ameaças de fase futura: exportação/importação (F3), retenção/LGPD (F3-T07), compartilhamento (F4), IA (F4-T02) e Open Finance (F4-T05) | Must |
| RF-07 | Tem seção "Riscos aceitos" com motivo e "revisar em" (no mínimo: token em `localStorage`, retenção da auditoria adiada para F3-T07, backup com `BYPASSRLS`, ausência de TLS app↔banco em loopback, 405/415 e rate limit) | Must |
| RF-08 | Tem seção "Itens que dependem de decisão do dono", separando o que exige mudança de núcleo/arquitetura/infra de custo | Must |
| RF-09 | Tem seção **Web** com as ameaças do cliente Angular e a referência aos testes existentes | Must |
| RF-10 | Tem seção **Mobile** com as ameaças do app (armazenamento local, SecureStore, deep links, offline, câmera/anexos futuros), marcada como **pendente de revisão/assinatura** no repositório `organiza-ai` | Must |
| RF-11 | Lista os testes de segurança **existentes** que provam cada mitigação, por nome de classe, e os **faltantes** com a fase dona | Must |
| RF-12 | O documento é a fonte de verdade citada por `SEGURANCA-LGPD.md` e pela spec; não edita `dev-standards/` | Must |
| RF-13 | Nenhum contrato de API, migration ou dependência é alterado; a correção M2 ajusta apenas o limite interno de IP em `RequisicaoInfo` e a M5 adiciona teste, sem tocar Tarefas/Admin | Must |

## 4. Regras de negócio e de contrato

Nenhuma RN de dinheiro é implementada: o documento **descreve** o que já foi decidido. As regras abaixo são de
contrato do documento (RC) e aparecem nos critérios de aceite.

- **RC-01** O arquivo é `docs/financas/THREAT-MODEL.md` (e não `docs/security/threat-model-<feature>.md` do
  template): `SEGURANCA-LGPD.md` já o referencia e a documentação do módulo vive em `docs/financas/` (D74).
- **RC-02** `F0-T09-api` e `F0-T09-web` entregam **um** documento; o roadmap marca a tarefa como 🟨 até a
  `F0-T09-mobile` revisar/assinar a seção Mobile (D73).
- **RC-03** Toda ameaça da tabela tem mitigação com teste existente, fase dona ou risco aceito com "revisar em";
  ameaça sem um dos três não entra no documento.
- **RC-04** "Mitigado" só para o que roda no gate local; o que depende de PostgreSQL/Testcontainers é
  "Mitigado (PG/CI)" e o release exige `--postgres` verde.
- **RC-05** A seção Mobile não afirma controle implementado: o app ainda não tem Finanças; os itens são requisitos
  de ameaça com status `Planejado`/`Futuro` (D79).
- **RC-06** Riscos aceitos e decisões do dono não são resolvidos nesta tarefa; ficam com motivo e fase de revisão.
- **RC-07** Nenhum segredo, senha, IP real ou dado pessoal de pessoa real no documento; exemplos usam `<segredo>`.
- **RC-08** O documento segue nomes reais do código (`ContextoEspacoRls`, `VerificacaoUsuarioRls`,
  `organiza_ai_app`, `chaves_idempotencia`, `auditoria_financeira`, `PostgresRlsIsolationTests` etc.).

## 5. Fora de escopo

- Corrigir riscos: rate limit, 405/415 do guard, TLS app↔banco, retenção, token em cookie, CSP da SPA, expurgo de
  chaves — cada um tem fase/risco e depende de decisão (seção 6 do documento).
- Código, testes novos de aplicação, migration, dependência ou mudança de contrato.
- Revisar Tarefas/Admin além de registrar riscos pré-existentes do núcleo.
- Implementar a parte Mobile no repositório `organiza-ai` (somente requisitos e pendência).
- RIPD formal ou política de privacidade (F3-T07/documento próprio).
- Rodar `--postgres` neste ambiente (Ryuk/Colima); a evidência continua pendente no CI.

## 6. Critérios de aceite

- [x] **CA1** — `docs/financas/THREAT-MODEL.md` existe, tem data/escopo/fora de escopo e segue as seções do
  template STRIDE.
- [x] **CA2** — O fluxo de dados cobre escrita, leitura, boot (verificação de RLS), exclusão de conta e backup, com
  as fronteiras de confiança.
- [x] **CA3** — A tabela STRIDE tem as seis categorias e cobre os itens do RF-05 (isolamento/RLS, contexto, roles,
  idempotência, trilha/PII, retenção, token local, flag, 405/415, backup, erro sem detalhe).
- [x] **CA4** — Exportação/importação, retenção, compartilhamento, IA e Open Finance aparecem como ameaças de fase
  futura com a fase dona.
- [x] **CA5** — A seção de riscos aceitos tem, no mínimo, R1 (token em `localStorage`), R2 (retenção da auditoria),
  R3 (backup com `BYPASSRLS`), R6 (rate limit), R7 (405/415) e R15 (sem TLS app↔banco em loopback), cada um com
  "revisar em".
- [x] **CA6** — A seção "depende de decisão do dono" separa autenticação do web, retenção/PII, rate limit,
  TLS/backup, CSP, IA/Open Finance, janela de deploy e escopo da `Idempotency-Key`.
- [x] **CA7** — A seção Web cita `ModulosService`/`financasGuard`/`traduzirErroApi`/`localStorage` e os specs
  (`modulos.service.spec.ts`, `financas.guard.spec.ts`, `problema-api.spec.ts`, `app-shell.component.spec.ts`).
- [x] **CA8** — A seção Mobile cobre armazenamento local, SecureStore, deep links, offline/retry, câmera/anexos e
  notificações futuras, e está explicitamente marcada como pendente de assinatura em `organiza-ai`.
- [x] **CA9** — A seção 9 lista os testes existentes por classe (`PostgresRlsIsolationTests`,
  `PostgresIntegrationTests`, `IdempotenciaFinanceiraApiTests`, `EspacoMapeamentoTests`, `ArquiteturaModulosTests`,
  `VerificacaoUsuarioRls`/`ConfiguracaoRlsTests`, `IdempotenciaBaseTests`, `RlsMigrationTests`, specs do web) e os
  faltantes com fase.
- [x] **CA10** — `docs/auto/DECISOES-F0.md` registra D73–D80 e o `PROGRESS.md`/roadmap refletem 🟨 até a parte
  mobile.
- [x] **CA11** — `git diff` não toca `AGENTS.md`, `opencode.jsonc`, `.opencode/`, `.github/`, `dev-standards/`,
  scripts de gate, `.env`, Tarefas/Admin ou migrations; as correções da auditoria alteram só
  `backend/.../security/RequisicaoInfo.java` (limite de IP) e dois testes, além da documentação.
- [x] **CA-tarefas** — Nenhuma rota, tela ou teste de Tarefas/Admin é tocado; gate completo verde.
- [x] **CA-flag** — A documentação mantém o comportamento da flag (404 de módulo desligado, 401 antes da flag) e
  registra a lacuna de 405/415 para a F1-T01.

## 7. Requisitos não-funcionais

- **Segurança:** o documento não revela segredo; nomes de role aparecem sem senha; exemplos de dump/backup remetem
  ao runbook.
- **LGPD:** PII da trilha (IP/UA) e retenção ficam explícitas, com fase e decisão do dono; nenhum dado real.
- **Manutenção:** regra de atualização na seção 10 (tabela nova, rota de escrita, job, exportação, compartilhamento,
  IA/Open Finance, mudança de autenticação).
- **Compatibilidade:** nenhum contrato de API, código ou teste muda; Tarefas sem regressão.
- **Rastreabilidade:** cada linha da tabela STRIDE referencia artefato/teste/fase; `--postgres` pendente é dito no
  cabeçalho e na seção 9.
- **Idioma:** pt-BR; nomes de código e tabela em português sem acento (ADR-0004).

## 8. Contrato

**Nenhuma mudança de contrato de API.** O artefato é documental:

| Elemento | Diferença |
|---|---|
| `docs/financas/THREAT-MODEL.md` | novo — threat model STRIDE do módulo |
| `docs/specs/F0-T09-threat-model.md` | novo — esta spec |
| `docs/auto/DECISOES-F0.md` | D73–D80 e D81–D85 (correções da auditoria) |
| `backend/.../security/RequisicaoInfo.java` | limite do IP da trilha de 64 para 45 (correção M2) |
| `backend/src/test/.../RequisicaoInfoTests.java` | teste do IP ≤ 45 (correção M2) |
| `backend/src/test/.../RlsCoberturaMigracoesTests.java` | guarda estática de RLS por tabela (correção M5) |
| `docs/PROGRESS.md`, `docs/financas/ROADMAP-4.0.md` | status 🟨 e pendências |

## 9. Impacto por camada

- **API:** nenhuma mudança de contrato; a correção M2 ajusta o limite interno do IP em `RequisicaoInfo` (64 → 45,
  igual a `auditoria_financeira.ip`) e a M5 adiciona `RlsCoberturaMigracoesTests`. O documento referencia
  `AutorizacaoFilter`, `ContextoEspacoRls`, `VerificacaoUsuarioRls`, `IdempotenciaFinanceira`, `JsonFinanceiro`,
  `TransacoesIdempotencia`, `V006`–`V008` e as classes de teste existentes.
- **Web:** nenhuma mudança de código; a seção Web descreve o estado atual (`ModulosService`, `financasGuard`,
  `traduzirErroApi`, `authInterceptor`, `SessionService`) e o que falta na F1.
- **Mobile:** nenhuma mudança neste repositório; a seção Mobile é requisito para a `F0-T09-mobile` no `organiza-ai`.
- **Banco:** nenhuma migration; o documento descreve V006–V008 e os roles.
- **Skills:** `ds-security`, `ds-privacy`, `ds-docs` + `organiza-financas-backend`/`organiza-financas-dominio`/
  `organiza-financas-web` quando aplicável.
- **ADR:** nenhuma nova (documentação; não introduz dependência/serviço/infra). As ADRs existentes são citadas.
- **Threat model:** esta tarefa **é** o threat model; a atualização futura segue a seção 10 dele.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Documento presente, seções STRIDE completas e data/escopo | documentação | revisão + `git diff` | RF-01/02/03/04, CA1/CA2 |
| Cobertura dos controles da fase (RLS, contexto, roles, idempotência, trilha/PII, retenção, token, flag, 405/415, backup, erro) | documentação | revisão | RF-05, CA3 |
| Ameaças futuras com fase dona | documentação | revisão | RF-06, CA4 |
| Riscos aceitos com motivo e "revisar em"; decisões do dono | documentação | revisão | RF-07/08, CA5/CA6 |
| Seções Web e Mobile; Mobile marcada como pendente | documentação | revisão | RF-09/10, CA7/CA8 |
| Testes existentes por classe e faltantes com fase | documentação | revisão | RF-11, CA9 |
| IP do XFF limitado a 45 (coluna `VARCHAR(45)`) | API | JUnit (`RequisicaoInfoTests`) | M2/CA3 |
| Toda tabela com `espaco_id` tem RLS/FORCE/política e está na lista de startup | API/repo | JUnit estático (`RlsCoberturaMigracoesTests`) | M5/CA3 |
| Nenhum contrato/gate/migration alterado | repo | `git diff --stat` + gate | RF-13, CA11 |
| Gate do backend | repo | script | DoD |

Na entrega original não havia teste automatizado novo. As correções da auditoria (M2/M5) adicionam 5 testes:
`RequisicaoInfoTests.ipComXForwardedForLongoEhLimitadoA45Caracteres` e os 4 de `RlsCoberturaMigracoesTests`.

### Resultado real da execução (2026-11-29)

- `bash scripts/verify-premium.sh`: **verde** (entrega original) — versões consistentes (`3.3.1-rc.2`),
  `dev-standards` na tag, paridade 3.3.1, TypeScript, build Angular, **145 testes Karma/Jasmine verdes**, backend
  **204 testes H2** (0 falhas/erros) e package. `git diff --check` sem achado.
- Correções da auditoria: `bash scripts/verify-premium.sh --backend` → **209 testes H2**, 0 falhas/erros/skips
  (204 + 1 de `RequisicaoInfoTests` + 4 de `RlsCoberturaMigracoesTests`).
- `PostgresIntegrationTests` (25) e `PostgresRlsIsolationTests` (7) ficam **`Skipped`** neste ambiente
  (Ryuk/Colima); o gate `--postgres` continua pendente no CI/Docker (o `--backend` exclui a classe por desenho).

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões em `docs/auto/DECISOES-F0.md`:

- **D73 — Um documento, duas partes entregues:** `F0-T09-api` e `F0-T09-web` juntas; `-mobile` pendente no
  `organiza-ai`, tarefa 🟨.
- **D74 — Local e nome do arquivo:** `docs/financas/THREAT-MODEL.md`, seguindo o ponteiro da `SEGURANCA-LGPD.md`.
- **D75 — Vocabulário de status e regra "sem ameaça órfã".**
- **D76 — Riscos aceitos e seus gatilhos de revisão.**
- **D77 — Itens que ficam para decisão do dono.**
- **D78 — Sem ADR e sem código.**
- **D79 — Seção Mobile como requisito a assinar no app.**
- **D80 — Riscos pré-existentes do núcleo entram como aceitos, sem correção nesta tarefa.**
- **D81–D85 — Correções da auditoria:** T1 rebaixada e decisão da cascata da trilha (R2/F1/F4); IP da trilha em 45
  com teste; severidade/"aberto no 4.0" e mínimos antecipados; guarda `RlsCoberturaMigracoesTests`; precisão do
  threat model (B1–B12, incluindo supply chain e lost update).
