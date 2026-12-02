# Roadmap — Organiza Aí 4.0 (módulo Finanças)

Status: ⬜ a fazer · 🟨 em andamento · ✅ pronto · ⏸️ bloqueado
Colunas **API / Web / Mobile**: onde a tarefa tem trabalho (● sim · — não). Uma tarefa com trabalho em mais de um repositório é feita em **sub-tarefas por repositório** (ex.: `F1-T03-api`, `F1-T03-web`, `F1-T03-mobile`), sempre nessa ordem: API primeiro, depois os clientes.
Cada tarefa tem spec em `organiza-ai-web/docs/specs/<ID>-<nome>.md` (`/spec <ID>`), branch `feature/<ID>-<parte>` e estado em `docs/PROGRESS.md` de cada repositório.

**Pré-requisito:** Organiza Aí **3.3.1 publicado** (web, API e lojas) antes do **primeiro deploy da 4.0**. O 3.3.1 sai da branch `release/3.3.1`, que não recebe as mudanças da Fase 0; a `main` pode avançar para a 4.0.

## Fase 0 — Adequação e fundação
| ID | Tarefa | API | Web | Mobile | Status |
|---|---|---|---|---|---|
| F0-T01 | Migrar o dev-standards v1 → v2.0.0 como submódulo nos dois repositórios; `opencode.jsonc`, skills, agentes, comandos, `PROGRESS.md`; ajustar `verify-premium.sh` e CI (ADR-0010) | ● | ● | ● | ✅ |
| F0-T02 | `ErrosApi` em Problem Details compatível (`message` mantido, `code` por status) + testes de contrato dos clientes atuais no backend (ADR-0007) | ● | — | — | ✅ |
| F0-T03 | Feature flag `app.modulos.financas.habilitado` + `GET /api/modulos` + teste de arquitetura (núcleo não importa `financas`) | ● | — | — | ✅ |
| F0-T04 | Seletor de módulo "Tarefas \| Finanças" com Finanças vazio, escondido quando a flag está desligada (ADR-0011) | — | ● | ● | ✅ |
| F0-T05 | Espaço financeiro: V006 (`espacos`, `espaco_membros`), criação automática idempotente, exclusão de conta cobre o espaço (ADR-0005) | ● | — | — | ✅ |
| F0-T06 | RLS: usuário de banco sem bypass, `ContextoEspacoRls`, políticas, testes com Testcontainers; guia de deploy atualizado (ADR-0006) | ● | — | — | ✅ |
| F0-T07 | Base financeira: `Dinheiro`, arredondamento, subclasses de `ErroDominio`, `auditoria_financeira`, idempotência (`Idempotency-Key`), `@Version` (ADR-0003, 0008, 0009; RN-100 a 103) | ● | — | — | ✅ |
| F0-T08 | Componentes de dinheiro e data nos clientes (campo de valor em centavos, formatação pt-BR, leitura de Problem Details) | — | ● | ● | ✅ |
| F0-T09 | Threat model do módulo Finanças (`dev-standards/04-security/threat-model-template.md`) | ● | ● | ● | ✅ |

> **F0-T01:** concluída em 2026-11-28 — PR #15 (web/API) e PR #10 (mobile, `organiza-ai`).
>
> **F0-T02:** concluída em 2026-11-28 — 98 testes H2 + 8 PostgreSQL; BUG-01, ressalvas da revisão e bypass do `AutorizacaoFilter` resolvidos. **Pendências de entrega:** hotfix de segurança no 3.3.1 antes da publicação; CA-compat manual; deploy da API após o 3.3.1.
>
> **F0-T03:** concluída em 2026-11-29 (modo autônomo) — flag `app.modulos.financas.habilitado` (padrão `false`),
> `GET /api/modulos` autenticado, 404 de `/api/financas` indistinguível do de rota inexistente com a flag
> desligada e testes de arquitetura (núcleo × `financas`, domínio puro); **118 testes H2 verdes**. Correções da
> revisão aplicadas (Content-Type idêntico com controle fora do guard, flag ausente/vazia/NBSP = `false`, ids
> normalizados, `no-store`); **120 testes H2 verdes**; `--postgres` pendente de ambiente (Colima/Ryuk); sem
> migration.
>
> **F0-T04:** `-web` concluída em 2026-11-29 (modo autônomo) — leitura única de `GET /api/modulos`, seletor
> "Tarefas | Finanças" no topo da sidebar só com a flag ligada, rota lazy `/financas` com casca honesta,
> redirecionamento para `/home` com a flag desligada e preferência local do último módulo por aparelho;
> **73 testes frontend verdes** no gate `--frontend`. Correções da revisão: timeout de 5 s, limpeza do estado ao
> sair da sessão com token de geração, sem deslocamento de layout com a flag desligada, preferência no "Voltar",
> item Finanças na navegação inferior com a flag ligada e stubs reativos/colapso acessível nos testes.
> `-mobile` concluída em 2026-11-29 (modo autônomo, `organiza-ai`) — `ModuloProvider` lê `GET /api/modulos` uma vez
> por sessão com falha fechada (e encerra a sessão no 401), seletor "Tarefas | Finanças" no cabeçalho do Início só
> com a flag ligada, `app/(main)/financas/` com abas próprias (Resumo, Lançamentos, +, Planejar, Perfil
> reaproveitando a tela existente) e casca honesta sem dados, guard voltando para Tarefas com a flag desligada e
> preferência local `organiza-modulo-ativo` por aparelho; **85 testes Jest verdes** e gate `npm run verify` full
> (typecheck, lint, export Web/iOS/Android). Correções da revisão/auditoria: leitura única por sessão também após
> `updateProfile`, corrida da preferência × escolha do usuário, estado selecionado derivado da rota, rótulo
> acessível do seletor (alvo 48 px), tela de carga neutra (não revela o módulo) e 401 encerrando a sessão.
>
> **F0-T05:** concluída em 2026-11-29 (modo autônomo) — `V006__financas_base.sql` (`espacos` com
> `dono_usuario_id` único e `espaco_membros` com PK composta, **sem RLS** — a F0-T06 é a dona), criação
> automática do espaço pessoal em `GET /api/financas/espaco` (idempotente, restrição única + releitura, testada
> com 6 threads) e exclusão de conta cobrindo o espaço via `ExclusaoContaModulo` no núcleo. **134 testes H2
> verdes**; `--postgres` **não rodou** no ambiente (Ryuk/Colima), com 11 testes PostgreSQL ignorados.
>
> **F0-T06:** concluída em 2026-11-29 (modo autônomo) — `V007__financas_rls.sql` com `ENABLE`/`FORCE ROW LEVEL
> SECURITY`, políticas por tabela (leitura/exclusão de `espacos` **só pelo dono**, troca de dono apenas com
> `app.transferencia_posse`; `espaco_membros` por vínculo/usuário com escrita no próprio usuário e dono do espaço)
> e `GRANT` mínimo para `organiza_ai_app` (sem UPDATE em `espaco_membros`); `ContextoEspacoRls` (`set_config(...,
> true)` na transação, guards de transação/usuário/associação, fail closed); `DB_USERNAME` obrigatório e
> verificação de startup do usuário restrito; backup com role dedicada `BYPASSRLS`; guia de deploy com os usuários,
> `GRANT`s, ordem, validação e reversão. **163 testes H2 verdes**; testes de isolamento e o fluxo Spring+JPA
> conectado como `organiza_ai_app` em Testcontainers (23 cenários herdados por `PostgresIntegrationTests`)
> **não executados** aqui (Ryuk/Colima) — **`--postgres` pendente no CI/Docker** antes do PR da fase.
>
> **F0-T07:** concluída em 2026-11-29 (modo autônomo) — `Moeda`/`Dinheiro` em `financas.dominio` (centavos + moeda,
> `Math.addExact`/`subtractExact`, `HALF_UP` num único ponto, parcelamento com sobra na 1ª, rateio por maior resto,
> formatação pt-BR), subclasses de `ErroDominio` (moeda, valor, divisão por zero, estouro, chave de idempotência),
> `V008__financas_idempotencia_auditoria.sql` (`auditoria_financeira` append-only e `chaves_idempotencia`, RLS
> `FORCE` por `app.espaco_id`, `GRANT` mínimo com `REVOKE UPDATE/DELETE/TRUNCATE` na trilha) e `IdempotenciaFinanceira`
> (header `Idempotency-Key`, hash canônico, replay e 422 de conteúdo divergente; corrida com 6 threads provada por
> rota de teste). **204 testes H2 verdes**; `--postgres` executa 25 testes (11 de fluxo + 13 de RLS + Spring+JPA) e
> todos ficam **ignorados** no ambiente (Ryuk/Colima) — **pendente no CI/Docker**. `Idempotency-Key` entrou no CORS;
> `@Version` ficou documentado (sem entidade especulativa). A escrita da trilha entra na F1-T01.
>
> **F0-T08:** `-web` concluída em 2026-11-29 (modo autônomo) — em `financas/dominio`, formatação/leitura de
> centavos (sem ponto flutuante, sem `parseFloat`/`toFixed`, sem arredondar), datas `AAAA-MM-DD` ↔ `dd/mm/aaaa`
> sem `Date`/fuso e leitura de Problem Details (`message` só em 4xx, `code` conhecido, `errors[]` → campos, 5xx
> genérico); componentes standalone `app-campo-dinheiro` (CVA em centavos, máscara, cola/backspace, aria) e
> `app-campo-data` (máscara e "Data inválida."). **145 testes frontend verdes** no gate `--frontend`; sem API,
> migration ou dependência. Correções da revisão: Problem Details só para 4xx com sanitização/limites, moeda
> normalizada com escala 2, colagem com símbolo da moeda e mesmo teto, data com colagem/Enter e divergência
> UI × `FormControl` registrada para a F1-T01.
> `-mobile` concluída em 2026-11-29 (modo autônomo, `organiza-ai`) — `src/domain/financas/` com formatação/leitura
> de centavos (sem `parseFloat`/`toFixed`/arredondamento), data sem fuso, `ProblemaApi`/`traduzirErroApi` e parser
> compartilhado `src/services/problem-details.ts` (o `request()` do núcleo lê `message`/`code`/`errors[]` **só em
> 4xx**, com sanitização/limites, e 5xx/3xx/rede ficam genéricos); campos `CampoDinheiro` (centavos, máscara,
> cola/backspace, teto de 15 dígitos, negativo rejeitado na coleta) e `CampoData` (máscara, colagem, "Data
> inválida.", > 8 dígitos rejeitado) em `src/features/financas/`. **172 testes Jest verdes** (21 suítes) e gate
> `npm run verify` full (typecheck, lint, export Web/iOS/Android). Duas rodadas de correção da revisão/auditoria:
> selecionar tudo + digitar no campo de dinheiro entra em centavos (não 100×), data preenchida preserva o texto
> parcial no Backspace, colagem inválida/símbolo de outra moeda não altera o valor, `message` de 5xx não chega à
> UI e `api.ts` não depende do módulo Finanças. Residuais não bloqueantes registrados para a F1/threat model.
>
> **F0-T09:** `-api` e `-web` concluídas em 2026-11-29 (modo autônomo) — um único `docs/financas/THREAT-MODEL.md`
> cobre API e Web: fluxo de dados, ativos, tabela STRIDE rastreável ao código da fase (RLS/`V007`, contexto,
> `organiza_ai_app`/verificação de startup, `Idempotency-Key`, trilha append-only e PII, retenção, token em
> `localStorage`, flag/404, 405/415, backup com `BYPASSRLS`, erro sem detalhe, exportação/IA/Open Finance), 15 riscos
> aceitos com "revisar em", 8 itens de decisão do dono e a lista de testes existentes × faltantes com fase.
> **Sem contrato, migration ou dependência**; gate completo verde (204 H2 + 145 Karma). Correções da auditoria:
> IP da trilha limitado a 45 em `RequisicaoInfo` (com teste), `RlsCoberturaMigracoesTests` para toda tabela com
> `espaco_id`, T1 rebaixada (cascata da trilha) e riscos com severidade/"aberto no 4.0" — **209 testes H2**.
> A seção Mobile foi revisada e assinada na `F0-T09-mobile` no repositório `organiza-ai`, em
> `docs/financas/THREAT-MODEL-MOBILE.md` (2026-11-29, modo autônomo): M1–M10 reclassificados contra o código/testes
> reais (**nenhum promovido a `Mitigado`** sem prova), ameaças SM1–SM14 e riscos RA1–RA7, lacunas de teste com fase
> dona e ação do dono de linkar a assinatura no §8 e ratificar a linha R14. O §8 deste documento **continua marcado
> como pendente** até esse link; os achados altos da auditoria foram resolvidos corrigindo a assinatura (não o
> código), e os gaps de código ficaram com a F1-T01-mobile/3.4/LGPD (401 em chamadas diretas, backup do token,
> caches locais de plano/foco, guarda de build da origem).

## Fase 1 — MVP Finanças (lançamento 4.0)
| ID | Tarefa | API | Web | Mobile | Status |
|---|---|---|---|---|---|
| F1-T01 | Contas financeiras: CRUD + arquivar (RF-010, 011, 013) + rate limit das escritas (DD-02) | ● | ● | ● | ✅ |
| F1-T02 | Categorias financeiras: CRUD 2 níveis + conjunto padrão (RF-020..022) | ● | ● | ● | ✅ |
| F1-T03 | Lançamentos: receita/despesa CRUD com auditoria (RF-030, 031, 033) + expurgo de IP/UA após 6 meses (DD-03) | ● | ● | ● | ✅ |
| F1-T04 | Transferências (RN-020..022) | ● | ● | ● | ✅ |
| F1-T05 | Saldos realizado/previsto (RN-010..015) | ● | ● | ● | ✅ |
| F1-T06 | Lista de lançamentos: filtros, busca, paginação, ações em lote, histórico de alterações (RF-032, 033) | ● | ● | ● | ✅ |
| F1-T07 | Ajuste de saldo (RF-014) | ● | ● | ● | ✅ |
| F1-T08 | Resumo financeiro (dashboard) (RF-060) | ● | ● | ● | ✅ |
| F1-T09 | Lançamento rápido (≤ 15 s; botão "+" no app, atalho no web) | — | ● | ● | ✅ |
| F1-T10 | Testes ponta a ponta do MVP + isolamento geral + checklist de release 4.0 (inclui revisar R14 — pinning — e os gaps do `THREAT-MODEL-MOBILE.md`) | ● | ● | ● | ✅ |
| F1-T11 | Teto `2^53-1` nos valores em centavos: 400 por campo na API (DD-05/P2) | ● | — | — | ✅ |
| F1-T12 | Script de carga (10 mil lançamentos por SQL no banco de ensaio) + medição p95 das rotas principais (DD-06/P4) | ● | — | — | ✅ |
| F1-T13 | CSP da SPA versionada e testada + trechos de Nginx (CSP report-only/bloqueio e log sem query em `/api/financas/`) (DD-07, DD-08) | — | ● | — | ✅ |
| F1-T14 | Backup criptografado (`age`) com cópia externa diária para Backblaze B2: script, systemd e guia com teste de restauração (DD-10) | ● | — | — | ✅ |
| F1-T15 | Política de privacidade e termos com dados financeiros (checklist 5.2) + checklist de release atualizado com DD-04 a DD-11 | — | ● | — | ✅ |

> **F1-T01:** `-api` concluída em 2026-11-29 (modo autônomo) — `V009__financas_contas.sql` (`contas_financeiras`
> com tipo, saldo inicial em centavos (negativo permitido), data, moeda do espaço, cor/ícone, arquivamento,
> `@Version`, RLS `FORCE` com 4 políticas por `app.espaco_id` e `GRANT` mínimo), CRUD `GET/POST/PUT/DELETE
> /api/financas/contas` + `/arquivar`/`/desarquivar` com DTOs validados, 201 + `Location`, `Idempotency-Key` com
> replay de headers, 409 de concorrência/arquivada e 404 indistinguível entre inexistente/outro espaço; trilha
> `auditoria_financeira` (CRIAR/ALTERAR/EXCLUIR com antes/depois, IP/UA), rate limit de 60 escritas/min por conta
> (429 + `Retry-After`, DD-02), expurgo de chaves após 24 h (R9) e correção do 405/415 da flag (R7). Correções da
> revisão/auditoria (D18–D25): centavos estritamente inteiros, `nome`/`icone` endurecidos (invisíveis/NFC),
> `dataSaldoInicial` no ano 0001–9999, `PUT` valida `moeda`, `DELETE` concorrente 409 e ordem de deploy (role e
> `GRANT`s antes da V006/V008/V009; só V007 depois). **259 testes H2
> verdes**; `--postgres` executa 27 testes e ficou ignorado no ambiente (Ryuk/Colima) — **pendente no CI/Docker**
> (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`); CA11/CA12 da spec pendentes de CI.
> Spec `docs/specs/F1-T01-contas-financeiras.md`; decisões em `docs/auto/DECISOES-F1.md` (D1–D25). Na entrega a
> `-web` e a `-mobile` ficaram pendentes (entregues depois, abaixo).
>
> **F1-T01-web:** concluída em 2026-11-29 (modo autônomo) — tela `/financas/contas` consumindo o contrato: lista
> ativas/arquivadas (valor/data em pt-BR), criação com `Idempotency-Key` por envio e reuso seguro na retentativa,
> edição com `versao` e 409 (recarrega e sai da edição), arquivar/desarquivar/exclusão com confirmação, saldo inicial
> negativo por controle de sinal explícito (o campo da F0-T08 coleta magnitude), cor/ícone preservados na
> substituição completa e erros por campo do Problem Details; `/financas` redireciona para `contas`. **200 testes
> frontend verdes** no gate `--frontend` (178 + 22 da revisão/auditoria, rodadas 1–2); sem dependência, backend ou
> migration. Decisões D26–D44 em `docs/auto/DECISOES-F1.md`;
> a casca `financas-placeholder` ficou sem rota (remoção de arquivo bloqueada no executor — limpeza do dono).
>
> **F1-T01-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — a tela de **Contas** no app: aba oculta
> (`href: null`, as cinco abas do ADR-0003 preservadas) alcançada pelo hub do **Planejar**, lista Ativas/Arquivadas
> com valor rotulado "Saldo inicial" (RN-010), padrão pt-BR e `—` para valor/moeda fora do contrato; criação/edição
> com saldo inicial negativo por controle de sinal explícito, `Idempotency-Key` por envio reusada só na retentativa
> do mesmo payload e renovada após sucesso/edição/422, `PUT` com `versao` e 409/404 recarregando e saindo da edição,
> arquivar/desarquivar/excluir com confirmação, 429 pelo `Retry-After` real inclusive nas ações, `errors[]` por
> campo e 401 delegando ao `expire`. Resposta da API validada no cliente (id seguro/positivo, tipo, centavos, data,
> moeda ISO) e **nada em storage** (teste negativo). **223 testes Jest (24 suítes)** e `npm run verify` full
> (typecheck, lint, export Web/iOS/Android) verde. Duas rodadas de revisão/auditoria (D10–D17): threat model
> atualizado (M4 `Mitigado` **só em Contas**, M3 `Parcial`, M5/SM8 → **risco aceito RA8** para
> screenshot/app switcher, sem dependência nova), `Input` com prop aditiva `invalid` para a borda do `nome`.
> **F1-T01 fica ✅** nas três partes.
>
> **F1-T02:** `-api` concluída em 2026-11-29 (modo autônomo) — `V010__financas_categorias.sql`
> (`categorias_financeiras` com dois níveis, natureza, cor/ícone, `@Version`, RLS `FORCE` com 4 políticas por
> `app.espaco_id`, índices únicos inclusive o parcial das raízes e `GRANT` mínimo), CRUD `GET/POST/PUT/DELETE
> /api/financas/categorias` + `/arquivar`/`/desarquivar` com `Idempotency-Key`, 409 de duplicidade/conflito/
> subcategorias e 422 de natureza/nível, trilha `auditoria_financeira` (criação/edição/arquivamento/exclusão) e
> **conjunto padrão de 36 categorias** (30 de despesa, 6 de receita) semeado na criação do espaço, sem trilha e
> sem recriar depois de excluído. A exclusão de conta remove as categorias (filhas antes das raízes; FK do pai
> `RESTRICT`, sem cascata silenciosa). A rodada de revisão acrescentou FK composta `(espaco_id, categoria_pai_id)`
> + `UNIQUE (espaco_id, id)` + `CHECK` de auto-referência, detecção de constraint por SQLState + nome, validação
> antecipada da `Idempotency-Key`, `null` explícito recusado no `PUT` de filha e semeadura com um único `flush`
> explícito e falha fechada (violação propaga e desfaz espaço + categorias). **306 testes H2 verdes**; `--postgres` executa 30 testes e ficou ignorado no ambiente (Ryuk/Colima) —
> **pendente no CI/Docker** (job `web-postgres`), com CA12/CA13 da spec (condição de merge). `-web` e `-mobile`
> pendentes; a tarefa fica 🟨 até lá. Spec `docs/specs/F1-T02-categorias-financeiras.md`; decisões D45–D61 em
> `docs/auto/DECISOES-F1.md`.
>
> **F1-T02-web:** concluída em 2026-11-29 (modo autônomo) — tela `/financas/categorias` consumindo o contrato:
> lista em dois níveis agrupada por natureza (despesa → receita) com "Mostrar arquivadas" ligado por padrão,
> criação de raiz e de subcategoria com `Idempotency-Key` por envio e reuso seguro na retentativa, edição de
> nome/cor/ícone com `versao` e 409 (sai da edição e recarrega), arquivar/desarquivar e exclusão com confirmação;
> `PUT` sem `natureza`/`categoriaPaiId` (imutáveis, RC-04); o 409 `CATEGORIA_DUPLICADA` explica o nome reservado
> por categoria arquivada (fecha a pendência do reviewer #9/D60) e a sub-navegação `app-financas-nav`
> (Contas · Categorias) deixa a tela alcançável. **234 testes frontend verdes** no gate `--frontend` (200 + 34
> novos); sem dependência, backend ou migration. A rodada 1 da revisão renomeou o componente para
> `CategoriasFinanceirasComponent`, ajustou o foco após salvar/exclusão, contou as subcategorias arquivadas e cobriu
> a rota com a flag desligada. Decisões D62–D71 em `docs/auto/DECISOES-F1.md`; spec §13.
>
> **F1-T02-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — tela de **Categorias** em dois níveis
> como aba oculta (`href: null`, cinco abas do ADR-0003 intactas) alcançada pelo hub do **Planejar**: agrupamento
> despesa → receita com raízes/filhas indentadas, arquivadas visíveis por padrão (com selo e sem edição), criação de
> raiz ou subcategoria (natureza herdada e travada), edição só de nome/cor/ícone com `versao`, arquivar/desarquivar e
> exclusão com confirmação; `PUT` **sem** `natureza`/`categoriaPaiId`. 409 `CATEGORIA_DUPLICADA` por campo (com o
> aviso de nome reservado por categoria arquivada), `CATEGORIA_COM_SUBCATEGORIAS`/`CATEGORIA_ARQUIVADA` explicados,
> 409/404 encerrando a edição e recarregando, 429 pelo `Retry-After` real (envio e ações) e 401 delegando ao `expire`
> na carga, escrita e ação. Resposta validada no cliente (ids/natureza/pai/cor/ícone/versão/timestamps), guarda de
> id antes do `fetch` e **nada em storage** (teste negativo). **280 testes Jest (27 suítes)** e `npm run verify` full
> verde. Correções da rodada 1: texto de exclusão alinhado ao 409 real (arquivar subcategoria não libera a raiz),
> prova de ausência de `Idempotency-Key` fora do POST, teste de 401 na carga (M1/SM10) e RA8 ampliado a nomes livres
> de categoria. Decisões D18–D33. **F1-T02 fica ✅** nas três partes.

> **F1-T03:** `-api` concluída em 2026-11-29 (modo autônomo) — `V011__financas_lancamentos.sql` (`lancamentos` com
> tipo receita/despesa, descrição, valor em centavos > 0, moeda, data/pago_em, conta/categoria com **FK composta por
> espaço `RESTRICT`**, observação, `@Version`, RLS `FORCE` com 4 políticas, `GRANT` mínimo, índice de expurgo de PII
> e `UNIQUE (espaco_id, id)` em contas), CRUD `GET/POST/PUT/DELETE /api/financas/lancamentos` com
> `Idempotency-Key`/replay de `Location`, `versao` no `PUT`, 409 de conta/categoria em uso/arquivada/concorrência,
> 422 de natureza/moeda, 404 indistinguível e trilha `LANCAMENTO_FINANCEIRO`. Exclusão de conta/categoria com
> lançamento → 409 (`CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`), com arquivamento como caminho; a exclusão
> de conta remove lançamentos → categorias → espaço. Limites de payload (64 KB → 413 `CORPO_MUITO_GRANDE`),
> descrição 200/observação 2000, e a guarda estática de log financeiro. **Primeiro job agendado** (DD-03/ADR-0012):
> expurgo de IP/UA após 6 meses por espaço, com `GRANT UPDATE (ip,user_agent)` + política de RLS restrita; a
> trilha continua append-only no resto. **351 testes H2 verdes**; `--postgres` executa **33 testes** e ficou
> ignorado no ambiente (Ryuk/Colima) — **pendente no CI/Docker** (`bash scripts/verify-premium.sh --postgres`,
> job `web-postgres`); CA14 da spec pendente de CI. Spec `docs/specs/F1-T03-lancamentos.md`; decisões D72–D84 em
> `docs/auto/DECISOES-F1.md`. Na entrega da API, `-web` e `-mobile` ficaram pendentes; a `-web` foi concluída em
> 2026-11-29 (nota abaixo) e a `-mobile` segue pendente; a tarefa fica 🟨 até lá.

> **F1-T03 (`-web`)** concluída em 2026-11-29 (modo autônomo) — tela `/financas/lancamentos` com lista na ordem do
> servidor (valor em centavos com sinal de exibição do tipo, data pt-BR, conta, caminho da categoria, pago/pendente
> e badges de arquivadas) e formulário de receita/despesa com `Idempotency-Key` por envio, `versao` no `PUT`,
> **pago/pendente por `pagoEm`**, categoria filtrada pela natureza, aviso de RN-014 e conta/categoria arquivada
> somente na edição do lançamento que já a usa. Item **Lançamentos** na sub-navegação e rota lazy protegida; as telas
> de contas/categorias ganharam teste do 409 de registro em uso. **283 testes Karma verdes** no gate completo
> (backend 394 H2), incluindo o foco com recarga assíncrona após salvar/excluir, o aviso de categoria nos dois
> sentidos e o `autocomplete="off"`; sem dependência/backend/migration. Spec §13; decisões D108–D116.
>
> **F1-T03-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — a aba **Lançamentos** (que já existia
> como casca, sem sexta aba) passou a mostrar a lista na ordem do servidor (valor com sinal de exibição do tipo, data
> pt-BR, conta, caminho da categoria e pago/pendente por `pagoEm`) e o formulário de receita/despesa com
> `Idempotency-Key` por envio, `versao` no `PUT`, categoria filtrada pela natureza, "Já foi pago" traduzido em
> `pagoEm` (hoje/nulo, preservando a data na edição), aviso de RN-014 e conta/categoria arquivada **só** na edição do
> lançamento que já a usa. 409 (`CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA`)/404 encerram a edição
> e recarregam; 422 (`NATUREZA_INCOMPATIVEL`/`MOEDA_INCOMPATIVEL`), 413 e 429 (`Retry-After`) pela `message`
> sanitizada; 401 delegando ao `expire` na carga, escrita e exclusão; formulário **bloqueado durante o envio** e
> chave de idempotência **por sessão do formulário** (fechar/reabrir gera chave nova). Resposta validada no cliente e
> **nada em storage** (teste negativo). **349 testes Jest (30 suítes)** e `npm run verify` full verde. Dívidas
> registradas: a lista falha fechada com `TRANSFERENCIA`/`AJUSTE` até `F1-T04-mobile`/`F1-T07-mobile` (D35/D44 —
> condição: flag `false` até lá) e a lista em `ScrollView` sem virtualização é da `F1-T06-mobile`. Decisões D34–D45.
> **F1-T03 fica ✅** nas três partes.

> **F1-T04:** `-api` concluída em 2026-11-29 (modo autônomo) — `V012__financas_transferencias.sql` aditiva sobre
> `lancamentos` (`grupo_transferencia_id UUID`, `direcao_transferencia`, CHECK do tipo ampliado, CHECKs do par e
> índice único parcial `(espaco_id, grupo, direção)`; nenhuma tabela/política/`GRANT` novo), `POST/PUT/DELETE
> /api/financas/transferencias` (par `SAIDA`/`ENTRADA` na mesma transação, `Idempotency-Key`/replay, `versao` das
> duas pernas, 422 `TRANSFERENCIA_MESMA_CONTA`/`MOEDAS_DIFERENTES`, 409 de arquivada/concorrência, 404
> indistinguível), edição/exclusão como unidade com trilha por perna (ADR-0008) e recusa 422 `TRANSFERENCIA_EM_PAR`
> na rota individual de lançamento. A lista existente passa a expor `grupoTransferenciaId`/`direcaoTransferencia`
> (aditivo). Teste de propriedades com 200 valores aleatórios (soma assinada zero), rollback da 2ª perna, dois
> `PUT` concorrentes 200/409 e guardas da V012; **423 testes H2 verdes** no gate full (420 da entrega + 3 da
> rodada de correções; backend + frontend 283 Karma + Admin). `--postgres` fica pendente no CI (Ryuk/Colima),
> com cenários de RLS/constraints escritos. Spec
> `docs/specs/F1-T04-transferencias.md`; decisões D117–D132. `-web`/`-mobile` pendentes; a tarefa fica 🟨.

> **F1-T04 (`-web`)** concluída em 2026-11-29 (modo autônomo) — a tela `/financas/lancamentos` ganhou o modo
> **Transferência** (origem/destino/valor/data/pago/pendente/descrição, sem categoria/observação), com
> `Idempotency-Key` por envio, `PUT/DELETE` pela unidade (`grupoId`) com a `versao` das duas pernas e o tipo travado
> na edição. A lista consolida as duas pernas do `GET /lancamentos` em **uma linha** neutra (`Origem → Destino`,
> valor sem sinal), classifica o par em `completa`/`parcial`/`divergente` (perna faltando × versões diferentes/perna
> repetida) com textos próprios e somente leitura fora do canônico, e não trata transferência como receita/despesa.
> Contas arquivadas só na edição das que já são usadas, aviso de moedas diferentes, 422 da mesma conta no
> `contaDestinoId`, foco no campo marcado pelo servidor (e aviso focável) e W4 no padrão das telas anteriores.
> **313 testes Karma verdes** (283 + 30: 6 de domínio inclusive propriedade com 200 rodadas, 3 do serviço e 21 do
> componente) no gate `--frontend`; gate full verde com **423 H2**. Sem backend/migration/dependência;
> Tarefas/Admin/shell intactos. Spec §12; decisões D133–D148 (correções da rodada 1 em D142–D148).
>
> **F1-T04-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — modo **Transferência** no formulário
> da aba Lançamentos (origem/destino/valor/data/pago-pendente/descrição, **sem** categoria/observação), com
> `Idempotency-Key` por sessão do formulário, `grupoId` (UUID) validado antes do `fetch`, `PUT`/`DELETE` pela
> **unidade** com a `versao` das duas pernas e o tipo travado na edição. A lista consolida as duas pernas em **uma
> linha** neutra (`Origem → Destino`, valor sem sinal), classifica `completa`/`parcial`/`divergente` e só permite
> editar/excluir no par completo (guarda também na função, não só no botão); mesma conta barrada no cliente e no 422
> do `contaDestinoId`, aviso não bloqueante de moedas diferentes, contas arquivadas só na edição das que já são
> usadas. 409/404 encerram a edição e recarregam; 413/429/401 no padrão (429 com `Retry-After` real, 401 no
> `expire`). A **falha fechada de `TRANSFERENCIA` saiu**; `AJUSTE` continua até a `F1-T07-mobile` (flag `false`
> enquanto isso). **397 testes Jest (33 suítes)** e `npm run verify` full verde. Rodada 1 (D53–D56): guarda de par
> completo na exclusão, 401 na exclusão/413/409 `CONTA_ARQUIVADA` cobertos, evidência do threat model rastreável e
> limpeza explícita de estado na troca de sessão. **F1-T04 fica ✅** nas três partes.

> **F1-T05 (`-api`)** concluída em 2026-11-30 (modo autônomo) — `GET /api/financas/saldos` (somente leitura) devolve
> por conta o saldo **realizado** na data pedida (RN-010) e o **previsto** na mesma data, ancorado no realizado do
> **hoje do fuso do espaço** (RN-011/RN-080), mais os totais das contas devolvidas (RF-060). `data` opcional
> (`AAAA-MM-DD`, vazio = hoje) e `incluirArquivadas` (RN-015: fora da lista/total por padrão). Cálculo no
> `financas.dominio` (`CalculadoraSaldo`/`MovimentoSaldo`, implementação de referência comparada com a consulta em
> teste) e no serviço (`SinalLancamento` para a RN-012; no máximo 3 agregações indexadas por conta, sem carregar
> lançamentos); âncora dupla do realizado (competência e `pagoEm` na data inicial, RN-014); sem migration, entidade,
> dependência ou trilha. A rodada 1 da revisão fixou o relógio dos testes HTTP/PG (previsto determinístico, testado
> em 2025/2027), fez moeda divergente e `dataSaldoInicial` nulo falharem alto antes da consulta, moveu a montagem do
> DTO para o serviço e incluiu transferência na comparação agregada. **472 testes H2 verdes** (464 da entrega + 5
> da revisão + 3 da verificação final) e gate **full verde** (Karma 313); `--postgres` executou os **40
> testes** (2 novos: fluxo/isolamento e agregação sob RLS com o role restrito) e ficaram **ignorados no ambiente**
> (Ryuk/Colima) — **pendente no CI/Docker** (`web-postgres`), junto do CA-isolamento. Na verificação final
> (2026-11-30), estouro de valor gravado na leitura (conta `Long.MAX_VALUE` + 1 centavo) passou a devolver 500
> `ERRO_INTERNO` com correlação em vez de 422, e o mesmo furo da moeda corrompida (D160) foi fechado; o teto do saldo
> inicial acima de `2^53-1` (efeito nos clientes) fica como pendência de produto com o **owner**, decidido na DD-05 e
> aplicado na **F1-T11-api** (2026-12-02). Spec
> `docs/specs/F1-T05-saldos.md`; decisões D149–D165. `-web`/`-mobile` pendentes; a tarefa fica 🟨.

> **F1-T05 (`-web`)** concluída em 2026-11-30 (modo autônomo) — card de **Saldos** em `/financas/contas` com data de
> referência (primeira carga **sem `data`**; o campo recebe o `hoje` do servidor, nunca a data do navegador; "Hoje"
> reconsulta sem `data`), `incluirArquivadas` sob demanda, totais **exatamente** os do servidor e realizado/previsto
> em cada linha — só formatação de centavos/datas, nenhuma soma no cliente (RN-015/D168); recarga dos saldos após
> escrita de conta e em "Atualizar"; erro dos saldos independente da lista, `errors[data]` no campo, `—` para valor
> não seguro e W4. **325 testes Karma verdes** (313 + 12: 3 do serviço e 9 do componente) e gate **full verde**;
> sem backend/migration/dependência/rota nova. Spec §13; decisões D166–D173.
>
> **F1-T05-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — card de **Saldos** na tela de Contas
> (mesma escolha do web), com data de referência: primeira carga **sem `data`**, campo recebendo o `hoje` do servidor
> (nunca a data do aparelho), "Hoje" reconsulta sem `data` e "Ver saldo" aplica a data digitada; `incluirArquivadas`
> sob demanda e bloco próprio (RN-015); realizado/previsto por conta e os dois **totais literais do servidor**
> (nenhuma soma/reconstrução no cliente — prova com total incoerente com as linhas), `—` só para valor/moeda fora do
> contrato; erro dos saldos independente da lista com retry próprio e `errors[data]` só no campo; 401 no `expire`;
> recarga após escrita de conta e "Atualizar". **425 testes Jest (36 suítes)** e `npm run verify` full verde. Rodada 1
> (D65–D69): digitação parcial da data preservada na primeira resposta, `Hoje` deixa de fixar a data nas recargas de
> fundo (virada do dia), resposta fora de ordem descartada, valores ocultos enquanto a nova consulta corre e
> `errors[data]` sem duplicação. **F1-T05 fica ✅** nas três partes.

> **F1-T08 (dashboard) — herdadas da F1-T05/F1-T06, decididas na `-api`:** (a) total ativo +
> arquivadas em bloco separado (D243); (b) o custo 2 chamadas × 2–3 consultas por conta + 3 agregações
> fixas está documentado e coberto por teste de serviço; p95/consulta única/índice ficam com a F1-T10
> (D248); (c) o N+1 do lote da F1-T06 não é usado pelo dashboard e continua com a F1-T10 (D249).

> **F1-T06 (`-api`)** concluída em 2026-11-30 (modo autônomo) — a lista ganhou
> `GET /api/financas/lancamentos/consulta` (cursor keyset `(data, id)`, `limite` padrão 50/máx. 100, filtros de
> período por competência, conta, categoria — raiz inclui as filhas —, status `PAGO`/`PENDENTE`, tipo e busca em
> descrição/observação, sem `COUNT`), o histórico `GET /api/financas/lancamentos/{id}/historico` lido da
> `auditoria_financeira` em `id desc`, com antes/depois e autor e **sem IP/UA**, e as ações em lote
> `POST /api/financas/lancamentos/acoes-em-lote` (marcar pago/pendente, mudar categoria, excluir) atômicas, com
> `versao` por item (1..100), recusa de transferência em par (422) e uma trilha por item. A cota de escritas do
> DD-02 passou a ser consumida **por item** do lote (429 + `Retry-After`). A rota antiga
> `GET /api/financas/lancamentos` continua como array de compatibilidade, agora limitada a 1.000 (acima →
> 422 `CONSULTA_MUITO_AMPLA`); será removida quando Web/Mobile migrarem (F1-T10). **501 testes H2 verdes** no gate
> `--backend`, sem migration/entidade/dependência e Tarefas/Admin intactos; `--postgres`/CA13 (consulta, histórico
> em `jsonb` e lote) fica pendente no CI/Docker (job `web-postgres`) e é condição de merge. Spec
> `docs/specs/F1-T06-lista-de-lancamentos.md`; decisões D178–D190. `-web` concluída em 2026-11-30 (nota abaixo);
> `-mobile` pendente; a tarefa fica 🟨.

> **F1-T06 (`-web`)** concluída em 2026-11-30 (modo autônomo) — a tela `/financas/lancamentos` migrou para
> `/consulta` (limite 50 + cursor), com filtros de período/conta/categoria/status/tipo/texto, "Carregar mais" sem
> repetir itens e recarga da primeira página após escrita; filtros estruturados na URL e texto de busca só em
> memória (D196/W4). Seleção múltipla só de lançamentos simples (transferência é unidade em par), teto de 100,
> marcar pago/pendente, mudar categoria com natureza única e excluir com confirmação; erros 409/404 (limpa e
> recarrega), 429 (mantém + `Retry-After`), 422 (`categoriaId`) e 400/5xx com foco. Diálogo de histórico por
> lançamento/perna de transferência, com antes/depois, autor, sem IP/UA, `Escape`/trap de Tab/retorno de foco.
> O `listar()` legado saiu do serviço do web; sem backend/migration/dependência e Tarefas/Admin intactos.
> **365 testes Karma verdes** (334 + 31) na entrega. A **rodada 1** corrigiu o trap de Tab do diálogo, preservou o
> texto no back/forward, canonicalizou a URL (replaceUrl), tratou 404 de filtro morto, desabilitou histórico sem
> `grupoId`, preservou `errors[]` de 409 do lote, reduziu chamadas do histórico (`@let`), limpou dados no 401 de
> leitura e limitou o `Retry-After`; o `?texto=` no access log virou **risco aceito R21** (infra/F1-T10) —
> **376 Karma verdes** (365 + 11). Spec §13; decisões D196–D203 e D204–D214.
>
> **F1-T06-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — a lista de Lançamentos migrou para
> `GET /api/financas/lancamentos/consulta` (limite 50, cursor keyset opaco) em **`FlatList` virtualizada** (fecha a
> dívida da F1-T03), com **pull to refresh** e **"Carregar mais"** sem duplicar; filtros em **bottom sheet**
> (período, conta, categoria, status, tipo e texto só em memória, ≤ 100), `de > ate` barrado no cliente e
> `errors[ate]` do servidor; **seleção** só de lançamentos simples (transferência é unidade em par e fica fora, teto
> 100) com `MARCAR_PAGO`/`MARCAR_PENDENTE`/`MUDAR_CATEGORIA`/`EXCLUIR` atômicas, `itens[{id,versao}]` e **sem**
> `Idempotency-Key`; 409/404 limpam a seleção e recarregam a primeira página, 429 respeita `Retry-After` e 422 fica no
> campo. **Histórico** em tela própria por lançamento/perna (antes/depois, autor, cursor, **sem IP/UA**). `AJUSTE`
> continua falhando fechado até a `F1-T07-mobile`; a rota legada/teto de 1.000 sai na F1-T10. **488 testes Jest
> (40 suítes)** e `npm run verify` full verde. Rodada 1 (D81–D88): saída sempre disponível no 404 de filtro (descarta
> conta/categoria, recarrega uma vez e avisa), par de transferência cortado pela página com o aviso correto
> ("carregue mais", sem sugerir suporte), data parcial bloqueando "Aplicar filtros", alvos ≥44 px nos sheets/barra,
> `KeyboardAvoidingView` no sheet, back do Android fechando o histórico e testes de 401 no "Carregar mais" e de
> retentativa do lote após erro de rede. **F1-T06 fica ✅** nas três partes.

> **F1-T07 (`-api`)** concluída em 2026-11-30 (modo autônomo) — `V013__financas_ajustes.sql` (coluna
> `direcao_ajuste VARCHAR(8)`, CHECK do tipo ampliado para incluir `AJUSTE` e três CHECKs da linha de ajuste; sem
> tabela/política/`GRANT`), `TipoLancamento.AJUSTE` + enum `DirecaoAjuste` (`POSITIVO`/`NEGATIVO`),
> `POST/PUT/DELETE /api/financas/ajustes` com `Idempotency-Key`/replay de `Location`, `versao` no `PUT`, 404/409/422
> no padrão do módulo e trilha `LANCAMENTO_FINANCEIRO` por operação. O ajuste entra no saldo (RN-012) via
> `SinalLancamento` e no agrupamento da consulta de saldo; a rota individual de lançamento o recusa (422
> `AJUSTE_EM_ROTA_PROPRIA`). A lista de lançamentos expõe `direcaoAjuste` (aditivo). Spec
> `docs/specs/F1-T07-ajuste-de-saldo.md`; decisões D215+ em `docs/auto/DECISOES-F1.md`. `-web`/`-mobile` pendentes;
> a tarefa fica 🟨. **Atenção (D231):** `tipo=AJUSTE` não é aditivo para os clientes — a flag
> `app.modulos.financas.habilitado` **não** deve ser ligada em produção antes de `F1-T07-web`/`-mobile` tratarem
> `AJUSTE`/`direcaoAjuste` (sinal, edição/exclusão por `/ajustes`, filtros e lote). A rodada 1 da revisão/auditoria
> fechou os testes de leitura/lote/bordas/conta arquivada/ordem da `versao` e o replay cross-space (531 H2); spec §13,
> decisões D225–D232.

> **F1-T07 (`-web`)** concluída em 2026-11-30 (modo autônomo) — a tela `/financas/lancamentos` ganhou o modo **“Ajuste
> de saldo”** (direção Entrada/Saída, valor em centavos, data, conta, descrição, observação e `pagoEm` opcional;
> `Idempotency-Key` por envio, sem categoria/moeda no corpo), exibe o ajuste com o sinal da direção e “Sem categoria”,
> aceita o filtro `tipo=AJUSTE` (select e URL) e mantém o ajuste **fora do lote** (sem checkbox). Edição/exclusão usam
> a rota própria `/api/financas/ajustes/{id}` com `versao`/409 e o histórico mostra `direcaoAjuste`. **17 testes novos**
> e **397 Karma verdes** (393 + 4 da rodada 1); gate completo `bash scripts/verify-premium.sh` verde. Sem backend/migration/dependência;
> Tarefas/Admin intactos. A
> exigência da D231 fica atendida no web; a flag `app.modulos.financas.habilitado` continua **desligada** até a
> `-mobile`. Spec §14; decisões D233–D241 e D242 (rodada 1).
>
> **F1-T07-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — modo **"Ajuste de saldo"** no formulário
> da aba Lançamentos (direção Entrada/Saída → `POSITIVO`/`NEGATIVO`, valor, data, conta, descrição, observação e
> `pagoEm` opcional; **sem** categoria/moeda no corpo), `Idempotency-Key` por sessão do formulário,
> `PUT`/`DELETE /api/financas/ajustes/{id}` com `versao` e 409/404 recarregando a primeira página. Na lista, o ajuste
> aparece com o **sinal da direção** (só exibição), "Sem categoria" e badge próprio; filtro `tipo=AJUSTE` no bottom
> sheet; **fora do lote** (sem checkbox e ignorado pelo "selecionar todos"); histórico mostra `direcaoAjuste`. A
> **falha fechada de `AJUSTE` foi removida** e um tipo fora do contrato continua rejeitado no cliente. **527 testes
> Jest (43 suítes)** e `npm run verify` full verde. Rodada 1 (D98–D101): comentário do contrato corrigido,
> `corpoDoAjuste()` validando o corpo antes do `fetch`, prova da URL do `DELETE` em `/ajustes/{id}` e edição de ajuste
> pago preservando/limpando `pagoEm`; RA8/SM8 passam a citar ajustes (risco **aceito** mantido). **A condição da D231
> está atendida nas duas superfícies (web e app)**; a flag `app.modulos.financas.habilitado` continua **`false`** por
> padrão e só deve ser ligada no fechamento da fase/release (F1-T08/T09/T10). **F1-T07 fica ✅** nas três partes.

> **F1-T08 (`-api`)** concluída em 2026-11-30 (modo autônomo) — `GET /api/financas/resumo` (somente leitura, sem
> parâmetros) devolve o `hoje`/mês civil no fuso do espaço (RN-080), `saldoTotalCentavos` das contas ativas
> (idêntico ao total padrão de `/saldos`, RN-010/RN-015), `saldoArquivadasCentavos` em bloco separado (D243),
> `saldoPrevistoFimMesCentavos` ancorado no realizado de hoje (RN-011), `receitasMesCentavos` ×
> `despesasMesCentavos` por competência/pagas + pendentes e `resultadoMesCentavos = receitas − despesas`
> (RN-001/022), `despesasPorCategoria[]` pela raiz (RN-060/RN-070) com soma igual às despesas e
> `proximasContas[]` pendentes futuras de receita/despesa em `data/id` (limite 10; F2-T09 fica com contas a
> pagar/lembretes). `ResumoFinanceiro` no domínio puro (`resultadoDoMes`/`agruparDespesasPorRaiz`), saldos reusados
> do `SaldoFinanceiroService` (duas chamadas — hoje/fim do mês, uma quando o mês acaba hoje) e três agregações
> parametrizadas com `espaco_id`; DTO na borda, moeda no topo, sem `espacoId`/trilha/lock. **28 testes H2 novos** (26
> da entrega + 2 da rodada 1) e **559 H2 verdes**; `--postgres` executou **45 testes PG e ignorou todos**
> (Ryuk/Colima) — condição de merge no CI (`web-postgres`), com `resumoFinanceiroNoPostgreSQL` e
> `resumoAgregadosPorEspaco` escritos. A rodada 1 corrigiu a aritmética do cenário PG (receitas/resultado
> 31500/22500) e a ordem de leitura de conta/categoria para não dar 500 em concorrência benigna (D256). Sem
> migration/entidade/índice/dependência; `/saldos`/Tarefas/Admin intactos. Spec `docs/specs/F1-T08-resumo-financeiro.md`;
> decisões D243–D256; threat model R22. `-web`/`-mobile` pendentes; a tarefa fica 🟨.

> **F1-T08 (`-web`)** concluída em 2026-11-30 (modo autônomo) — tela **`/financas/resumo`** consumindo
> `GET /api/financas/resumo` em uma única leitura, só com formatação pt-BR e **sem somar nada** (ADR-0003): card de
> saldo das contas ativas + previsto do fim do mês, bloco das arquivadas separado e fora do total (RN-015/D243),
> receitas/despesas/resultado do mês literal (aceita negativo/zero, com `aria-live`), despesas por categoria raiz na
> ordem do servidor (cor `#RRGGBB` validada) com link para a lista filtrada (`de`/`ate`/`tipo=DESPESA`/`categoriaId`,
> que inclui as filhas) e próximas contas com data/tipo/conta/categoria/valor e link pelo dia/tipo/conta/categoria
> (F1-T06). A entrada do módulo continua em `contas` (D27): a rota é aditiva e o `app-financas-nav` ganhou **Resumo**
> como primeiro item (D257); shell/seletor/bottom nav não mudam. Estados de carga/erro/retry/401, resposta fora do
> §8 vira erro com retry, 401 descarta o resumo e nada vai ao storage (W4), "Atualizar" descarta resposta antiga.
> **22 testes novos** (17 do componente, 2 do serviço, 2 de rota e 1 do nav) e **419 Karma verdes**; a rodada 1
> endureceu o shape (datas por `dataApiValida`, tetos 10/1.000, campos omitidos), o nome acessível do link
> (WCAG 2.5.3) e a cópia do previsto, com **434 Karma** (419 + 15) e gate full verde (backend 559 H2 inalterado +
> `package` + `tsc`/build). Sem backend/migration/dependência e sem arquivo de Tarefas/Admin/shell; a flag continua
> `false` por padrão. Spec §13; decisões D257–D262; foco pós-erro/retry e `[queryParams]` por método ficam como dívida
> baixa da F1-T10 (spec §13.5).
>
> **F1-T08-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — a aba **Resumo** deixou a casca e mostra
> `GET /api/financas/resumo` em **uma única leitura**: card com saldo das contas ativas + previsto do fim do mês,
> **arquivadas em bloco separado** e fora do total (RN-015/D243), receitas/despesas/resultado do mês **literais**
> (negativo destacado), despesas por categoria raiz na **ordem do servidor** com cor `#RRGGBB` validada e próximas
> contas com data/tipo/conta/categoria/valor. **Nenhuma soma** no cliente (prova com total incoerente e resultado
> diferente de receitas − despesas), `—` só fora do contrato; estados carregando/erro+retry/401, "Atualizar" mantendo
> o último resumo até a nova resposta (descarta resposta antiga por geração) e nada em storage. **558 testes Jest
> (46 suítes)** e `npm run verify` full verde. Rodada 1 (D110–D113): endurecimento do texto vindo do servidor
> (controles/bidi e tetos), moeda de `proximasContas` conferida com a do envelope, rótulo "Ver todos os lançamentos"
> (sem prometer filtro) e asserções de receitas/despesas e da ordem/valores das categorias. **F1-T08 fica ✅** nas
> três partes.

> **F1-T09 (`-web`)** concluída em 2026-12-01 (modo autônomo; rodada 1 da revisão no mesmo dia) — a tela
> **`/financas/lancamentos`** ganhou o **lançamento rápido** sem modal nem backend: `Alt+N` (tecla física `N`,
> ignorado em campos editáveis, com modificadores extras, na edição e em **rascunho de transferência/ajuste**, com
> operação em voo e com o histórico aberto — e só consumindo o evento quando age), `?novo=1` e o botão
> "Lançamento rápido" preparam o formulário existente com **despesa, data de hoje, pendente** (`pagoEm` nulo),
> conta/categoria lembradas em memória (só ativas e da natureza; fallback para a única conta ativa) e foco na
> descrição; Enter salva pelo `ngSubmit`/`Idempotency-Key` da F1-T03, com validação/foco/401/W4 reusados e memória
> limpa no 401/reset. O rápido só oferece receita/despesa (trocar a natureza reaplica a categoria lembrada daquela
> natureza) e "Usar formulário completo" devolve transferência/ajuste sem perder o digitado. A URL leva só `novo=1`
> (lido apenas no `ngOnInit`) e é canonicalizada sem ele; nada de valor financeiro em storage. **10 testes novos** e
> **444 Karma** (434 + 10) na entrega; a rodada 1 acrescentou **6** (categoria por natureza, rascunho preservado,
> `?novo=1` sobre rascunho, botão, chave após 401 e atalho ampliado) e fechou em **450 Karma** (444 + 6), com gate
> `bash scripts/verify-premium.sh` full verde (backend **559 H2** inalterado + `package` + `tsc`/build). Sem
> backend/migration/dependência, rota nova ou arquivo de Tarefas/Admin/shell; a flag continua `false`. Spec
> `docs/specs/F1-T09-lancamento-rapido.md` §12/§12.8; decisões D263–D270; atalho global via `app-financas-nav` e
> data do servidor no rápido ficam com a F1-T10/owner.
>
> **F1-T09-mobile:** concluída em 2026-12-01 (modo autônomo, `organiza-ai`) — a aba **"+"** deixou de ser casca e
> virou o **lançamento rápido**: despesa, data de hoje e **pendente** (`pagoEm` nulo) na abertura, descrição com foco,
> valor em centavos, conta e categoria **lembradas só em memória** (por usuário, só ativas e da natureza, fallback
> para a única conta ativa; trocar a natureza reaplica a categoria lembrada daquela natureza), "Já foi pago" opcional.
> Escrita com `Idempotency-Key` **por sessão do formulário**, corpo com allowlist do contrato antes do `fetch`, trava
> de duplo envio, campos bloqueados durante o envio e `errors[]` por campo; 409/404/413/422/429 (`Retry-After`) e 401
> no `expire` com limpeza de chave/formulário/memória. "Ver lançamentos" e **"Usar formulário completo"** (abre a
> criação em branco na aba Lançamentos, sem transferir rascunho e sem storage). Lista e Resumo revalidam no foco por
> um contador em memória (sem cache). **590 testes Jest (48 suítes)** e `npm run verify` full verde. Rodada 1
> (D120–D124): recarga de contas/categorias no foco da aba "+" (rascunho e seleção preservados), memória limpa no
> logout/`expire` e pedido de formulário completo por usuário, `corpoDoLancamento` com allowlist, refoco real da
> descrição, feedback de sucesso anunciado e 6 lacunas de teste fechadas. **F1-T09 fica ✅** nas duas partes (API não
> se aplica).

> **F1-T10 (`-api`)** concluída em 2026-12-01 (modo autônomo) — **testes ponta a ponta do MVP**, **isolamento geral**
> e **checklist de release 4.0**. `FinanceiroE2EApiTests` percorre, por HTTP real no H2 e relógio fixo (29/11/2026),
> espaço pessoal + 36 categorias padrão → contas (replay de `Idempotency-Key` com `Location` e 422 divergente,
> `versao` 200/409) → receita/despesa paga e pendente → transferência (duas pernas) → ajuste → consulta com filtros/
> cursor → lote (`MARCAR_PAGO`/`MARCAR_PENDENTE` e 409 de versão) → histórico sem IP/UA → saldos (Corrente
> 344500/179500, Poupanca 50000/50000, Cartao 1500/1500; totais 396000/231000) → resumo (396000 ativo, arquivadas 0,
> previsto 231000, receitas 300000, despesas 176500, resultado 123500, raízes Moradia 128000 > Alimentação 45000 >
> Saúde 3500, próximas aluguel 30/11 e freela 05/12) → arquivamento do cartão (394500/229500 padrão; 396000/231000
> com arquivadas; resumo 394500 + 1500) → 409 de conta/categoria em uso e 204 de lançamento/transferência/ajuste/
> conta/categoria vazia → números finais (Corrente 392000/227000). `FinanceiroIsolamentoApiTests` prova, com dois
> espaços, que B recebe **404 idêntico ao inexistente** em conta, categoria (raiz/filha), lançamento, perna de
> transferência, histórico, lote (inclusive misto, atômico), grupo de transferência e ajuste, sem vazar nome/
> descrição/valor, com estado e trilha de A intactos, e que listas/consulta/saldos/resumo só trazem o próprio
> (inclui filtro `contaId`/`categoriaId` de outro espaço → 404). No PostgreSQL, `fluxoE2EIsolamentoSobRlsNoPostgreSQL`
> sobe a aplicação como `organiza_ai_app`, repete o fluxo (saldos 130500/128500; resumo 130500) e prova com o role
> restrito que contagem/`UPDATE` por id alheio afetam 0 linhas (`FORCE` + política). O checklist verificável
> `docs/financas/CHECKLIST-RELEASE-4.0.md` cobre versão/3.3.1, migrations V006–V013 na ordem (role/`GRANT` antes;
> V007 depois do backend), `ddl-auto=validate`, RLS/`FORCE`/roles `organiza_ai_app`/`organiza_ai_backup`, flag
> `false` e habilitação só após F1-T07-mobile (D231/D241), retenção/PII (DD-03/R16/F3-T07), privacidade/termos,
> tokens/CSP/LGPD, `--postgres` no CI e as dívidas/decisões do dono P1–P15 (R17/R18/R10/W10 entraram como P12–P15);
> R14/pinning e os gaps do
> `THREAT-MODEL-MOBILE.md` ficam revisados com dono `organiza-ai` (§10). Nenhum bug de produção revelado (duas
> expectativas do teste foram corrigidas ao comportamento documentado: previsto ancorado no hoje e filtro de conta/
> categoria alheio em 404). **3 testes H2 novos** (1 E2E + 2 de isolamento) e **1 PG**; **562 H2 verdes** (linha do
> Maven `Tests run: 608, ..., Skipped: 46`: 608 − 46 do PG; a contagem estática de `@Test` não é proxy confiável
> por anotações na mesma linha e execuções herdadas) e `--postgres` com **46 testes** compilados, todos ignorados
> no ambiente (Ryuk/Colima) — condição de merge no CI. **Rodada 1 de correções (D279):** 404 alheio exige `code`
> `NAO_ENCONTRADO` e é comparado por status/`code`/`message` com o id inexistente, sem nomes nem valores de A;
> caminho do dono com 200 antes do par de 404 (categoria/lançamento/transferência/ajuste) e `PUT` da transferência com
> `contaB1 → contaB2` (o mesmo corpo é aceito em B); ids de A no corpo de criação → 404 sem criar em B; a mesma
> `Idempotency-Key` cria 201 em A e em B; bloco de **centavos ímpares** (`123457`) com saldos/resumo exatos e trilha
> por `entidade`/`operacao` (2 pernas); PG com `code`/`message` e `@postgres.invalid`; checklist com **P12–P15**
> (R17/R18/R10/W10), supply chain (§6.6) e print da branch protection. Sem migration, dependência, contrato ou gate
> alterado, e sem arquivo de Tarefas/Admin/frontend (só o Javadoc da rota legada na produção). Spec
> `docs/specs/F1-T10-e2e-e-release.md`; decisões D271–D279. As partes `-web`/`-mobile` seguem pendentes e a tarefa
> fica 🟨.

> **F1-T10 (`-web`)** concluída em 2026-12-01 (modo autônomo) — **E2E de tela do MVP** e **checklist de release no
> web**. `financas-mvp.e2e.spec.ts` (8 cenários) usa as rotas lazy reais, os componentes reais e
> `HttpTestingController` (sem Playwright/Cypress): navegação com carga/erro/retry/vazio nas quatro telas; flag
> desligada → `/home`; conta criar (`Idempotency-Key`, corpo exato)/arquivar/excluir com foco no "Confirmar"; categoria;
> lista com sinais, **transferência consolidada** e ajuste; transferência e ajuste **criados pelo formulário**;
> histórico com antes/depois, `Escape` e retorno de foco; `Alt+N`, `?novo=1` (e `?novo=0` não), salvar; lote
> `MARCAR_PAGO` (corpo sem chave); 401 limpando listas/filtros/seleção sem storage (W4); saldos/resumo com valores
> exatos, arquivadas em bloco próprio e link do mês com `de`/`ate`. O roteiro manual `docs/financas/E2E-WEB.md`
> (W1–W22) cobre renderização/foco visível/leitor de tela/401 real/CORS/Storage do navegador e declara o que **não**
> foi automatizado. A §8 do checklist virou 8.1–8.12 (evidência × manual × dívidas dono/gatilho, P1–P15 preservadas).
> As duas dívidas da F1-T08 foram fechadas: foco após erro/retry no resumo (`tabindex="-1"` + `ViewChild`, foco no
> título no sucesso) e `[queryParams]` materializado/estável, com 3 testes de regressão. **12 testes novos** e **462
> Karma** (450 + 8 E2E + 3 resumo + 1 do wiring das rotas na rodada 1); gate `bash scripts/verify-premium.sh` full
> verde (backend H2 inalterado + `package` + `tsc`/build); sem backend/migration/dependência/CI e flag continua
> `false`. Spec F1-T10 §13; decisões D280–D285. **Rodada 1 da revisão/auditoria:** sem achado bloqueante/alto; a
> evidência foi corrigida (previsto do §4 do roteiro com `data=30/11` e os valores de hoje, W5 alinhado à RN-015,
> badge/par da transferência conferidos dentro da linha consolidada, spy de `Storage` antes da navegação e spec do
> wiring de `app.routes.ts`), o foco de Contas virou dívida no §8.11 e o build de produção do roteiro roda no
> ensaio. A data do rápido no fuso do espaço e as demais decisões do dono seguem no checklist §8.11.
>
> **F1-T10-mobile:** entregue em 2026-12-02 (modo autônomo, `organiza-ai`) — **E2E de tela do MVP** em
> `tests/financas-mvp-e2e.test.tsx` usando a **árvore real de `app/`** (`renderRouter('./app')`, sem recriar o mapa de
> rotas) e `fetch` mockado no envelope do contrato: seletor/flag → Resumo (valores do §12.2, sem somar blocos) →
> Contas (criação com `Idempotency-Key` e saldos realizado/previsto **distintos** do inicial, provando que vêm do
> servidor) → Categorias → Lançamentos (despesa/receita/transferência/ajuste, filtro, `cursor`, "Carregar mais", lote
> com `{id,versao}` sem `Idempotency-Key` e histórico sem IP/UA) → "+" (rápido) → Planejar; **401** no Resumo e na
> escrita do rápido, **409** na edição de conta e no lote, **flag desligada** e **deep link `/financas` sem sessão**
> (A7), com **storage zero**. Roteiro manual novo `docs/financas/E2E-MOBILE.md` (M1–M7: ATS/HTTPS, sem campo de
> servidor, cache HTTP, backup do iOS, app switcher/RA8, teclado/Safe Area/leitor de tela, Hermes/D7 e sessão/caches)
> **não executado** e marcado como pendência do dono. Fase dona dos gaps reatribuída no threat model (3.4, LGPD,
> mobile/segurança no build 4.0, F2). **597 testes Jest (49 suítes)** e `npm run verify` full verde. Rodada 1
> (D130–D133): §9.1 explicitamente **parcial** (Jest ≠ aparelho), fixture de saldos não derivável, `PUT` de conta com
> corpo completo validado antes do 409, `GET`/query exigidos no servidor falso, esperas de carregamento e título do
> 401 alinhado. **F1-T10 fica ✅** nas três partes; **§9.1 no aparelho, §9.2/§9.3 e §10 do checklist seguem do dono**.
>
> **F1-T11-api:** entregue em 2026-12-02 (modo autônomo) — **teto `2^53-1` (DD-05/P2)** no saldo inicial de conta:
> `LimiteCentavos.TETO_SEGURO` (9.007.199.254.740.991 centavos = R$ 90.071.992.547.409,91) vira o padrão de
> `@CentavosInteiros`, com `minimo` simétrico; `POST`/`PUT /api/financas/contas` recusam fora de
> `[-(2^53-1), 2^53-1]` com **400 `DADOS_INVALIDOS`** e `errors[saldoInicialCentavos]` (o serviço repete com
> `VALOR_INVALIDO`, defesa em profundidade) e o limite é **inclusivo** e devolvido/gravado sem truncar. Os tetos
> menores de lançamento/transferência/ajuste (R$ 100 bi) e o JSON numérico **não mudam**; **sem migration,
> dependência ou cliente**. Teste de propriedades com 1.000 `long` (aceita se e somente se dentro da faixa) e o
> cenário de estouro na leitura passou a semear o dado legado por SQL (a API não cria mais o estado). Correções da
> revisão/auditoria e evidência do gate na spec/`PROGRESS`; decisões D291–D298. **Web/Mobile não têm parte** (DD-05
> é regra da API). **566 testes H2** no `--backend` (rodada 1 da revisão somou mensagem padrão, os dois lados do
> serviço e idempotência; D299–D305) e gate full verde; `--postgres` segue no CI como condição de merge.
>
> **F1-T12-api:** entregue em 2026-12-02 (modo autônomo) — a **ferramenta do P4/DD-06**: `scripts/carga-financas.sql`
> insere **10 mil lançamentos** por SQL direto no banco do ensaio (uma transação, conta e 6 categorias `CARGA4.0`,
> contexto de RLS `app.usuario_id`/`app.espaco_id`, guarda de dono, quantidade 1..20000 e recusa da segunda
> execução), `scripts/carga-financas-limpar.sql` remove **só** o marcador `CARGA4.0` do espaço em contexto e
> `scripts/medir-p95-financas.mjs` faz login e mede p50/p95/p99 das **6 rotas de leitura principais** (contas,
> categorias, consulta, consulta com texto, saldos e resumo), com aquecimento, N repetições, limiar de 300 ms,
> `exit 1` acima do limiar, `--autoteste` offline, relatório JSON sem PII e **recusa de produção** (`organizaai.evox.net.br`),
> de `http://` remoto e de URL com caminho/credenciais. Runbook em `docs/financas/CARGA-E-P95.md`. O cenário
> `cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` exercita os mesmos arquivos no PostgreSQL 17 (carga → rotas →
> recusa → limpeza → isolamento por espaço). **Sem migration, dependência, código de produção, gate/CI ou cliente.**
> **A medição no ensaio é do dono (DD-06) e continua pendente** — o roadmap fica ✅ pela entrega da ferramenta, mas
> o P4 só é assinado com o número medido; `--postgres` segue condição de merge no CI.
> **Correções da rodada 1 da revisão (D316–D320):** o **bloqueante da RN-071** foi corrigido (20% das linhas são
> receita em `Salario`/`Reembolso`, 80% despesa, com as contagens exatas no teste PG), a evidência do `--postgres`
> passou a registrar que o gate **aborta em `skipped="0"`** (47) e que o cenário **ainda não rodou em ambiente
> algum** (primeira execução no CI), e o script/teste ganharam as robustezas de veredito, host com ponto final,
> `chmod 0600`, dono errado antes da limpeza, busca pelo conjunto e prova do 42501.
>
> **F1-T13-web:** entregue em 2026-12-02 (modo autônomo) — **CSP da SPA versionada e testada** (DD-08/P8) e
> **trechos de Nginx para o log sem query** (DD-07/P6). Em `docs/deploy/nginx/`: `csp-spa-bloqueio.conf` e
> `csp-spa-report-only.conf` (mesma política; produção × ensaio; no bloco `server` por causa da herança do
> `add_header`), `financas-log-sem-query.conf` (`log_format financas_sem_query`, contexto `http`, sem
> `$request`/`$request_uri`/`$args`/`$query_string`) e `financas-location-sem-query.conf` (`location ^~
> /api/financas/`, `access_log` dedicado, `proxy_pass` sem URI — query chega intacta ao backend). A verificação
> `scripts/verificar-csp-financas.mjs` (`cd frontend && npm run build && npm run build:verificar-csp`) confere os
> trechos, o build de produção (sem inline/origem externa) e **abre o `dist/` no Chrome headless sob a política de
> bloqueio**, com controle negativo (`default-src 'none'`) e report-only: **79 verificações, 0 falhas** (Chrome
> 158.0.8127.107) e prova por mutação (`script-src 'none'`, `$args`, diretiva extra/repetida, header comentado e
> `location` sem `^~`). Runbook em `docs/financas/CSP-E-NGINX.md`; §4/§7 do `DEPLOY-VM-NGINX.md` apontam os trechos.
> **Sem dependência, backend, banco, migration ou mudança de contrato**; a verificação **não** entrou no gate
> (D331). **Aplicar no Nginx e validar no ensaio (report-only → bloqueio), conferir `error.log` e os cinco headers
> é do dono** — P6/P8 do checklist seguem condição da janela. Decisões D328–D340.
> **Rodada 1 (revisão/auditoria, sem achado bloqueante/alto):** o verificador passou a exigir **exatamente** as 12
> diretivas (extra/repetida e `script-src-elem`/`script-src-attr` reprovam; `unsafe-inline` só em `style-src`; um
> header ativo por arquivo), os extratores ignoram linhas comentadas (`^add_header`/`^log_format`/`^location`), o
> `location` ganhou `^~` (precedência sobre `location ~`, com `nginx -T | grep 'location ~'` no runbook), o
> **residual do `error.log`** em 5xx/timeout/499 foi registrado na R21/P6, `$uri` documentado como decodificado/
> normalizado (sem log forging) e a validação pós-aplicação confere CSP + HSTS + nosniff + Referrer-Policy +
> Permissions-Policy; perfis do Chrome são limpos em `SIGINT`/`SIGTERM`. **79 verificações, 0 falhas** e mutação
> com **7 falhas**; gate full verde. Decisões D334–D340.
>
> **F1-T14-api:** entregue em 2026-12-02 (modo autônomo) — **backup cifrado com `age` + cópia externa diária no
> Backblaze B2 (API S3)** (DD-10). Em `docs/deploy/backup/`: `organiza-backup.sh` (dump `-Fc` com a role
> `organiza_ai_backup`, `pg_restore -l` + smoke de `espacos`/`contas_financeiras`/`lancamentos`, **cifra antes de
> sair da VM**, **apaga o dump em claro**, envia **só o `.age`** com `rclone`/S3, confere o tamanho remoto e poda o
> local em 14 dias no início de cada execução), `organiza-ai-backup.service` (oneshot root, `UMask=0077`,
> `ProtectSystem=strict`, `ReadWritePaths` só de backup/log, `TZ=America/Sao_Paulo`), `organiza-ai-backup.timer`
> (02:30, `Persistent`, atraso 300 s), `backup-env.example`, `rclone.conf.example` e `README.md`. O guia
> `docs/DEPLOY-VM-BACKUP.md` foi reescrito: chave do `age` gerada **fora da VM** (só a pública fica nela),
> bucket/application key, `--verificar`, códigos de saída, retenção local de 14 + lifecycle remoto, **teste de
> restauração do arquivo baixado** (`age --decrypt` na máquina do dono + `pg_restore --no-owner --no-acl` em banco
> isolado) e restauração real. **O dono de `/var/log/organiza-ai` (`organiza:organiza`) não é alterado** — só
> `/etc`/backups são root `0700`. Guarda estática `BackupCriptografadoTests` (**7 testes**, H2/gate, `--backend`
> **573 H2**) e mutação com **3 falhas** (envio em claro, `--passphrase`, chave privada no README), revertida.
> **Sem migration, API, cliente, dependência da aplicação ou mudança de gate.** **Instalar na VM, criar
> conta/bucket/chave, rodar o primeiro backup, baixar+restaurar e assinar o §2.1/§5.5 são do dono** — o R3 só
> fecha com essa evidência. Decisões D341–D350; **correções da rodada 1 (1 alto + 5 médios + baixos) em D351–D357**
> — log do backend intocado, smoke das três tabelas (script exige schema 4.0; 3.3.1 usa dump manual), poda cedo/um
> claro em falha, download com nome, `--no-owner --no-acl`, `--no-password`, `trap`, `unset` da senha, `100755`.
> **Rodada 2 (segurança, D358–D365):** application key **sem `deleteFiles`** + **Versioning/Object Lock** (condição
> de release), script só com `copyto` de um arquivo e **SHA-256** do `.age` (`*.sha256` 0600 + log, hash guardado
> fora da VM, `sha256sum -c` antes de decifrar); LGPD do B2 (operador/transferência internacional/14-30/exclusão não
> imediata/RIPD); restauração com `DELETE FROM sessoes`/`tentativas_login`, rotação de senhas e trigger/`GRANT`s da
> auditoria; recusa de `AGE_SECRET_KEY`/`AGE_IDENTITY`/identidades óbvias, destinatário `root:root` e fingerprint;
> unit endurecida (`CapabilityBoundingSet=`, `PrivateDevices`, `ProtectProc`, `ProcSubset`,
> `RestrictAddressFamilies`, `SystemCallFilter`, `RestrictNamespaces`, `LimitCORE`) com teste pelo valor efetivo.
> A instalação, o bucket/chave e a restauração continuam do dono; o **T8** fica parcialmente mitigado até lá.
>
> **F1-T15-web:** entregue em 2026-12-02 (modo autônomo) — **política de privacidade e termos com dados financeiros**
> (checklist 5.2a/5.2b) e **checklist de release atualizado com DD-04 a DD-11**. `/privacidade` passa a descrever contas,
> categorias, lançamentos, transferências/ajustes, a trilha (antes/depois/autoria) e a PII (IP/UA anonimizados em
> **6 meses**), finalidades/bases legais, retenção (conta enquanto existir; **14 dias local e até 30 remotos conforme
> o ciclo de vida**; exclusão não imediata com reconciliação), a exclusão de conta (espaço/trilha, DD-03) e a
> exportação (F3-T03, pedido pelo canal de contato até lá); corrige o "sem transferência internacional" ao declarar o
> **Backblaze B2** como operador do dump **cifrado**, com a chave privada fora do servidor. `/termos` inclui Finanças e
> o escopo da 4.0 (**sem banco, Open Finance, movimentação de dinheiro ou aconselhamento** — DD-11) e `/excluir-conta`
> lista os dados financeiros removidos. Inventário interno em `docs/privacy/data-inventory.md`; checklist com
> §5.2a/5.2b, §5.3 (DD-09), §5.5 (DD-10), §5.8 (DD-11), §7.1 e P1–P16 "Decidida (DD-xx)"; threat model §6/R1.
> **7 testes Karma novos** (5 da política/termos + 2 da exclusão) e **469 Karma** no total; gate full verde.
> **Sem API, banco, migration, dependência ou gate alterado.**
> **A revisão jurídica/base legal/RIPD e a assinatura (5.2b/§11) são do dono antes de ligar a flag.** Decisões
> D366+; a Fase 1 fica com **todas as tarefas ✅** (restam as ações do dono listadas no checklist).
>
> **F1-T15-web (correções da rodada 1 da auditoria, 2026-12-02):** **1 alto** fechado — a retenção pública deixou de
> prometer 6 meses para tentativas/login e registros do núcleo e passou a refletir o código (6 meses **só** para a PII
> da trilha financeira; tentativas removidas por e-mail na exclusão, autoria da auditoria administrativa anonimizada,
> sessões até expirar/revogar; R16/F3-T07). O **5.2a ficou aberto** e o **5.2b** ganhou `tentativas_login`,
> `auditoria_admin`, `sessoes`, DPA/cláusulas, região/país, art. 33, verificação de idade/DPO e instalação do backup.
> B2 "quando ativado"; "até 30 dias conforme o lifecycle" com 30 dias como condição de release; armazenamento
> local/XSS; inventário com `chaves_idempotencia` (24 h), observação/snapshot, logs do Nginx, sessões e backup em
> claro na falha de cifra; exclusão assistida (e-mail cadastrado, verificação, 15 dias, registro) e hint de
> minimização no formulário. **4 testes novos/473 Karma** e gate full verde. Spec §13; decisões D376–D382.

## Fase 2 — Planejamento (4.1)
| ID | Tarefa | API | Web | Mobile | Status |
|---|---|---|---|---|---|
| F2-T01 | Cartões: cadastro + cálculo de fatura (RN-030..032) | ● | ● | ● | ⬜ |
| F2-T02 | Compras no cartão e tela de fatura | ● | ● | ● | ⬜ |
| F2-T03 | Pagamento de fatura (RN-035) + limite disponível (RN-034) + concorrência (RN-102) | ● | ● | ● | ⬜ |
| F2-T04 | Parcelamento (RN-003, 036, 040..042) | ● | ● | ● | ⬜ |
| F2-T05 | Recorrência + job agendado (RN-050..052) — ADR de jobs antes | ● | ● | ● | ⬜ |
| F2-T06 | Edição "este / próximos / todos" | ● | ● | ● | ⬜ |
| F2-T07 | Orçamentos mensais + alertas (RN-060..062) | ● | ● | ● | ⬜ |
| F2-T08 | Metas (RN-063) | ● | ● | ● | ⬜ |
| F2-T09 | Contas a pagar/receber + lembretes (e-mail; notificação local no app com `expo-notifications`) | ● | ● | ● | ⬜ |
| F2-T10 | Fluxo de caixa projetado | ● | ● | ● | ⬜ |
| F2-T11 | Rateio, tags, anexos | ● | ● | ● | ⬜ |

## Fase 3 — Relatórios e dados (4.2)
| ID | Tarefa | API | Web | Mobile | Status |
|---|---|---|---|---|---|
| F3-T01 | Relatório por categoria + comparação mensal | ● | ● | ● | ⬜ |
| F3-T02 | Evolução mensal e patrimônio | ● | ● | ● | ⬜ |
| F3-T03 | Exportação CSV/XLSX/PDF (proteção contra CSV injection) | ● | ● | — | ⬜ |
| F3-T04 | Importação OFX/CSV + dedup + lotes desfazíveis + conciliação (RN-090, 091, 111) | ● | ● | — | ⬜ |
| F3-T05 | Regras de categorização automática | ● | ● | ● | ⬜ |
| F3-T06 | Centros de custo e projetos | ● | ● | ● | ⬜ |
| F3-T07 | LGPD: exportação dos dados financeiros e retenção da auditoria; integração com "Excluir conta" | ● | ● | ● | ⬜ |

## Fase 4 — Diferenciais
| ID | Tarefa | API | Web | Mobile | Status |
|---|---|---|---|---|---|
| F4-T01 | Compartilhamento familiar: convidar membros ao espaço, papéis DONO/EDITOR/LEITOR (ADR-0005) | ● | ● | ● | ⬜ |
| F4-T02 | Categorização por IA (com opt-out) | ● | ● | ● | ⬜ |
| F4-T03 | Multimoeda | ● | ● | ● | ⬜ |
| F4-T04 | Investimentos e patrimônio líquido | ● | ● | ● | ⬜ |
| F4-T05 | Open Finance via agregador (spike + ADR primeiro) | ● | ● | ● | ⬜ |
| F4-T06 | Resumo integrado no Início (tarefas + finanças) | — | ● | ● | ⬜ |
| F4-T07 | Carnê-leão (exportação) | ● | ● | — | ⬜ |

## Dívidas existentes que afetam o módulo (do `docs/DEV-STANDARDS-SCOPE.md`/`STACK` atuais)
| Dívida | Quando tratar |
|---|---|
| API sem versionamento por path (`/v1`) e sem OpenAPI | Antes do 4.0 público: documentar `/api/financas` em OpenAPI (decidir em ADR se versiona) |
| Sem Checkstyle/Spotless no backend; sem lint/Prettier no frontend | Tarefa própria antes da Fase 1 (a criar no roadmap) |
| Upgrade do Expo SDK (advisories de DoS) — P0 do 3.4 | Antes da F0-T04 no mobile |
| Migrations manuais | Manter o processo atual; reavaliar Flyway em ADR se o número de migrations crescer |
