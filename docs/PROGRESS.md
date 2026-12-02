# Progresso — Organiza Aí Web/Admin/API

_Última atualização: 2026-12-02_

> Modelo: `dev-standards/00-bootstrap/progress-template.md`. Lido no início de toda sessão e atualizado no fim
> (`/wrap-up`). Backlog: `docs/financas/ROADMAP-4.0.md`.

## Estado atual
- Fase/marco: **Fase 1 do módulo Finanças (MVP 4.0)**; versão 3.3.1-rc.2 (publicação pendente na branch
  `release/3.3.1`). A Fase 0 entregou a fundação (erros, flag, seletor, espaço, RLS, `Dinheiro`/idempotência/
  auditoria, componentes de dinheiro/data e threat model). A **F1-T01** entregou o primeiro CRUD financeiro
  (`contas_financeiras`, V009), a trilha de auditoria, o replay com `Location`, o expurgo das chaves e o rate limit
  das escritas na API, a **tela `/financas/contas`** no web e, na `F1-T01-mobile`, a mesma tela de contas no app
  (2026-12-01 — ver entrega abaixo). A **F1-T02** entregou
  `categorias_financeiras` (V010), o CRUD de dois níveis, o conjunto padrão de 36 categorias e a tela
  `/financas/categorias` no web e no app (`F1-T02-mobile`, ver entrega abaixo). A **F1-T03** entregou `lancamentos` (V011), o
  CRUD de receita/despesa com auditoria, a proteção de exclusão de conta/categoria em uso e o primeiro job agendado
  (expurgo de IP/UA após 6 meses); a tela `/financas/lancamentos` foi entregue na `F1-T03-web` e a `F1-T03-mobile`
  levou lista/formulário ao app (ver entrega abaixo). A **F1-T04** entregou transferências entre contas (`V012`) na API — par de pernas
  `TRANSFERENCIA`, edição/exclusão em unidade, idempotência, auditoria por perna e 422 na rota individual de
  lançamento; a **tela `/financas/lancamentos` ganhou o modo transferência** na `F1-T04-web` e a `F1-T04-mobile`
  levou o par consolidado ao app (ver entrega abaixo). A **F1-T05-api** entregou os saldos realizado/previsto por conta
  (`GET /api/financas/saldos`, RN-010..015) no backend, com o "hoje" no fuso do espaço, âncora da data do saldo
  inicial, transferência no sinal e totais das contas devolvidas; o **card de saldos na tela de contas** foi entregue
  na `F1-T05-web` e a `F1-T05-mobile` levou o mesmo card ao app (ver entrega abaixo). A **F1-T06-api** entregou a consulta paginada/filtrada da lista
  (`/consulta`, cursor keyset + busca), o histórico de alterações lido da trilha sem IP/UA e as ações em lote
  atômicas (marcar pago/pendente, mudar categoria, excluir), com teto explícito de 1.000 na lista legada; a
  **`F1-T06-web`** migrou a tela para a consulta (filtros + URL, "carregar mais", seleção/lote e diálogo de
  histórico) e a `F1-T06-mobile` levou consulta/filtros/lote/histórico ao app (ver entrega abaixo). A **F1-T07**
  entregou o ajuste de saldo na API
  (`POST/PUT/DELETE /api/financas/ajustes`, `tipo=AJUSTE` e `direcaoAjuste` na lista) e na tela de lançamentos
  (modo “Ajuste de saldo”, sinal pela direção, filtro e edição/exclusão pela rota própria), e a `F1-T07-mobile`
  levou o ajuste ao app (ver entrega abaixo). A **F1-T08-api** entregou o resumo financeiro do dashboard (`GET /api/financas/resumo`, RF-060): saldo
  das ativas + blocos das arquivadas, previsto do fim do mês, receitas × despesas do mês/resultado, despesas por
  categoria raiz e próximas contas pendentes (limite 10), reusando os saldos da F1-T05; a **`F1-T08-web`** entregou
  a tela `/financas/resumo` sobre esse contrato (só formatação, sem somar) e a `F1-T08-mobile` a mesma tela na aba
  Resumo do app (ver entrega abaixo). A
  **F1-T09-web** entregou o **lançamento rápido** na tela de lançamentos (`Alt+N`, `?novo=1` e o botão "Lançamento
  rápido" preparam despesa/data de hoje/pendente + conta/categoria lembradas em memória e foco na descrição; Enter
  salva pelo `ngSubmit`/`Idempotency-Key`; transferência/ajuste continuam no formulário completo) e a `F1-T09-mobile`
  (aba "+") também (ver entrega abaixo). A **F1-T10-api** entregou o **teste ponta a ponta do MVP** por HTTP no H2
  (`FinanceiroE2EApiTests`: espaço + 36 categorias padrão → contas com idempotência/`versao` → receita/despesa
  paga/pendente → transferência → ajuste → consulta/filtros → lote → histórico → saldos → resumo → arquivar/excluir,
  com valores exatos), o **isolamento geral** (`FinanceiroIsolamentoApiTests`: dois espaços, todas as rotas por id do
  outro → 404 idêntico ao inexistente, sem vazar valores e com estado/trilha intactos), um **cenário PG sob RLS**
  (`fluxoE2EIsolamentoSobRlsNoPostgreSQL` com a aplicação como `organiza_ai_app`) e o **checklist de release 4.0**
  (`docs/financas/CHECKLIST-RELEASE-4.0.md`, com R14/pinning e gaps mobile de dono `organiza-ai`); a `-web` foi
  entregue em 2026-12-01 e a `-mobile` em 2026-12-02 (E2E de tela do app + roteiro de aparelho — ver entrega abaixo).
  A **F1-T11-api** fechou o **teto `2^53-1`** do saldo inicial (DD-05/P2): 400 por campo na borda e no serviço,
  limite inclusivo e teste de propriedades (ver entrega abaixo).
  A **F1-T13-web** versionou e testou a **CSP da SPA** e os **trechos de Nginx** (DD-07/DD-08):
  `docs/deploy/nginx/` (report-only × bloqueio, `log_format` sem query e `location /api/financas/`) e
  `cd frontend && npm run build && npm run build:verificar-csp` — 79 verificações, build de produção aberto no
  Chrome sob a política (ver entrega abaixo).
  A **F1-T14-api** versionou o **backup cifrado com `age` + cópia externa diária no Backblaze B2 (S3)** (DD-10):
  `docs/deploy/backup/` (script, units, exemplos), o guia `DEPLOY-VM-BACKUP.md` reescrito e a guarda
  `BackupCriptografadoTests` (7 testes) — instalação e restauração do arquivo baixado são do dono. A **F1-T15-web**
  atualizou a **política de privacidade e os termos** com os dados financeiros, o backup externo/transferência
  internacional e o escopo da 4.0, listou os dados financeiros na exclusão de conta e aplicou **DD-04 a DD-11** no
  checklist de release; a **rodada 1 da auditoria** corrigiu o prazo de retenção do núcleo (6 meses só para a PII da
  trilha financeira), o B2 "quando ativado", o armazenamento local/XSS e completou o inventário — a revisão
  jurídica/RIPD (DPA/região/art. 33/R16) e a assinatura seguem com o dono.
  **O fechamento da fase depende do dono:** executar o roteiro de aparelho (§9.1), §9.2/§9.3/§10, `--postgres` no CI,
  **aplicar CSP/log no Nginx (ensaio → produção)**, **instalar o backup cifrado e restaurar um arquivo baixado**,
  **revisar a base legal/RIPD da política e assinar o checklist**.
- Funcionando: módulo Tarefas completo e Admin 1.0.
- Concluído: **F0-T01** — dev-standards **v2.0.0 como submódulo** nos dois repositórios (web/API no PR #15,
  mobile no PR #10 do `organiza-ai`), com `opencode.jsonc`, skills `ds-*`/`organiza-*`, agentes, comandos,
  gate e CI ajustados (ADR-0010); CI verde nos dois PRs.
- Concluída em 2026-11-28: **F0-T02** (API) — Problem Details em toda a API, `ErroDominio` no módulo,
  filtro/login/404 de recurso, BUG-01, ressalvas da revisão e hotfix de segurança do `AutorizacaoFilter`;
  gates `--backend` (98 testes H2) e `--postgres` (8 via Colima) verdes.
- Concluída em 2026-11-29 (modo autônomo): **F0-T03** (API) — flag `app.modulos.financas.habilitado` (padrão
  `false`, `MODULOS_FINANCAS_HABILITADO`), `GET /api/modulos` autenticado, 404 Problem Details em
  `/api/financas/**` com a flag desligada e testes de arquitetura (núcleo não importa `financas`, domínio puro);
  **120 testes H2 verdes**. Sem migration, sem dependência nova. Correções da revisão: 404 idêntico ao de rota
  inexistente (inclusive `Content-Type`, com controle fora do prefixo guardado), flag ausente/vazia/NBSP = `false`
  e valor inválido falha o boot, ids de módulo normalizados/validados no startup e `Cache-Control: no-store`.
- Concluída em 2026-11-29 (modo autônomo): **F0-T04-web** — `ModulosService` lê `GET /api/modulos` uma vez por
  sessão (falha fechada e timeout de 5 s), seletor "Tarefas | Finanças" no topo da sidebar só com a flag ligada,
  rota lazy `/financas` dentro do `AppShellComponent` com casca honesta, `financasGuard` redirecionando para
  `/home` com a flag desligada e preferência local do último módulo por aparelho; **73 testes frontend verdes**.
  Rodada de correções da revisão: host do seletor sem espaço/deslocamento com a flag desligada, estado limpo no
  `ngOnDestroy` do shell, preferência gravada no "Voltar para Tarefas", item Finanças na navegação inferior
  (≤980 px) e subscrições canceladas no `ngOnDestroy`.
- Concluída em 2026-11-29 (modo autônomo): **F0-T04-mobile** (repositório `organiza-ai`) — `ModuloProvider` lê
  `GET /api/modulos` **uma vez por sessão** (valores estáveis de `server`/`token`/`id`, sem reler em
  `updateProfile`), falha fechada em erro/5xx/timeout/corpo inválido e encerramento da sessão no 401; seletor
  "Tarefas | Finanças" no cabeçalho do Início só com `financas=true` (rótulo acessível de grupo e alvo de 48 px);
  `app/(main)/financas/` com abas próprias **Resumo | Lançamentos | + | Planejar | Perfil** (Perfil reaproveita
  `ProfileScreen`) e casca honesta sem dado fictício nem chamada a `/api/financas/**`; guard devolve para Tarefas
  com a flag desligada, carregamento neutro (não revela o módulo) e preferência `organiza-modulo-ativo`
  (`tarefas`/`financas`) por aparelho, sem sobrescrever escolha do usuário. **85 testes Jest (16 suítes)** e
  `npm run verify` full verdes (typecheck, lint, export Web/iOS/Android). Sem dependência nova, sem migration,
  sem cálculo financeiro; 5 abas e fluxos de Tarefas intactos. Upgrade do Expo SDK (P0 do 3.4) segue **pendente
  para o dono** — fora do escopo da spec F0-T04.
- Concluída em 2026-11-29 (modo autônomo): **F0-T05** (API) — `V006__financas_base.sql` com `espacos`
  (`dono_usuario_id` único, FK sem cascade) e `espaco_membros` (PK composta, `papel` com CHECK, FKs cascade),
  **sem RLS** (F0-T06 é a dona); tipos fixados por `@JdbcTypeCode` (`CHAR(3)`/`SMALLINT`) para o
  `ddl-auto=validate`; entidades/repositórios em `financas`; criação automática e idempotente do espaço pessoal
  em `GET /api/financas/espaco` (restrição única + transação própria + releitura com retry, testada com 6
  threads e com conflito real determinístico) e exclusão de conta cobrindo o espaço via interface
  `ExclusaoContaModulo` no núcleo, inclusive com a flag desligada; **144 testes H2 verdes** no gate `--backend`.
  `--postgres` não rodou no ambiente (Ryuk/Colima; 11 testes ignorados) — validação em PostgreSQL 17 **pendente**.
- Concluída em 2026-11-29 (modo autônomo): **F0-T06** (API) — RLS (ADR-0006): `V007__financas_rls.sql` com
  `ENABLE`/`FORCE ROW LEVEL SECURITY`, 4 políticas idempotentes por tabela (`espacos` por dono/associação —
  bootstrap por `app.usuario_id`; `espaco_membros` por `espaco_id`/`usuario_id`) e `GRANT` mínimo ao role
  `organiza_ai_app`; `ContextoEspacoRls` com `set_config(..., true)` na transação (no-op no H2, fail closed sem
  transação); criação do espaço e exclusão de conta usam o contexto; testes de isolamento com Testcontainers
  conectando **como o usuário da aplicação** (7 cenários herdados por `PostgresIntegrationTests`) e guarda
  estática da V007; guia de deploy com os dois usuários de banco e validação. **154 testes H2 verdes**;
  `--postgres` segue bloqueado pelo ambiente (18 testes ignorados: 11 + 7 de RLS) e é **pré-requisito do
  release**.
- Correções da auditoria/revisão da **F0-T06** (2026-11-29, mesma tarefa): vínculo de `espaco_membros` amarrado
  ao próprio usuário e ao dono do espaço (`UNIQUE`+`WITH CHECK`), `definirEspaco` confirma a associação e exige
  `definirUsuario` antes (A2); `DB_USERNAME` sem default e verificação de startup que falha com usuário
  superusuário/`BYPASSRLS`/dono (A1); `espacos` só o dono apaga/altera, com `app.transferencia_posse` para a
  exclusão de conta (M1/M3); `espaco_membros` sem `UPDATE` e default privileges só `SELECT, INSERT` (M2/M5);
  backup com role dedicada `BYPASSRLS` e consultas manuais sob `FORCE` documentadas; novo teste Spring+JPA
  conectado como `organiza_ai_app`. **161 testes H2 verdes**; `--postgres` agora executa 23 testes (11 + 11 de
  RLS + o Spring+JPA) e todos ficam ignorados no ambiente (Ryuk/Colima).
- Ajustes finais da re-revisão/re-auditoria (sem achado bloqueante/alto): transferência de posse com
  `saveAndFlush` (a marca da RLS vale para um espaço só — M1) e prova no H2 + cenário de marca errada no PG;
  `verify` de `definirTransferenciaDePosse` no teste de espaço compartilhado (B3); `ALTER DEFAULT PRIVILEGES` de
  `SELECT` para a role de backup e smoke test do dump com tabela financeira; runbooks de instalação/produção/Admin
  passam a usar `organiza_ai_app` (guard estático); ordem da janela corrigida (V006 → backend → V007); verificação
  de dono restrita ao schema `public` (B1); nota de DML como dono sob `FORCE` (0 linhas em silêncio); CAs marcados
  por onde foram provados. **163 testes H2 verdes**.
- Concluída em 2026-11-29 (modo autônomo): **F0-T07** (API) — base financeira. `Moeda`/`Dinheiro` em
  `financas.dominio` (centavos `long` + moeda, `Math.addExact`/`subtractExact`, **HALF_UP num único ponto**,
  parcelamento com sobra na 1ª parcela, rateio por maior resto, formatação pt-BR sem `double`); subclasses de
  `ErroDominio` (moeda, valor, divisão por zero, estouro, idempotência); `V008__financas_idempotencia_auditoria.sql`
  com `auditoria_financeira` (append-only) e `chaves_idempotencia` (PK `(espaco_id, chave)`), RLS `ENABLE`/`FORCE` e
  5 políticas por `app.espaco_id`, `GRANT` mínimo com `REVOKE UPDATE/DELETE/TRUNCATE` na trilha; idempotência por
  `Idempotency-Key` (`JsonFinanceiro` com hash canônico, `TransacoesIdempotencia` em `REQUIRES_NEW`,
  `IdempotenciaFinanceira` com replay/422) provada por rota de teste (replay, corpo divergente, ordem de campos,
  header inválido, chave por espaço e corrida de 6 threads); `Idempotency-Key` no CORS; `@Version` documentado.
  **204 testes H2 verdes**. `--postgres` executa **25 testes** e todos ficam ignorados (Ryuk/Colima) — validação em
  PostgreSQL 17 **pendente**.
- Correções da revisão da **F0-T07** (mesma tarefa): a operação entra no hash de idempotência (mesma chave em
  outra rota é 422, nunca replay silencioso; operações diferentes usam chaves diferentes), captura estreita da
  corrida (`CorridaIdempotenciaException`; unicidade do efeito não vira replay), `resposta JSONB NOT NULL` e
  `REVOKE TRUNCATE` também nas chaves, `VerificacaoUsuarioRls` com as quatro tabelas numa lista única, capacidade
  inicial do parcelamento limitada, decimais grandes em `BigDecimal` no hash e testes no limite de `long`.
  **204 testes H2 verdes**.
- Concluída em 2026-11-29 (modo autônomo): **F0-T08-web** — base dos clientes de dinheiro e data. Em
  `financas/dominio`: `formatarCentavos`/`lerCentavos` (centavos inteiros, `Intl` só para símbolo/agrupamento,
  leitura pt-BR + ponto decimal da RN-002, sem `parseFloat`/`toFixed`/arredondamento), `dataApiValida`/
  `formatarDataApi`/`lerDataApi`/`mascararData` (parse manual, sem `Date`/fuso) e `ProblemaApi`/`traduzirErroApi`
  (`message` só em 4xx, códigos conhecidos em pt-BR, `errors[]` → `campos` e 5xx/rede genéricos). Componentes
  standalone `app-campo-dinheiro` (CVA em centavos, máscara da direita para a esquerda, cola/backspace/enter,
  15 dígitos, `moeda`/`erro`/`invalido`, aria) e `app-campo-data` (CVA em `AAAA-MM-DD`, máscara `dd/mm/aaaa`,
  "Data inválida." no blur). **145 testes frontend verdes** (73 anteriores + 72 novos), build com o WARNING de
  budget já conhecido. Sem API, sem migration, sem dependência e sem alteração em Tarefas/Admin.
- Concluída em 2026-11-29 (modo autônomo): **F0-T08-mobile** (repositório `organiza-ai`) — `src/domain/financas/`
  com `formatarCentavos`/`lerCentavos` (centavos inteiros, sem `parseFloat`/`toFixed`/arredondamento, moeda
  normalizada com escala 2, teto de 15 dígitos), `formatarDataApi`/`lerDataApi`/`mascararData` (sem `Date`/fuso,
  bissexto manual) e `ProblemaApi`/`traduzirErroApi` (`message` só em 4xx, códigos conhecidos, `errors[]` →
  `campos` com protótipo nulo/limites/sanitização, 5xx genérico, `detail` nunca lido); parser genérico em
  `src/services/problem-details.ts`, consumido também pelo `request()` do núcleo (4xx apenas) sem acoplar
  `api.ts` ao módulo Finanças; campos `CampoDinheiro` (centavos, máscara, cola/backspace, seleção, negativo
  rejeitado na coleta) e `CampoData` (máscara, colagem, "Data inválida.", parcial preservada ao editar). **172
  testes Jest (21 suítes)** e `npm run verify` full verdes. Duas rodadas de correção: selecionar tudo + digitar
  no dinheiro entra em centavos (não 100×), data preenchida não é apagada no Backspace, colagem inválida/símbolo
  de outra moeda mantém o valor e `message` de 5xx não chega à UI. **Residuais não bloqueantes para a F1/F0-T09:**
  corpo de 5xx ainda lido por completo em `request()`, teto de itens inválidos em `errors[]`, `code`/`campos` em
  401/403/404 e `normalizeServer` morto (remover na 3.4).
- Concluída em 2026-11-29 (modo autônomo): **F0-T09** (API + Web) — threat model STRIDE do módulo em
  `docs/financas/THREAT-MODEL.md`, com fluxo de dados, ativos, tabela S/T/R/I/D/E rastreável ao código da fase
  (isolamento + `V007`/RLS/`FORCE`, bootstrap do espaço, `ContextoEspacoRls`, `organiza_ai_app` sem dono/`BYPASSRLS`
  e `VerificacaoUsuarioRls`, `Idempotency-Key` com hash por operação/replay/422/corrida, trilha append-only e PII
  IP/UA, retenção/expurgo, token do web em `localStorage`, flag/404, 405/415 da F1-T01, backup com `BYPASSRLS`,
  erro sem detalhe, exportação/IA/Open Finance futuras), 15 riscos aceitos com "revisar em", 8 itens de decisão do
  dono, seções Web e Mobile (mobile marcada como pendente de assinatura no `organiza-ai`) e a lista de testes
  existentes × faltantes com fase. Spec `docs/specs/F0-T09-threat-model.md` aprovada no modo autônomo. **Sem
  migration ou dependência nova**; gate completo verde (**204 testes H2 + 145 frontend**;
  `--postgres` segue pendente no ambiente).
- Correções da auditoria de segurança da **F0-T09** (2026-11-29, mesma tarefa): T1 rebaixada para `Parcial (R2)`
  porque a exclusão de conta apaga a trilha por `ON DELETE CASCADE` (decisão `SET NULL`/pseudonimização ×
  `RESTRICT` + expurgo e teste da cascata na F1/F4); IP da trilha limitado a **45** em `RequisicaoInfo` (era 64,
  `auditoria_financeira.ip` é `VARCHAR(45)`) com teste; riscos aceitos ganham **severidade** e **“aberto no
  lançamento 4.0?”** (R2/R3/R4 abertos com mínimo na F1-T01/F1-T10; R9 antecipado; R10–R13 com tarefa/data); novo
  `RlsCoberturaMigracoesTests` exige `ENABLE`/`FORCE`/política e presença na lista de startup para toda tabela com
  `espaco_id`; texto corrigido (401×404, `instance`, 13 `@Test`, CSP pendente, supply chain, lost update, autor
  `NULL` em espaço compartilhado). **209 testes H2 verdes**; sem migration/dependência e Tarefas/Admin intactos.
- Concluída em 2026-11-29 (modo autônomo): **F0-T09-mobile** (repositório `organiza-ai`) — revisão e assinatura da
  seção 8 (Mobile) em `docs/financas/THREAT-MODEL-MOBILE.md`: M1–M10 reclassificados contra o código e os testes
  reais (**nenhum promovido a `Mitigado`**; M1 e M10 ficaram `Parcial`), SM1–SM14 e riscos aceitos RA1–RA7, lacunas
  de teste com fase dona, itens do dono (linkar a assinatura no §8, ratificar R14, revisão humana antes do 4.0,
  upgrade do Expo SDK) e regra de manutenção. Achados altos da auditoria resolvidos corrigindo a **assinatura**
  (não o código, por ser tarefa documental): 401 nas chamadas diretas (SM10), backup do token no iOS (SM11/RA5),
  caches locais de plano/foco após logout/exclusão (SM12/RA6), guarda de build da origem (M10) e falha ao limpar
  sessão (SM14/RA7) ficam com a F1-T01-mobile/3.4/LGPD. **172 testes Jest (21 suítes)** e `npm run verify` full
  verdes; nenhum arquivo do web editado por esta parte (o §8 continua pendente até o link do dono).
- Concluída em 2026-11-29 (modo autônomo): **F1-T01-api** — primeiro CRUD de negócio do módulo:
  `V009__financas_contas.sql` (`contas_financeiras` com `tipo`, `saldo_inicial_centavos` (negativo permitido),
  `data_saldo_inicial`, `moeda`, `cor`, `icone`, `arquivado_em`, `@Version`, RLS `FORCE` com 4 políticas por
  `app.espaco_id`, `GRANT` mínimo e lista de startup); rotas `GET/POST/PUT/DELETE /api/financas/contas` e
  `/arquivar`/`/desarquivar` com DTOs validados, 201 + `Location`, idempotência com replay de headers, 409
  `CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`, 404 indistinguível entre inexistente/outro espaço; trilha
  `auditoria_financeira` (`AuditoriaFinanceiraService`, CRIAR/ALTERAR/EXCLUIR, antes/depois, IP/UA); rate limit de
  60 escritas/min por conta (429 `MUITAS_REQUISICOES` + `Retry-After`, DD-02); expurgo de `chaves_idempotencia`
  após 24 h no contexto do espaço (R9); `ModuloFinancasErrosResolver` fecha o 405/415 da flag (R7). Correções da
  revisão/auditoria (D18–D25): centavos estritamente inteiros na borda (decimal/string/fora do `long` → 400),
  `nome` sem controle/invisíveis (NFC, ao menos uma letra/número) e `icone` slug, `dataSaldoInicial` no ano
  0001–9999, `PUT` valida `moeda` (422 se divergente), `DELETE` concorrente vira 409
  (nunca 500) e ordem de deploy corrigida (role antes da V006/V008/V009; só V007 depois). **259 testes H2 verdes**
  (26 de `ContasFinanceirasApiTests`, 4 de concorrência real em `ContasFinanceirasConcorrenciaTests` com barreira,
  3 de flag, 2 de mapeamento, 4 de guarda estática, 6 de limite, 2 de limite HTTP, 1 de expurgo e 7 de
  `JsonFinanceiro`). `--postgres` executa **27 testes** e ficou **ignorado pelo ambiente** (Ryuk/Colima) — rodar
  `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`). Spec
  `docs/specs/F1-T01-contas-financeiras.md`; decisões em `docs/auto/DECISOES-F1.md` (D1–D25). Na entrega,
  **Web e Mobile ficaram pendentes** (`F1-T01-web`/`-mobile`); CA11/CA12 pendentes de CI.
- Concluída em 2026-11-29 (modo autônomo): **F1-T01-web** — tela **`/financas/contas`** consumindo o contrato da
  `-api`: lista ativas/arquivadas (`incluirArquivadas=true`, grupos no cliente) com valor em centavos formatado e data
  `dd/mm/aaaa`; formulário com `app-campo-dinheiro` + `app-campo-data` (F0-T08), **saldo inicial negativo por
  controle de sinal explícito** (o campo da F0-T08 só coleta magnitude) e prévia assinada; **`Idempotency-Key` por
  envio** reusada só na retentativa do mesmo payload e renovada após sucesso/alteração; `PUT` com a **`versao`** lida
  e 409 (`CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`) recarregando a lista e encerrando a edição; arquivar/desarquivar/
  excluir com confirmação; erros do Problem Details por campo e validação de UX espelhando a borda (nome sem
  invisíveis/`<`/`>`, centavos inteiros, data, cor `#RRGGBB`, ícone slug); cor/ícone preservados na substituição
  completa. **`/financas` redireciona para `contas`** (a casca da F0-T04 ficou sem rota). Arquivos:
  `financas/models/conta-financeira.ts`, `financas/services/conta-financeira.service.ts`,
  `financas/dominio/idempotencia.ts`, `financas/pages/contas/*`, `financas.routes.ts` e `dataHojeApi` em
  `dominio/data.ts`. Correções da revisão/auditoria (D37/D38): erro da data limpo no reset, foco no primeiro inválido
  e no "Confirmar", rótulos/aria de cor e ícone, `POST` preserva o formulário no 404/409, `bloqueado` nas ações,
  fallback da chave por `crypto.getRandomValues` (sem `Math.random`) e prova de que nada vai para
  `localStorage`/`sessionStorage` (W4). Rodada 2 (D39–D44): `writeValue` limpa o erro local também no descarte, foco
  devolvido ao "Excluir"/título da lista (`Escape` cancela), 401 reseta formulário e chave, ações bloqueadas durante a
  recarga com a mensagem de 409 preservada e W4 com exclusão confirmada e storages vazios. **200 testes frontend
  verdes** no gate `--frontend` (178 + 22); sem
  dependência, backend ou migration; nenhum arquivo de Tarefas/Admin/shell alterado. A parte `-mobile` continua
  pendente; a tarefa segue 🟨.
- Concluída em 2026-12-01 (modo autônomo): **F1-T01-mobile** (repositório `organiza-ai`) — primeira tela financeira
  de escrita no app: `app/(main)/financas/contas.tsx` como aba **oculta** (`href: null`, as cinco abas do ADR-0003
  intactas) alcançada pelo hub do **Planejar**, lista **Ativas/Arquivadas** (`incluirArquivadas=true`) com valor
  rotulado **"Saldo inicial"** (RN-010), data `dd/mm/aaaa` sem fuso e `—` para valor/moeda fora do contrato;
  formulário com nome, tipo, saldo inicial em centavos + **controle de sinal explícito** (o `CampoDinheiro` da
  F0-T08 coleta magnitude), `CampoData`, cor e ícone opcionais; **`Idempotency-Key` por envio** reusada só na
  retentativa do mesmo payload e renovada após sucesso/edição/422; `PUT` com a **`versao`** lida e 409/404
  recarregando a lista e encerrando a edição; arquivar/desarquivar/excluir com confirmação, 429 bloqueando pelo
  `Retry-After` real (inclusive nas ações), `errors[]` por campo e 401 delegando ao `expire` da sessão. Serviço em
  `src/services/financas.ts` valida cada item da resposta (id seguro/positivo, tipo do contrato, centavos, data,
  moeda ISO, timestamps) antes de virar estado. **Nenhum cálculo financeiro no cliente** e nada em
  `AsyncStorage`/`SecureStore` (teste negativo). **223 testes Jest (24 suítes)** e `npm run verify` full
  (typecheck, lint, export Web/iOS/Android) verde. Duas rodadas de revisão/auditoria (D10–D17): threat model
  atualizado (M4 `Mitigado` **só em Contas**, M3 `Parcial`, M5/SM8 → **risco aceito RA8**, sem dependência nova),
  acessibilidade do erro de `nome` (borda de inválido por prop aditiva no `Input`), validação de moeda/centavos e
  mensagens sem `Error.message` cru. **F1-T01 fica ✅** (três partes).
- Concluída em 2026-11-29 (modo autônomo): **F1-T02-api** — categorias financeiras com dois níveis e conjunto
  padrão. `V010__financas_categorias.sql` (`categorias_financeiras` com `natureza` `RECEITA/DESPESA`, `cor`,
  `icone`, `arquivado_em`, `@Version`, FK do pai `RESTRICT`, RLS `FORCE` com 4 políticas por `app.espaco_id`,
  único `(espaco_id, categoria_pai_id, nome, natureza)` e único parcial das raízes, `GRANT` mínimo);
  `GET/POST/PUT/DELETE /api/financas/categorias` e `/arquivar`/`/desarquivar` com `Idempotency-Key`/replay de
  `Location`, `versao` no `PUT`, 409 de duplicidade/conflito/subcategorias, 422 de natureza/nível, 404
  indistinguível entre inexistente/outro espaço e trilha `auditoria_financeira` (`CATEGORIA_FINANCEIRA`); o
  espaço nasce com **36 categorias padrão** (30 de despesa, 6 de receita) sem trilha, editáveis e sem recriação
  depois de excluídas; a exclusão de conta remove filhas e raízes antes do espaço. A rodada de revisão/auditoria
  acrescentou a FK composta `(espaco_id, categoria_pai_id)` + `UNIQUE (espaco_id, id)`, o `CHECK` de
  auto-referência e o índice de apoio; a detecção de constraint passou a exigir SQLState + nome (`23503`/`_fkey`,
  `23505` de nome); a chave de idempotência é validada antes de criar espaço/categorias; o `PUT` recusa
  `categoriaPaiId` `null` explícito numa filha; a semeadura usa um único `flush` explícito e falha fechado; e o
  arquivamento da raiz e a criação/desarquivamento de filha usam travas pessimistas (`PESSIMISTIC_WRITE` na
  raiz; `PESSIMISTIC_READ` no pai), sem filha ativa sob raiz arquivada.
  **306 testes H2 verdes** (17 de `CategoriasFinanceirasApiTests`, 5 de concorrência, 3 de flag desligada, 2 de
  mapeamento, 4 de guarda estática + 1 da FK composta, 5 do catálogo, 4 de detecção, 5 da semeadura e o caso de
  categoria no teste do rate limit). `--postgres` executa **30 testes** e ficou **ignorado pelo ambiente**
  (Ryuk/Colima) — rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`), onde ficam
  CA12/CA13 (pendentes de CI). Spec `docs/specs/F1-T02-categorias-financeiras.md`; decisões em
  `docs/auto/DECISOES-F1.md` (D45–D61). `-web` e `-mobile` pendentes; a tarefa segue 🟨.
- Concluída em 2026-11-29 (modo autônomo): **F1-T02-web** — tela **`/financas/categorias`** consumindo o contrato:
  lista em dois níveis agrupada por natureza (despesa → receita) com raízes e filhas na ordem do servidor,
  "Mostrar arquivadas" ligado por padrão e badge "Arquivada"; criação de raiz e de subcategoria (atalho na raiz que
  herda a natureza) com `Idempotency-Key` por envio, reuso seguro na retentativa e renovação quando os dados mudam;
  edição de nome/cor/ícone com a `versao` lida (409 sai da edição e recarrega); arquivar/desarquivar e exclusão com
  confirmação (foco no "Confirmar", `Escape` cancela, foco devolvido ao "Excluir" e ao título da lista); 401
  descarta o formulário e a chave pendente (W4). O `PUT` envia só `nome`/`cor`/`icone`/`versao` (natureza e nível
  são imutáveis e ficam de fora do corpo); o 409 `CATEGORIA_DUPLICADA` explica o nome reservado por categoria
  arquivada (fecha a pendência do reviewer #9/D60) e a sub-navegação `app-financas-nav` (Contas · Categorias) deixa
  a tela alcançável sem tocar no shell nem no menu de Tarefas. **234 testes frontend verdes** no gate `--frontend`
  (tsc + build; 200 anteriores + 34 novos: 5 do serviço, 2 da navegação, 25 do componente e 2 das rotas). Sem
  dependência, backend ou migration; `--postgres` não se aplica. A rodada 1 da revisão renomeou o componente para
  `CategoriasFinanceirasComponent` (colidia com a tela de Tarefas), devolveu o foco ao título do formulário depois
  de salvar e ao título da lista quando a exclusão falha, passou a contar subcategorias arquivadas ("N ativas · M
  arquivadas"), provou o bloqueio de editar/enviar durante a recarga (com mutação), só acrescenta o aviso de arquivada
  quando o `message` veio do servidor e cobriu `/financas/categorias` com a flag desligada. Spec §13; decisões
  D62–D71.
- Concluída em 2026-12-01 (modo autônomo): **F1-T02-mobile** (repositório `organiza-ai`) — tela de **Categorias** em
  dois níveis como aba oculta (`href: null`, cinco abas do ADR-0003 intactas) alcançada pelo hub do **Planejar**:
  agrupamento despesa → receita com raízes/filhas indentadas, "Mostrar arquivadas" **ligado por padrão** (selo e sem
  edição), criação de raiz ou subcategoria (pais só raízes ativas da mesma natureza, natureza herdada e travada),
  edição só de nome/cor/ícone com `versao`, arquivar/desarquivar e exclusão com confirmação; `PUT` **sem**
  `natureza`/`categoriaPaiId` (imutáveis). 409 `CATEGORIA_DUPLICADA` por campo com o aviso de nome reservado por
  categoria arquivada, `CATEGORIA_COM_SUBCATEGORIAS`/`CATEGORIA_ARQUIVADA` explicados, 409/404 encerrando a edição e
  recarregando, 429 pelo `Retry-After` real (envio e ações) e 401 delegando ao `expire` na carga, na escrita e na
  ação. Resposta da API validada no cliente (id seguro/positivo, natureza, pai ≠ id, cor, ícone, versão,
  timestamps), guarda de id antes do `fetch` e **nada em `AsyncStorage`/`SecureStore`** (teste negativo). **280 testes
  Jest (27 suítes)** e `npm run verify` full (typecheck, lint, export Web/iOS/Android) verde. Correções da rodada 1
  (D28–D33): confirmação de exclusão alinhada ao 409 real (arquivar subcategoria **não** libera a raiz), prova de
  ausência da `Idempotency-Key` fora do POST (contas e categorias), teste de 401 na carga (M1/SM10) e RA8 ampliado
  aos **nomes livres de categoria**. **F1-T02 fica ✅** (três partes).
- Concluída em 2026-11-29 (modo autônomo): **F1-T03-api** — lançamentos de receita/despesa com auditoria e o
  expurgo de PII da trilha. `V011__financas_lancamentos.sql` (`lancamentos` com tipo, descrição, valor em centavos
  `> 0`, moeda, data/`pago_em`, conta/categoria com **FK composta por espaço `RESTRICT`**, observação, `@Version`,
  RLS `FORCE`/4 políticas, `GRANT` mínimo, índice de expurgo e `UNIQUE (espaco_id, id)` em contas); CRUD
  `GET/POST/PUT/DELETE /api/financas/lancamentos` com `Idempotency-Key`/replay de `Location`, `versao` no `PUT`,
  409 de conta/categoria em uso/arquivada/concorrência, 422 de natureza/moeda, 404 indistinguível e trilha
  `LANCAMENTO_FINANCEIRO`. Exclusão de conta/categoria com lançamento → 409 (arquivamento como caminho); a exclusão
  de conta remove lançamentos → categorias → espaço. Limite de corpo 64 KB (413 `CORPO_MUITO_GRANDE`, **consumindo
  uma escrita da cota**), descrição 200/observação 2000 e guarda estática de log financeiro. **Primeiro job agendado**
  (DD-03/ADR-0012): IP/UA anonimizados após 6 meses por espaço, com `GRANT UPDATE (ip,user_agent)` + política de
  RLS restrita (a trilha continua append-only no resto). **351 testes H2 verdes** na primeira entrega; a rodada
  de correções da revisão (2026-11-29) adicionou o **409 do `DELETE` × edição** com barreira no repositório, o
  **trigger** `trg_auditoria_financeira_somente_pii` (a trilha só permite anular `ip`/`user_agent`), a **autoria
  técnica** amarrada a `app.usuario_id` nas políticas, o **expurgo um espaço por transação** (falha isolada,
  corte futuro recusado e bean do job condicionado à flag), o **teto de R$ 100 bi** por lançamento, `observacao`
  sem `<`/`>`, o **limite real de 64 KB para `chunked`** (filtro com o mesmo 413, consumindo cota) e a guarda de
  log por instrução multilinha incluindo o handler do núcleo; o índice global de expurgo na trilha foi removido
  (o `(espaco_id, ocorrido_em)` da V008 serve). A **segunda rodada** (2026-11-29) fechou os achados ALTOS: o
  trigger da trilha aceita `ator_usuario_id` → `NULL` na exclusão de conta (FK `ON DELETE SET NULL`) preservando
  a trilha do espaço transferido, e as políticas exigem as **duas** colunas de autoria no INSERT e no UPDATE
  (A1/A4); o `FormContentFilter` foi desligado e o `usuarioId` legado é lido só da query string (A2); o 413
  `chunked` consulta a cota e vira 429 quando esgotada (A3); a condição do job usa o parser da flag
  (`TRUE`/`" true "`), o trigger compara `to_jsonb` (cobre coluna futura), a guarda de log cobre
  `valorCentavos`/`getDescricao`/`logger` e as anotações `@Transactional` inertes foram removidas (A5–A8).
  A **verificação final de segurança** (2026-11-29) fechou um IDOR que a A2 deixou aberto: um `usuarioId` enviado
  no corpo `application/x-www-form-urlencoded` não aparecia no filtro e virava `@RequestParam` em rotas legadas de
  Tarefas (`POST /api/tarefas/{id}/restaurar`). O `AutorizacaoFilter` passou a recusar form em escrita com **415
  `MIDIA_NAO_SUPORTADA`** depois do 401/RBAC e antes do controller, só pelo cabeçalho. A rodada final do
  `security-auditor` mostrou que a regra ainda deixava dois ALTOS: **multipart/form-data** também popula
  `@RequestParam` e um `Content-Type` malformado (`application/x-www-form-urlencoded;=x`) escapava do
  `parseMediaType`. A regra virou uma **allowlist JSON**: toda escrita com corpo (`Content-Length > 0` ou
  `Transfer-Encoding`) sob `/api/**` exige base `application/json`; form, multipart, `text/plain`, cabeçalho
  ausente/malformado → 415 `MIDIA_NAO_SUPORTADA` ("Envie o conteúdo como application/json.", `Accept:
  application/json`), sem ler o corpo; JSON `charset`/`chunked` e escrita sem corpo seguem. A regressão cobre
  Tarefas (form, multipart e mídia malformada) e o mesmo vetor em Hábitos/Categorias. Na mesma rodada, o expurgo
  teve os métodos internos tornados **package-private** (sem caminho transacional externo), o teste PG passou a
  exercitar o caminho público `expurgar(corte)` com dois espaços, idempotência e falha simulada isolada, e um novo
  cenário PG prova a anulação de `ator_usuario_id`/`criado_por`/`atualizado_por` pela FK **sob RLS com o role
  restrito**, preservando conteúdo e o outro espaço. A autoria amarrada ao usuário do contexto fica registrada
  como consequência consciente da **F4-T01** (um `EDITOR` não edita lançamento do `DONO` até a política por
  papel/membro). **394 testes H2 verdes** (25 de `LancamentosFinanceirosApiTests`,
  1 de concorrência, 1 de exclusão concorrente, 3 de flag, 2 de mapeamento, 7 da guarda da V011, 3 de
  propriedades, 2 de expurgo, 4 de unidade do expurgo, 2 do job, 7 da guarda de log, 7 de payload/limite, 5 do
  filtro chunked, 1 da cota chunked, 7 do parser/allowlist do filtro, 8 do filtro de autorização, 12 de Tarefas/
  Premium, 4 de exclusão de espaço e 9 de `RlsCobertura`) e **234 testes Karma**; `--postgres` executaria os
  **36 testes PG** (17 do fluxo + 19 da base RLS) e ficou ignorado no ambiente (Ryuk/Colima) — rodar no CI/Docker
  (job `web-postgres`); CA14 pendente de CI. Spec `docs/specs/F1-T03-lancamentos.md`; decisões D72–D107 em
  `docs/auto/DECISOES-F1.md`. Na entrega, `-web` e `-mobile` ficaram pendentes; a `-web` foi concluída na sequência
  (§13) e a `-mobile` segue pendente; a tarefa segue 🟨.
- Concluída em 2026-11-29 (modo autônomo): **F1-T03-web** — tela **`/financas/lancamentos`** consumindo o contrato
  da spec §8: carga conjunta de lançamentos + contas + categorias (`incluirArquivadas=true`), lista na ordem do
  servidor com valor em centavos assinado pelo tipo (`+` receita/`-` despesa), data `dd/mm/aaaa`, conta, caminho da
  categoria, status pago/pendente e badges de arquivadas; formulário com tipo, descrição, valor
  (`app-campo-dinheiro`), data (`app-campo-data`), conta, categoria filtrada por natureza e observação, com
  **pago/pendente por `pagoEm`**, `Idempotency-Key` por envio (reuso na retentativa e renovação após sucesso/
  alteração/401), `PUT` com a `versao`, 409/404 saindo da edição e recarregando, 401 resetando, aviso de **RN-014**,
  conta/categoria arquivada não oferecida para novo (a já usada permanece editável), limite de centavos até R$ 100 bi,
  erros por campo do Problem Details, foco/aria e W4 no padrão das telas anteriores. A nav do módulo ganhou
  **Lançamentos** e a rota é lazy/protegida (`/financas` continua abrindo contas). As telas de contas/categorias
  ganharam teste de regressão do 409 `CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`. **283 testes Karma verdes**
  no gate `--frontend` (234 + 49) e **gate completo verde** (backend 394 H2 + package + tsc/build + Karma);
  `--postgres` não se aplica. Sem dependência, backend ou migration; Tarefas/Admin/shell intactos. Na rodada 1 da
  revisão, formulário e títulos passaram a ficar montados durante a recarga (foco real após salvar/excluir, provado
  com `Subject`), o aviso de categoria foi corrigido/testado, o aviso de conta só aparece sem conta selecionável e o
  `<form>` ganhou `autocomplete="off"`; A1/A2/A5/A6/A7 foram registrados. Spec §13; decisões D108–D116.
- Concluída em 2026-12-01 (modo autônomo): **F1-T03-mobile** (repositório `organiza-ai`) — a aba **Lançamentos** já
  existente (sem sexta aba) passou a listar na ordem do servidor (valor com sinal de exibição do tipo, data pt-BR,
  conta, caminho da categoria e pago/pendente por `pagoEm`) e a criar/editar/excluir receita/despesa com
  `Idempotency-Key` por envio, `versao` no `PUT`, categoria filtrada pela natureza, "Já foi pago" traduzido em
  `pagoEm` (hoje/nulo, preservando a data existente na edição), aviso de **RN-014** e conta/categoria arquivada só na
  edição do lançamento que já a usa. 409/404 encerram a edição e recarregam; 422/413/429 pela `message` sanitizada
  (429 com `Retry-After` real); 401 delegando ao `expire` na carga, escrita e exclusão. Rodada 1: formulário
  **bloqueado durante o envio** (evita perder edição e duplicar), **chave por sessão do formulário** (fechar/reabrir
  gera chave nova — também em Contas e Categorias), pull-to-refresh desligado com o formulário aberto e falha fechada
  explícita para `TRANSFERENCIA`/`AJUSTE` (D35/D44). Resposta validada no cliente e **nada em
  `AsyncStorage`/`SecureStore`** (teste negativo). **349 testes Jest (30 suítes)** e `npm run verify` full
  (typecheck, lint, export Web/iOS/Android) verde. Dívidas registradas: a flag `false` até `F1-T04-mobile`/
  `F1-T07-mobile` removerem a falha fechada dos tipos novos e a lista em `ScrollView` sem virtualização é da
  `F1-T06-mobile`. Decisões D34–D45. **F1-T03 fica ✅** (três partes).
- Concluída em 2026-11-29 (modo autônomo): **F1-T04-api** — transferências entre contas com o par na mesma
  transação. `V012__financas_transferencias.sql` acrescenta a `lancamentos` `grupo_transferencia_id UUID` e
  `direcao_transferencia`, amplia o CHECK do tipo para `TRANSFERENCIA` e cria as constraints do par (exige grupo/
  direção/conta, sem categoria; grupo/direção nulos fora do tipo; `SAIDA`/`ENTRADA`) e o índice único parcial
  `(espaco_id, grupo, direção)` — sem tabela, política ou `GRANT` novo. `POST/PUT/DELETE
  /api/financas/transferencias` com `Idempotency-Key`/replay, `versao` das duas pernas (409 de concorrência),
  mesma conta → 422 `TRANSFERENCIA_MESMA_CONTA` no `contaDestinoId`, moedas diferentes → 422 `MOEDAS_DIFERENTES`,
  conta de outro espaço → 404, conta arquivada → 409 (manter a histórica na edição é permitido) e trilha
  `LANCAMENTO_FINANCEIRO` CRIAR/ALTERAR/EXCLUIR **por perna** com `grupoTransferenciaId`/`direcaoTransferencia`.
  A lista de lançamentos expõe os campos do grupo (aditivo) e a rota individual recusa perna de transferência com
  422 `TRANSFERENCIA_EM_PAR` (nunca perna órfã). Provas: duas pernas consistentes com soma assinada zero para 200
  valores aleatórios (**propriedades**), rollback da 2ª inserção com spy no repositório, dois `PUT` concorrentes
  200/409, idempotência/replay, isolamento por espaço, flag desligada e guardas estáticas da V012. **423 testes H2
  verdes** no gate full (backend + **283 Karma** + Admin + `package`); `--postgres` pendente no ambiente
  (Ryuk/Colima) com os cenários de RLS/constraints escritos — condição de merge no CI (`web-postgres`). Spec
  `docs/specs/F1-T04-transferencias.md`; decisões D117–D126 em `docs/auto/DECISOES-F1.md`. `-web` e `-mobile`
  pendentes; a tarefa segue 🟨. Na rodada 1 da revisão, a defesa de entrada foi extraída para `CamposLancamento`,
  `TransferenciaResponse` exige a mesma versão nas duas pernas (sem `Math.max`), o `PUT` confere a versão antes das
  demais validações (409 na sessão velha), a trilha é asserida por perna/direção, o replay não tem `Location`, o
  CA-limite cobre `-1`/`-teto`, os Javadocs foram corrigidos e a §3.1 do deploy passou a listar a V012 com guarda
  ordenada (D127–D132).
- Concluída em 2026-11-29 (modo autônomo): **F1-T04-web** — modo **Transferência** na tela
  `/financas/lancamentos` (origem/destino/valor/data/pago-pendente/descrição; sem categoria/observação), com
  `Idempotency-Key` por envio, `PUT/DELETE` pela unidade (`grupoId`) e a `versao` das duas pernas; tipo travado na
  edição e não oferecido ao editar um lançamento comum. A lista consolida as duas pernas em **uma linha** neutra
  (`Origem → Destino`, sem sinal), classifica o par em `completa`/`parcial`/`divergente` (perna faltando × versões
  diferentes/perna repetida, com textos próprios e somente leitura), avisa moedas diferentes e mostra o 422 de mesma
  conta no `contaDestinoId`. Contas arquivadas só na edição das já usadas; foco/W4 no padrão das telas anteriores.
  Arquivos: `models/transferencia.ts`, `services/transferencia.service.ts`, `dominio/transferencias.ts` (+ specs),
  `pages/lancamentos/*` e fixtures das specs existentes. **313 testes Karma verdes** no gate `--frontend`
  (283 + 30) e **gate completo verde** no HEAD de código `a5c7d0f` (backend **423 H2** + package + tsc/build +
  Karma), build com o WARNING de budget já conhecido; sem dependência, backend ou migration; Tarefas/Admin/shell
  intactos. Spec §12; decisões D133–D148. Na rodada 1 da revisão, o foco passou a ir ao campo marcado pelo servidor
  (e ao aviso focável quando não há campo), o par ganhou `parcial` × `divergente`, os botões da transferência ganharam
  descrição + contas + data no nome acessível, a cobertura fechou o 409 do `DELETE`/o 422 `MOEDAS_DIFERENTES` e o
  `Content-Type` JSON, `readonly tipos` saiu e o risco da chave de idempotência só em memória foi registrado (W12,
  dono F1-T06/F1-T10). A primeira execução full falhou em `AdminApiTests` (login 401, fora do diff) e as reexecuções
  `--backend`/full passaram — flake de ambiente registrado em D147.
- Concluída em 2026-12-01 (modo autônomo): **F1-T04-mobile** (repositório `organiza-ai`) — modo **Transferência** no
  formulário da aba Lançamentos (origem/destino/valor/data/pago-pendente/descrição, sem categoria/observação),
  `Idempotency-Key` por sessão do formulário, `grupoId` (UUID) validado antes do `fetch`, `PUT`/`DELETE` pela unidade
  com a `versao` das duas pernas e tipo travado na edição. A lista consolida as pernas em **uma linha** neutra
  (`Origem → Destino`, valor sem sinal), classifica `completa`/`parcial`/`divergente` e só permite editar/excluir no
  par completo (guarda também na função); mesma conta barrada no cliente e no 422 do `contaDestinoId`, aviso de
  moedas diferentes, contas arquivadas só na edição das que já são usadas. 409/404 encerram a edição e recarregam;
  413/429/401 no padrão (401 no `expire`). A **falha fechada de `TRANSFERENCIA` saiu**; `AJUSTE` continua até a
  `F1-T07-mobile` (flag `false`). **397 testes Jest (33 suítes)** e `npm run verify` full (typecheck, lint, export)
  verde. Rodada 1: guarda de par completo na exclusão, 401 na exclusão/413/409 `CONTA_ARQUIVADA` cobertos, evidência
  do threat model rastreável e limpeza explícita de estado na troca de sessão. Decisões D46–D56. **F1-T04 fica ✅**
  (três partes).
- Concluída em 2026-11-30 (modo autônomo): **F1-T05-api** — leitura autoritativa de saldo (RF-012):
  `GET /api/financas/saldos` (somente leitura) devolve por conta o **realizado** na data pedida (RN-010) e o
  **previsto** na mesma data, ancorado no realizado do **hoje do fuso do espaço** (RN-011/RN-080), mais os totais das
  contas devolvidas (RF-060). `data` opcional `AAAA-MM-DD` (vazio/ausente = hoje, inválida → 400 `VALOR_INVALIDO`
  com `errors[data]`) e `incluirArquivadas` (RN-015: arquivada fora da lista/total por padrão; pedida, entra na lista
  e no total). `financas.dominio` ganhou `MovimentoSaldo`/`CalculadoraSaldo` (referência sobre movimentos +
  `compor` usado pelo serviço, comparados em teste); `SaldoFinanceiroService` aplica a RN-012 (`SinalLancamento`
  fechado, transferência por direção), a RN-014 (âncora dupla: competência e `pagoEm` na data inicial) e faz no
  máximo 3 agregações indexadas por conta, sem carregar lançamentos. Sem migration, entidade, trilha, idempotência
  ou dependência; nenhum arquivo do núcleo/Tarefas/Admin/shell/frontend. **469 testes H2 verdes** (464 da entrega +
  5 da rodada 1: 1 HTTP de relógio passado/futuro, 1 HTTP de moeda divergente no banco, 2 unitários de dado
  corrompido e 1 de arquitetura do DTO) e **gate
  full verde** (Karma 313); `--postgres` executou os **40 testes PG** (2 novos: fluxo/isolamento e agregação sob RLS
  com o role restrito) e ficaram **ignorados no ambiente** (Ryuk/Colima), condição de merge no CI (`web-postgres`)
  junto do CA-isolamento. Spec `docs/specs/F1-T05-saldos.md`; decisões D149–D164 em `docs/auto/DECISOES-F1.md`.
  `-web`/`-mobile` pendentes; a tarefa segue 🟨.
- Correções da revisão/auditoria da **F1-T05-api** (rodada 1, 2026-11-30): `Clock` virou bean injetado e H2/PG usam
  `RelogioAjustavel` (previsto determinístico, teste com relógio fixo em 2025/2027); moeda da conta divergente e
  `dataSaldoInicial` nulo falham alto antes da consulta (500, nunca 422); DTO montado em `SaldosResponseMapper`
  (pacote `service`, `dto` sem dependência de serviço, provado por teste de arquitetura); comparação agregada
  inclui transferência (uma perna por conta); borda do total com perna em conta arquivada e fator
  "contas × consultas" registrados para a F1-T08. Nenhum teste enfraquecido; Tarefas/Admin intactos.
- Verificação final da **F1-T05-api** (2026-11-30): estouro aritmético de valor **gravado** na leitura
  (`Long.MAX_VALUE` + receita de 1 centavo) deixou de vazar 422 e vira 500 `ERRO_INTERNO` com `correlationId`, sem
  ecoar valores; a conversão usa `falhaAlta` com o erro original **suprimido** (o Spring casa handler pela cadeia de
  causas, então um `ErroDominio` como causa voltava 400/422 — o mesmo furo existia na moeda corrompida do D160,
  agora coberto por HTTP). O teto do saldo inicial **não** foi aplicado: fica com **F1-T10/owner** (D165).
  `RelogioAjustavel` documenta que a suíte não pode rodar em paralelo e o campo virou `volatile`. Nenhum teste
  enfraquecido; Tarefas/Admin intactos.
- Concluída em 2026-11-30 (modo autônomo): **F1-T05-web** — o card **Saldos** em `/financas/contas` consome
  `GET /api/financas/saldos` e mostra data de referência, "Ver saldo", "Hoje", `incluirArquivadas`, os totais
  realizado/previsto **do servidor** e "Realizado · Previsto" em cada conta. A primeira carga omite `data` e o campo
  recebe o `hoje` devolvido pelo servidor (RN-080); a data aplicada é separada da digitação e as recargas pós-escrita
  usam a última data. Erro dos saldos independente da lista com retry, `errors[data]` no campo, `—` para valor não
  seguro e nenhum valor em storage (W4). Sem backend/migration/dependência/rota nova. **325 testes Karma verdes**
  (313 + 12: 3 do `SaldoFinanceiroService` e 9 do componente) e gate full verde. Spec §13; decisões D166–D173.
- Concluída em 2026-12-01 (modo autônomo): **F1-T05-mobile** (repositório `organiza-ai`) — card de **Saldos** na tela
  de Contas: primeira carga **sem `data`** e campo com o `hoje` do servidor, "Hoje" reconsulta sem `data`, "Ver saldo"
  aplica a data digitada; `incluirArquivadas` sob demanda (bloco das arquivadas fora do total padrão, RN-015);
  realizado/previsto por conta e os dois **totais literais do servidor** (nenhuma soma no cliente, provado com total
  incoerente com as linhas), `—` só para valor/moeda fora do contrato; erro dos saldos independente da lista com
  retry próprio, `errors[data]` só no campo e recarga após escrita de conta/"Atualizar". Rodada 1 (D65–D69): digitação
  parcial da data preservada na primeira resposta, `Hoje` deixa de fixar a data nas recargas de fundo (virada do dia),
  resposta fora de ordem descartada, valores ocultos enquanto a consulta corre e erro de `data` sem duplicação.
  **425 testes Jest (36 suítes)** e `npm run verify` full (typecheck, lint, export) verde. Sem dependência, backend ou
  migration. **F1-T05 fica ✅** (três partes). Spec §13; decisões D57–D69.
- Correções da revisão/auditoria da **F1-T05-web** (rodada 1, 2026-11-30): **data pedida** (`dataSolicitada`) é
  gravada no início de cada consulta e usada no retry, no checkbox de arquivadas, no "Atualizar" e nas recargas
  pós-escrita; a data da resposta fica só no rótulo (D174). A primeira carga não apaga a data digitada (campo
  pristine), a resposta de saldos passa por validação de shape e cai no erro genérico com retry (D175), os totais
  ficam em região viva persistente com `aria-busy` na seção, a dica fala em contas **incluídas no saldo** e moeda
  válida sem escala 2 (ex.: JPY) exibe `—` (D177). `data`/`incluirArquivadas` **não** foram para a URL: dono
  F1-T06 (D176). **334 testes Karma verdes** (325 + 9 do componente); gate full verde; nenhum teste enfraquecido;
  Tarefas/Admin intactos.
- Correções da revisão/auditoria da **F1-T06-api** (rodada 1, 2026-11-30): item nulo no lote virou 400
  `DADOS_INVALIDOS` com `errors[itens[i]]` (`@NotNull` no elemento + guarda no serviço, sem NPE e sem consumir
  cota por item); o contrato de erro do lote ficou `DADOS_INVALIDOS` para bean validation e `VALOR_INVALIDO` para
  regra do serviço, com teste de código único; histórico valida `limite`/`cursor` **antes** do 404 e
  `ocorridoEm` é provado como ISO-8601; `GET/PUT/DELETE` no caminho literal do lote agora são 405 (não 400 do
  `/{id}`); a última página cheia e o acento negativo (`almoco` × `Almoço`) ganharam teste; a corrida real do
  `@Version` no flush foi provada com `TransactionTemplate` (409 sem efeito/trilha); a rota legada anuncia
  `Deprecation: true` e ignora query; `LimitesConsulta` unificou 50/100 e o `LIMITE_PADRAO` morto saiu; D187/spec
  §9 corrigidos (`PageRequest(0, 1001)`, sem `COUNT`/`countByEspacoId`). N+1 do lote (F1-T08), busca sem rate
  limit de leitura (F1-T10), cursor forjável sem vazamento/ids globais do histórico (F4) e XFF (R5) registrados;
  `--postgres`/CA13 segue condição de merge no CI. Nenhum teste enfraquecido; Tarefas/Admin intactos.
- Concluída em 2026-11-30 (modo autônomo): **F1-T06-web** — a tela `/financas/lancamentos` passou a consumir
  `GET /api/financas/lancamentos/consulta` com filtros de período/conta/categoria/status/tipo/texto e cursor
  keyset, "Carregar mais" sem repetir itens e recarga da primeira página depois de qualquer escrita. Os filtros
  estruturados ficam na URL (o texto de busca fica só em memória — D196/W4); voltar/avançar aplica a URL sem
  recarga dupla. Seleção múltipla só de lançamentos simples (transferência é uma unidade em par), teto de 100,
  "marcar pago/pendente", "mudar categoria" apenas com uma natureza e "excluir" com confirmação; o lote atômico
  envia `{id, versao}` sem `Idempotency-Key`, mostra `afetados` e trata 409/404 (limpa/recarrega), 429 (mantém +
  `Retry-After`), 422 (campo `categoriaId`) e 400/5xx com foco no erro. Diálogo de **histórico** acessível por
  lançamento/perna de transferência, com antes/depois, autor, `Escape`/trap de Tab/retorno de foco e **sem
  IP/UA**; a leitura não grava trilha. O `listar()` legado saiu do serviço do web (a rota antiga continua na API
  para o app até F1-T10) e nenhum arquivo de backend/migration/Tarefas/Admin foi tocado. **365 testes Karma
  verdes** (334 + 31) e gate full verde; `--postgres` não se aplica. Spec §13; decisões D196–D203. A parte
  `-mobile` continua pendente; a tarefa segue 🟨.
- Correções da revisão/auditoria da **F1-T06-web** (rodada 1, 2026-11-30): trap de Tab do histórico agora trata
  título/foco externo como "antes do primeiro" (e escuta no documento); voltar/avançar preserva o texto em memória
  e a URL inválida é canonicalizada uma vez com `replaceUrl`; 404 com conta/categoria do link descarta o recorte,
  recarrega uma vez e avisa; histórico de perna sem `grupoId` fica desabilitado com nome acessível; `errors[]` de
  409 do lote sobrevive à recarga; `camposDoHistorico`/moeda calculados uma vez por evento (`@let`); 401 em leitura
  limpa listas/seleção/histórico e fecha o diálogo; `Retry-After` é numérico e limitado a 0–3600. O texto de busca
  continua fora da URL, mas a consulta `?texto=` pode ir ao access log: **risco aceito R21** (D204), dono
  infraestrutura/F1-T10. **376 testes Karma verdes** (365 + 11) e gate full; nenhum teste enfraquecido, Tarefas/Admin
  intactos. Spec §13; decisões D204–D214.
- Concluída em 2026-12-01 (modo autônomo): **F1-T06-mobile** (repositório `organiza-ai`) — a lista de Lançamentos
  migrou para `GET /api/financas/lancamentos/consulta` (limite 50, cursor keyset opaco) em **`FlatList` virtualizada**
  (fecha a dívida da F1-T03), com **pull to refresh** e **"Carregar mais"** sem duplicar; filtros em **bottom sheet**
  (período, conta, categoria, status, tipo e texto só em memória, ≤ 100), `de > ate` barrado no cliente e
  `errors[ate]` do servidor no campo; **seleção** só de lançamentos simples (transferência fica fora, teto 100) com
  `MARCAR_PAGO`/`MARCAR_PENDENTE`/`MUDAR_CATEGORIA`/`EXCLUIR` atômicas, `itens[{id,versao}]` e **sem**
  `Idempotency-Key`; 409/404 limpam a seleção e recarregam a primeira página, 429 respeita `Retry-After` e 422 fica no
  campo. **Histórico** em tela própria por lançamento/perna (antes/depois, autor, cursor, **sem IP/UA**). `AJUSTE`
  continua falhando fechado até a `F1-T07-mobile`; a rota legada/teto de 1.000 sai na F1-T10 e o `?texto=` no access
  log segue como **R21** (infra/F1-T10). **488 testes Jest (40 suítes)** e `npm run verify` full (typecheck, lint,
  export) verde. Rodada 1 (D81–D88): saída sempre disponível no 404 de filtro, aviso correto do par cortado pela
  página, data parcial bloqueando "Aplicar filtros", alvos ≥44 px, `KeyboardAvoidingView` no sheet, back do Android
  no histórico e testes de 401 no "Carregar mais"/retentativa do lote. **F1-T06 fica ✅** (três partes).
- Concluída em 2026-11-30 (modo autônomo): **F1-T07-api** — ajuste de saldo (RF-014).
  `V013__financas_ajustes.sql` acrescenta `direcao_ajuste VARCHAR(8)` a `lancamentos`, amplia o CHECK do tipo para
  incluir `AJUSTE` e adiciona `ck_lancamentos_ajuste_obrigatoria`/`_exclusiva`/`_direcao` (AJUSTE exige direção +
  conta e sem categoria; direção `POSITIVO`/`NEGATIVO` nula fora do tipo), sem tabela, política ou `GRANT` novo;
  `TipoLancamento.AJUSTE` + enum `DirecaoAjuste`; `POST/PUT/DELETE /api/financas/ajustes` com `Idempotency-Key`/
  replay de `Location`, `versao` no `PUT` (409), 404 indistinguível (ajuste/conta), 409 `CONTA_ARQUIVADA`, 422
  `MOEDA_INCOMPATIVEL`/`CHAVE_IDEMPOTENCIA_REUTILIZADA` e trilha `LANCAMENTO_FINANCEIRO` por operação. O ajuste
  entra no saldo realizado/previsto (RN-012) via `SinalLancamento` (agora com as duas direções) e no agrupamento das
  consultas de saldo; a rota individual de lançamento recusa o ajuste (422 `AJUSTE_EM_ROTA_PROPRIA`); a lista
  expõe `direcaoAjuste` (aditivo). **Números verdes no H2** (suíte completa) e `--postgres` com os cenários de
  ajuste escritos (fluxo/constraints/isolamento), ignorados no ambiente (Ryuk/Colima) — condição de merge no CI
  (`web-postgres`). Spec `docs/specs/F1-T07-ajuste-de-saldo.md`; decisões D215+ em `docs/auto/DECISOES-F1.md`.
  `-web`/`-mobile` pendentes; a tarefa segue 🟨.
- Correções da revisão/auditoria da **F1-T07-api** (rodada 1, 2026-11-30): testes de leitura (lista
  legada/consulta `tipo=AJUSTE`/GET individual), de lote (422 sem efeito/trilha parcial), de bordas (`1`/ímpar/
  `TETO` aceitos; `TETO+1`/`Long.MAX_VALUE` 400; conta de outro espaço 404), de edição em conta arquivada (D77) e
  da ordem da `versao` (409 antes de conta/moeda — `AjusteSaldoService` compara logo após `carregar`); `observacao`
  extraída para `CamposLancamento` (sem duplicação); `ajustesPorEspaco` usa a conta do próprio espaço B (só a RLS
  recusa) e o fluxo PG ganhou o replay cross-space (chave única por espaço). **531 testes H2 verdes** (526 + 5).
  **Atenção de produto (D231):** `tipo=AJUSTE` não é aditivo para os clientes — a flag **não** pode ser ligada em
  produção antes de `F1-T07-web`/`-mobile` tratarem `AJUSTE`/`direcaoAjuste` (sinal, edição/exclusão por `/ajustes`,
  filtros e lote). Spec §13; decisões D225–D232.
- Concluída em 2026-11-30 (modo autônomo): **F1-T07-web** — a tela `/financas/lancamentos` ganhou o tipo **Ajuste de
  saldo** no formulário (direção Entrada/Saída, valor, data, conta, descrição, observação e `pagoEm` opcional;
  `Idempotency-Key` por envio; sem categoria/moeda no corpo) e o ajuste passou a ser **exibido com o sinal da
  direção**, “Sem categoria”, filtro `tipo=AJUSTE` (select e URL) e linha sem checkbox — fora de “Selecionar todos” e
  do lote. Edição/exclusão usam a **rota própria** `/api/financas/ajustes/{id}` com `versao`/409, confirmação e foco;
  o histórico mostra `direcaoAjuste`. **17 testes novos** na entrega e **393 Karma verdes**; gate completo
  `bash scripts/verify-premium.sh` verde (backend H2 inalterado + `package` + build Angular). Sem
  backend/migration/dependência; a flag continua `false` por padrão e só pode ser ligada após a
  `-mobile` (D241). Spec §14; decisões D233–D241.
- Concluída em 2026-12-01 (modo autônomo): **F1-T07-mobile** (repositório `organiza-ai`) — modo **"Ajuste de saldo"**
  no formulário da aba Lançamentos (direção Entrada/Saída → `POSITIVO`/`NEGATIVO`, valor, data, conta, descrição,
  observação e `pagoEm` opcional; sem categoria/moeda no corpo), `Idempotency-Key` por sessão do formulário e
  `PUT`/`DELETE /api/financas/ajustes/{id}` com `versao` (409/404 recarregam a primeira página e encerram a edição).
  Na lista: **sinal da direção** (só exibição), "Sem categoria" e badge próprio; filtro `tipo=AJUSTE`; **fora do
  lote** (sem checkbox, ignorado pelo "selecionar todos"); histórico com `direcaoAjuste`. A **falha fechada de
  `AJUSTE` foi removida** e um tipo fora do contrato continua rejeitado no cliente. **527 testes Jest (43 suítes)** e
  `npm run verify` full (typecheck, lint, export) verde. Rodada 1 (D98–D101): comentário do contrato corrigido,
  `corpoDoAjuste()` validando o corpo antes do `fetch`, prova da URL do `DELETE` e edição de ajuste pago
  preservando/limpando `pagoEm`; RA8/SM8 passam a citar ajustes (risco aceito mantido). **A condição da D231 está
  atendida nas duas superfícies (web e app)**; a flag `app.modulos.financas.habilitado` segue **`false`** por padrão e
  só deve ser ligada no fechamento da fase/release. **F1-T07 fica ✅** (três partes). Spec §14; decisões D89–D101.
- Correções da revisão/auditoria da **F1-T07-web** (rodada 1, 2026-11-30): 400 (não 422) da direção provado no
  componente; opções da direção vêm de `DIRECOES_AJUSTE` com validador local e mensagem; dica ligada por
  `aria-describedby` e erro com prioridade; histórico distingue ajuste/lançamento pelo nome do registro; direção nula
  exibida de forma neutra; predicado único `podeEntrarNoLote`; placeholder do checkbox alinhado; “data do ajuste”;
  401 em ação/exclusão/lote chama `tratarNaoAutenticado`, que zera filtros/busca/`urlAtual`, confirmações e focos.
  Threat model (W4/W12/§9.1), PROGRESS e spec §8.2/§14.3 atualizados. **397 Karma verdes** (393 + 4). Decisão D242.
- Concluída em 2026-11-30 (modo autônomo): **F1-T08-api** — resumo financeiro (RF-060). `GET /api/financas/resumo`
  (somente leitura, sem query/corpo) devolve `hoje`/`mesInicio`/`mesFim` no fuso do espaço, `saldoTotalCentavos`
  das contas **ativas** (idêntico ao total padrão de `/saldos`), `saldoArquivadasCentavos` em bloco separado
  (RN-015/D243), `saldoPrevistoFimMesCentavos` ancorado no realizado de hoje (RN-011), `receitasMesCentavos` ×
  `despesasMesCentavos` por competência/pagas + pendentes e `resultadoMesCentavos = receitas − despesas`
  (RN-001/022), `despesasPorCategoria[]` pela raiz (RN-060/RN-070) com soma igual às despesas e
  `proximasContas[]` pendentes futuras de receita/despesa (ordem `data,id`, limite 10; F2-T09 fica com contas a
  pagar/lembretes). Cálculo de resultado/agrupamento no `financas.dominio` puro (`ResumoFinanceiro`), saldos
  reusados do `SaldoFinanceiroService` (duas chamadas — hoje/fim do mês; uma quando `fimMes == hoje`) e três
  agregações JPQL parametrizadas filtrando `espaco_id`; DTO na borda + mapper no serviço, moeda no topo, nenhum
  `espacoId`/trilha/lock. **26 testes H2 novos** (6 de domínio, 3 de propriedades × 200 casos, 7 de serviço, 9 HTTP,
  1 da flag) e **557 H2 verdes**, gate `bash scripts/verify-premium.sh --backend` verde; `--postgres` executou os
  **45 testes e ignorou todos** (Ryuk/Colima) — condição de merge no CI (`web-postgres`), com os dois cenários novos
  escritos. Sem migration, entidade, índice ou dependência; `/saldos`/Tarefas/Admin intactos. Spec
  `docs/specs/F1-T08-resumo-financeiro.md`; decisões D243–D255 (+D256 na rodada 1); threat model R22;
  `-web`/`-mobile` pendentes; a tarefa fica 🟨.
- Correções da rodada 1 da **F1-T08-api** (2026-11-30): aritmética do cenário PostgreSQL corrigida
  (`receitasMes=31500`, `resultadoMes=22500`); `ResumoFinanceiroService` passou a ler categorias e contas
  **depois** das três consultas de lançamento (conta via `findByEspacoIdOrderByNomeAsc`, totais ainda de
  `hojeSaldos`), fechando o 500 de corrida benigna (D256) com teste de serviço por `InOrder`; mensagens de
  agregado negativo sem valor em centavos (teste de regressão); testes H2 de isolamento (pendente futura em A)
  e de virada de ano 31/12→01/01; spec §7/§8.2/§12 e javadoc do controller documentam o bootstrap do espaço no
  primeiro GET. **559 H2 verdes**; `--postgres` segue como condição de merge no CI. Decisão D256.
- Concluída em 2026-11-30 (modo autônomo): **F1-T08-web** — tela **`/financas/resumo`** consumindo
  `GET /api/financas/resumo` em uma leitura, só com formatação de centavos/datas e **sem somar nada**
  (ADR-0003): saldo das contas ativas e previsto no card, arquivadas em bloco separado e fora do total
  (RN-015/D243), receitas/despesas/resultado do mês literal (negativo/zero), despesas por categoria raiz com
  cor validada e link para a lista filtrada (`de`/`ate`/`tipo=DESPESA`/`categoriaId`, que inclui as filhas) e
  próximas contas com data/tipo/conta/categoria/valor e link pelo dia/tipo/conta/categoria (F1-T06). A entrada
  do módulo continua em `contas` (D27): `/financas/resumo` é aditiva e o `app-financas-nav` ganhou **Resumo**
  como primeiro item (D257). Estados de carga/erro/retry/401, resposta fora do §8 vira erro com retry (defesa
  A4), 401 descarta o resumo e nada vai ao storage (W4), "Atualizar" descarta resposta antiga. **22 testes
  novos** (17 do componente, 2 do serviço, 2 de rota e 1 do nav) e **419 Karma verdes**; gate
  `bash scripts/verify-premium.sh` full verde (backend 559 H2 inalterado + `package` + `tsc`/build). Sem
  backend/migration/dependência e sem arquivo de Tarefas/Admin/shell; a flag continua `false`. Spec §13;
  decisões D257–D261 (+D262 na rodada 1). A parte `-mobile` continua pendente e a tarefa fica 🟨.
- Correções da revisão/auditoria da **F1-T08-web** (rodada 1, 2026-11-30): link da próxima conta com
  `Ver na lista: {descrição}` (WCAG 2.5.3, texto visível no início do nome acessível), validador
  aceitando `null` **ou** campo omitido em `cor`/conta/categoria (fallbacks e filtros preservados),
  `hoje`/`mesInicio`/`mesFim`/`item.data` validados por `dataApiValida` e `formatarData` com `—`, tetos
  de 10 próximas/1.000 categorias, tabela de 11 casos de shape + retry/teto aceito, títulos com
  RN-015/D243, RN-011, RN-080 e RN-001 e copy "só contas ativas" no previsto. **434 Karma** (419 + 15
  líquidos); gate full verde com backend **559 H2** inalterado. Foco após erro/retry e `[queryParams]`
  por método ficam como dívida consciente da **F1-T10** (spec §13.5). Sem backend/migration/dependência
  e sem arquivo de Tarefas/Admin/shell. Spec §13.6, decisão D262.
- Concluída em 2026-12-01 (modo autônomo): **F1-T08-mobile** (repositório `organiza-ai`) — a aba **Resumo** deixou a
  casca e mostra `GET /api/financas/resumo` em uma única leitura: card com saldo das contas ativas + previsto do fim do
  mês, **arquivadas em bloco separado** e fora do total (RN-015/D243), receitas/despesas/resultado do mês **literais**
  (negativo destacado), despesas por categoria raiz na **ordem do servidor** com cor `#RRGGBB` validada e próximas
  contas com data/tipo/conta/categoria/valor. **Nenhuma soma** no cliente (prova com total incoerente e resultado
  diferente de receitas − despesas), `—` só fora do contrato; estados carregando/erro+retry/401, "Atualizar" mantendo
  o último resumo até a nova resposta (descarta resposta antiga por geração) e nada em storage. **558 testes Jest
  (46 suítes)** e `npm run verify` full (typecheck, lint, export) verde. Rodada 1 (D110–D113): endurecimento do texto
  vindo do servidor (controles/bidi/tetos), moeda de `proximasContas` conferida com a do envelope, rótulo "Ver todos
  os lançamentos" (sem prometer filtro) e asserções de receitas/despesas e da ordem/valores das categorias; teto
  defensivo de 1.000 categorias mantido (espelho do web/D262). **F1-T08 fica ✅** (três partes). Spec §13;
  decisões D102–D113.
- Concluída em 2026-12-01 (modo autônomo): **F1-T09-web** — **lançamento rápido** na tela
  `/financas/lancamentos` sem modal nem backend. `Alt+N` (tecla física `N`, ignorado em campos editáveis,
  com modificadores extras, na edição e em rascunho de transferência/ajuste, com operação em voo e com o
  histórico aberto), `?novo=1` e o botão "Lançamento rápido" preparam o formulário existente com despesa,
  data de hoje, pendente (`pagoEm` nulo), conta/categoria lembradas em memória (só ativas e da natureza;
  fallback para a única conta ativa) e foco na descrição; Enter salva pelo `ngSubmit`/`Idempotency-Key` da
  F1-T03, com validação/foco/401/W4 reusados e memória limpa no 401/reset. O rápido só oferece
  receita/despesa, trocar a natureza reaplica a categoria lembrada daquela natureza e "Usar formulário
  completo" devolve transferência/ajuste sem perder o digitado; a URL leva só `novo=1` e é canonicalizada.
  **10 testes novos** e **444 Karma** (434 + 10), gate `bash scripts/verify-premium.sh` full verde (backend
  **559 H2** inalterado + `package` + `tsc`/build); sem backend/migration/dependência, rota nova ou arquivo
  de Tarefas/Admin/shell. Spec `docs/specs/F1-T09-lancamento-rapido.md`; decisões D263–D268. A parte
  `-mobile` continua pendente e a tarefa fica 🟨; atalho global via `app-financas-nav` e data do servidor
  no rápido ficam com a F1-T10/owner.
- Correções da revisão/auditoria da **F1-T09-web** (rodada 1, 2026-12-01): categoria lembrada **da nova
  natureza** reaplicada ao trocar despesa ↔ receita no rápido (o handler só limpava a incompatível); o
  atalho e o botão **preservam** o rascunho de transferência/ajuste (spec/RF-090.1/CA-web-4 alinhados a
  "ignorado na edição e em rascunho de transferência/ajuste"); `iniciarLancamentoRapido(): boolean` e
  `preventDefault` só quando prepara (security B1); `?novo=1` não é aplicado sobre formulário já digitado
  (carga/erro + retry), sem reset nem foco (security B2), e o pendente é limpo no salvamento; botão
  "Lançamento rápido" em `page-actions` com `aria-keyshortcuts` e "Usar formulário completo" desabilitado
  com `acoesBloqueadas`; evidência da F1-T09 no W4 do `THREAT-MODEL.md`. **6 testes novos** e **450 Karma**
  (444 + 6), gate full verde com backend **559 H2** inalterado. Spec F1-T09 §12.8, decisões D269/D270.
- Concluída em 2026-12-01 (modo autônomo): **F1-T09-mobile** (repositório `organiza-ai`) — a aba **"+"** deixou de
  ser casca e virou o **lançamento rápido**: despesa, data de hoje e **pendente** na abertura, descrição com foco,
  valor em centavos, conta e categoria **lembradas só em memória** (por usuário; só ativas e da natureza; fallback da
  única conta ativa; trocar a natureza reaplica a categoria lembrada daquela natureza) e "Já foi pago" opcional.
  Escrita com `Idempotency-Key` por sessão do formulário, `corpoDoLancamento` com allowlist do contrato antes do
  `fetch`, trava de duplo envio, campos bloqueados, `errors[]` por campo; 409/404/413/422/429 (`Retry-After`) e 401 no
  `expire` limpando chave/formulário/memória. "Ver lançamentos" e **"Usar formulário completo"** (abre a criação em
  branco na aba Lançamentos, sem transferir rascunho e sem storage). Lista e Resumo revalidam no foco por contador em
  memória (sem cache). **590 testes Jest (48 suítes)** e `npm run verify` full (typecheck, lint, export) verde. Rodada
  1 (D120–D124): recarga de contas/categorias no foco da aba "+" preservando rascunho/seleção, memória limpa no
  logout/`expire` e pedido de formulário completo por usuário, refoco real após salvar, feedback de sucesso anunciado
  e lacunas de teste fechadas. **F1-T09 fica ✅** (API não se aplica). Spec §12; decisões D114–D124.
- Concluída em 2026-12-01 (modo autônomo): **F1-T10-api** — testes ponta a ponta do MVP, isolamento geral e checklist
  de release 4.0. `FinanceiroE2EApiTests` (novo, HTTP real no H2, relógio fixo em 29/11/2026) cobre espaço pessoal +
  36 categorias padrão (30 despesa/6 receita), contas com replay de `Idempotency-Key` (`Location`/422) e `versao`
  (200/409), receita 300000 paga, despesa 45000 paga, aluguel 120000 pendente, farmácia 3500 e energia 8000,
  transferência 50000 em par, ajuste 2500, consulta (período/raiz/status/texto/cursor/legada), lote pago/pendente,
  histórico sem IP/UA, saldos (Corrente 344500/179500, Poupanca 50000/50000, Cartao 1500/1500; 396000/231000), resumo
  (396000, arquivadas 0, previsto 231000, receitas 300000, despesas 176500, resultado 123500, raízes 128000/45000/
  3500, próximas 30/11 e 05/12), arquivamento do cartão (394500/229500 e 396000/231000; resumo 394500 + 1500) e
  exclusões 409/204 com números finais 392000/227000. `FinanceiroIsolamentoApiTests` (novo, 2 testes) prova 404
  idêntico ao inexistente em conta/categoria/lançamento/perna/histórico/lote/grupo de transferência/ajuste, lote
  misto atômico, estado/trilha intactos e listas/consulta/saldos/resumo só com os dados de B (filtro de conta/
  categoria alheio → 404). `PostgresIntegrationTests` ganhou `fluxoE2EIsolamentoSobRlsNoPostgreSQL` (aplicação como
  `organiza_ai_app`, fluxo + RLS: saldos 130500/128500, resumo 130500, `UPDATE` por id alheio em 0 linhas). O
  `docs/financas/CHECKLIST-RELEASE-4.0.md` cobre versão/3.3.1, migrations/roles/`ddl-auto`, RLS/`FORCE`, flag
  (D231/D241), retenção/PII e LGPD, CSP/tokens, `--postgres` no CI, dívidas P1–P11 com dono/gatilho e R14/gaps mobile
  com dono `organiza-ai`. **3 testes H2 novos** e **1 PG**; **562 H2 verdes** (linha do Maven
  `Tests run: 608, ..., Skipped: 46` menos os 46 do PG; a contagem estática de `@Test` não é proxy confiável
  por causa de anotações na mesma linha e das execuções herdadas da base abstrata) e `--postgres` com **46 testes
  ignorados** no ambiente (Ryuk/Colima) — condição de merge no CI. **Rodada 1 de correções (D278/D279):** `mesmo404`
  exige `code` `NAO_ENCONTRADO` e compara status/`code`/`message` com o id inexistente, sem nomes **nem valores** de A;
  o dono faz 200 nas rotas cujo sucesso não é provado (categoria/lançamento/transferência/ajuste) e o `PUT` da
  transferência usa as duas contas de B (o mesmo corpo é criado com 201 em B); ids de A no corpo de criação → 404 sem
  criar nada em B; a **mesma `Idempotency-Key`** cria 201 em A e em B; o E2E ganhou o bloco de **centavos ímpares**
  (`123457` → 268543/103543, despesas 299957, resultado 43) e a trilha por `entidade`/`operacao` (2 pernas);
  no PG o 404 alheio é comparado por `code`/`message`, o e-mail vira `@postgres.invalid` e o Javadoc duplicado foi
  fundido; o token do login saiu da mensagem de falha; o checklist ganhou **P12–P15** (R17/R18/R10/W10), o §6.6 de
  supply chain, o print da branch protection e a nota de que o `--postgres` valida o estado final, não a janela;
  threat model com 23 `@Test`/46 no gate e os testes novos no §9.1. Sem migration, dependência, contrato ou gate
  alterado e sem arquivo de Tarefas/Admin/frontend (o único arquivo de produção tocado é o Javadoc da rota legada);
  `-web`/`-mobile` pendentes. Spec `docs/specs/F1-T10-e2e-e-release.md`; decisões D271–D279.
- Concluída em 2026-12-01 (modo autônomo): **F1-T10-web** — **E2E de tela do MVP** e checklist de release no web.
  `financas-mvp.e2e.spec.ts` (novo, 8 cenários) usa as **rotas lazy reais**, os componentes reais e
  `HttpTestingController` (sem Playwright/Cypress): navegação com carga/erro/retry/vazio nas quatro telas; flag
  desligada → `/home`; conta criar (`Idempotency-Key`) / arquivar / excluir com foco no "Confirmar"; categoria;
  lista com receita/despesa assinadas, **transferência consolidada** e ajuste; transferência e ajuste **criados pelo
  formulário**; histórico com antes/depois, `Escape` e retorno de foco; `Alt+N`, `?novo=1` (e `?novo=0` não), salvar;
  lote `MARCAR_PAGO` (corpo sem chave) e 401 limpando listas/filtros/seleção sem storage (W4); saldos/resumo com os
  valores exatos do servidor, arquivadas em bloco próprio e link do mês com `de`/`ate`. O roteiro manual
  `docs/financas/E2E-WEB.md` (W1–W22) cobre o que só o navegador/leitor de tela prova e lista o que **não** foi
  automatizado. A §8 do `CHECKLIST-RELEASE-4.0.md` virou 8.1–8.12 com evidência, execução manual e dívidas
  dono/gatilho. As duas dívidas da F1-T08 foram fechadas (foco após erro/retry no resumo e `[queryParams]` estável,
  com 3 testes). **11 testes novos** e **461 Karma** (450 + 8 E2E + 3 resumo); gate `bash scripts/verify-premium.sh`
  full verde (backend H2 inalterado + `package` + `tsc`/build), sem backend/migration/dependência/CI e com a flag
  `false`. Spec F1-T10 §13; decisões D280–D284.
- Correções em 2026-12-01 (rodada 1 da revisão/auditoria, modo autônomo): **F1-T10-web** — nenhum achado bloqueante
  ou alto (D285). A evidência ficou honesta e verificável: o previsto do `E2E-WEB.md` §4 passou a dizer `data=30/11`
  com os valores de hoje entre parênteses (Corrente `R$ 2.995,00`; total ativas `R$ 3.495,00`), o W5 não contradiz
  mais a RN-015/o §4 (arquivar muda o total, o cartão fica arquivado até o W15 e a exclusão `204` usa uma conta
  descartável), o foco após erro/retry de Contas virou dívida no §8.11 e o W19 ficou explícito como inspeção de
  configuração/somente leitura no ensaio (build de produção nunca contra a API de produção). No E2E, o badge
  "Pendente" e o par "Corrente → Poupança" passaram a ser conferidos **dentro** de
  `li.lancamento-item.transferencia` (os `<option>` não contam), o spy de `Storage.prototype.setItem` é instalado
  antes do `RouterTestingHarness`/navegação (cenários 3/7/8) e uma spec nova importa `app.routes.ts` para exigir
  `loadChildren` + `canActivate: [financasGuard]`. **12 testes novos** e **462 Karma**; `§3.6`→`§6`,
  `§8.3`→`§8.9` e `P8/§6.5`→§6.5 do `THREAT-MODEL.md` corrigidos; `localStorage.usuario` (nome/e-mail) registrado
  como PII da decisão R1/P8. Sem backend, migration, dependência ou CI; flag `false`.
- Correções em 2026-12-01 (paridade PostgreSQL da F1, modo autônomo): com a flag de Finanças ligada no perfil
  `postgres-it` (mudança do dono incluída no commit), o gate `--postgres` passou a executar os **46 testes** e
  revelou quatro inconsistências **de dados dos testes**, não de produção: (1) `PUT` do ajuste sem `pagoEm` volta
  a pendente por contrato (RC-06) e o cenário queria o ajuste pago; (2) o E2E sob RLS usava contas com
  `dataSaldoInicial=2026-01-01` e lançamentos de 2020, que a RN-014 exclui dos saldos; (3) a raiz `Moradia` do
  conjunto padrão tem filhas, então a RC-05 responde `CATEGORIA_COM_SUBCATEGORIAS` antes da RC-07; (4) a
  transferência de posse usava B, que já é dono do próprio espaço (`uk_espacos_dono_usuario`), e passou a usar C
  (sem espaço). Nenhuma linha de produção foi alterada e nenhum teste foi enfraquecido. **`--postgres` 46/46** e
  **`--backend` 562 H2**, 0 falhas/erros/ignorados. Risco da F4 registrado: transferir posse a um DONO que já tem
  espaço viola a constraint única — decisão de produto/ADR antes do compartilhamento. Decisões D286–D290.
- Entregue em 2026-12-02 (modo autônomo): **F1-T10-mobile** (repositório `organiza-ai`) — **E2E de tela do MVP** em
  `tests/financas-mvp-e2e.test.tsx` com a **árvore real de `app/`** (`renderRouter('./app')`, sem recriar o mapa de
  rotas) e `fetch` mockado no envelope do contrato: seletor/flag → Resumo (valores literais do §12.2, sem somar) →
  Contas (criação com `Idempotency-Key` e saldos realizado/previsto **distintos** do inicial, provando que vêm do
  servidor) → Categorias → Lançamentos (despesa/receita/transferência/ajuste, filtro, `cursor`, "Carregar mais", lote
  com `{id,versao}` **sem** `Idempotency-Key` e histórico sem IP/UA) → "+" (rápido) → Planejar; **401** no Resumo e na
  escrita do rápido, **409** na edição de conta e no lote, **flag desligada** (volta ao Início sem chamar rota
  financeira) e **deep link `/financas` sem sessão** (A7), com **storage zero**. Roteiro manual novo
  `docs/financas/E2E-MOBILE.md` (M1–M7: ATS/HTTPS, ausência de campo de servidor, cache HTTP, backup do iOS, app
  switcher/RA8, teclado/Safe Area/leitor de tela, Hermes/sem Web Crypto e sessão/caches) **não executado**, contra
  **staging/ensaio** e com conta `@demo.invalid`. **Nenhum status promovido** no threat model; a fase dona dos gaps
  foi reatribuída (3.4, LGPD, mobile/segurança no build 4.0, F2). **597 testes Jest (49 suítes)** e
  `npm run verify` full verde. Rodada 1 (D130–D133): §9.1 explicitamente **parcial** (E2E Jest ≠ aparelho), fixture de
  saldos não derivável, `PUT` de conta com corpo completo validado antes do 409, `GET`/query exigidos no servidor
  falso, esperas de carregamento corrigidas e título do 401 alinhado ao que o teste prova. **F1-T10 fica ✅ nas três
  partes**; **§9.1 no aparelho, §9.2/§9.3 e §10 seguem do dono** (bloqueadores do release).
- Entregue em 2026-12-02 (modo autônomo): **F1-T11-api** — **teto `2^53-1` nos valores em centavos** (DD-05/P2):
  `LimiteCentavos.TETO_SEGURO` (9.007.199.254.740.991 centavos = R$ 90.071.992.547.409,91) virou o padrão de
  `@CentavosInteiros` (com `minimo` simétrico); `POST`/`PUT /api/financas/contas` recusam saldo fora de
  `[-(2^53-1), 2^53-1]` com **400 `DADOS_INVALIDOS`** e `errors[saldoInicialCentavos]`, e o serviço repete com
  `VALOR_INVALIDO` (defesa em profundidade); o limite é inclusivo e volta/grava sem truncar. Lançamento,
  transferência e ajuste mantêm o teto de R$ 100 bi (10^13 < 2^53-1) e o JSON continua numérico. **4 testes novos**
  (1.000 `long` no teste de propriedades: aceita se e somente se dentro da faixa, fronteira nos dois sentidos;
  mensagem padrão com a faixa; chamada direta ao serviço com os dois lados e `Long.MIN/MAX` provando a defesa em
  profundidade com `VALOR_INVALIDO`; e a chave de idempotência não consumida por um 400) e
  `Long.MAX_VALUE`/`MIN_VALUE` deixam de ser aceitos na conta; os dois cenários antigos de limite foram
  **adaptados, não removidos** — o de estouro na leitura passou a semear o dado legado por SQL (a API não cria mais
  o estado). **Sem migration, dependência, cliente ou mudança de Tarefas/Admin**; `--backend` **566 H2**, 0
  falhas/erros/ignorados; decisões D291–D305; spec `docs/specs/F1-T11-teto-centavos.md`. Rodada 1 da revisão/auditoria
  (D299–D305): exemplo de Problem Details canônico, T5 qualificado, notas de revogação nas specs antigas, mensagem
  padrão com a faixa, CA-postgres honesto, JSON inteiro asserido, ambos os lados do serviço, idempotência e modelo
  de dados.
- Entregue em 2026-12-02 (modo autônomo): **F1-T12-api** — a **ferramenta do P4/DD-06** para provar o RNF-02
  (`< 300 ms p95` com 10 mil lançamentos) no ensaio. `scripts/carga-financas.sql` cria **10 mil lançamentos por SQL**
  numa transação, sob o contexto de RLS da API (`app.usuario_id`/`app.espaco_id`), com guarda de dono, quantidade
  1..20000, conta `CARGA4.0 Conta` (âncora 01/01/2000 pela RN-014), 6 categorias `CARGA4.0 *`, 80% despesa/20%
  receita, 80% pagas, centavos inteiros e o marcador `CARGA4.0 `; a segunda execução **recusa** sem gravar.
  `scripts/carga-financas-limpar.sql` remove **só** o marcador do espaço em contexto (lançamentos → categorias →
  conta, com `NOT EXISTS`), sem tocar dado real nem outro espaço, e é inofensiva na segunda vez.
  `scripts/medir-p95-financas.mjs` faz um login e mede p50/p95/p99 de **6 rotas de leitura** (contas, categorias,
  consulta, consulta com texto, saldos e resumo) com aquecimento, N repetições (5..200), limiar de 300 ms e
  `exit 1` acima dele; `--autoteste` offline; relatório JSON sem PII; **recusa produção** (`organizaai.evox.net.br`
  e subdomínios), `http://` remoto, caminho e credenciais na URL; nunca imprime token/e-mail/corpo. Runbook em
  `docs/financas/CARGA-E-P95.md` (carga, medição, evidência do §7/P4, limpeza e o que fica fora). O cenário
  `cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` (PG/CI) executa os **mesmos arquivos** com o role `organiza_ai_app` e
  prova carga, recusa, dono errado, limpeza, isolamento por espaço e o consumo por `/consulta`, `/saldos`
  (RN-010/011/014) e `/resumo` (RN-060). **Sem migration, dependência, código de produção, gate/CI ou cliente.**
  `--backend` e gate full verdes; `--postgres` **abortou em `skipped="0"`** porque Docker/Colima não está
  disponível (os 47 testes PG ficaram ignorados) e o job `web-postgres` do CI é a condição de merge — o cenário PG
  novo **ainda não rodou em ambiente algum** (primeira execução no CI). **A medição no ensaio não foi executada** (é
  do dono, DD-06) e o `--autoteste` do Node também não (fora das permissões do agente) — pendências registradas.
  **Rodada 1 da revisão (D316–D320):** o bloqueante da **RN-071** foi corrigido — a carga agora é 20% receita
  (`n % 10 IN (0, 1)`, nas categorias `Salario`/`Reembolso`) e 80% despesa, com as contagens exatas (2.000/8.000)
  asseridas no cenário; a evidência do `--postgres` passou a "**abortou em `skipped="0"`**" (47, não 46) e o
  cenário PG **nunca rodou**; o script de medição ganhou veredito por rota sem amostra (`ACIMA`), host normalizado
  com ponto final e `chmod 0600` no relatório (autoteste com 29 asserções); o teste PG moveu o caso de dono errado
  para antes da limpeza (10.000 linhas intactas), assere a busca pelas 50 descrições e prova o **42501** sem
  contexto de RLS; spec/runbook/PROGRESS atualizados. Nenhum teste enfraquecido. Gate da rodada:
  `bash scripts/verify-premium.sh --backend` verde na árvore corrigida (H2 inalterado; o cenário PG compila e a
  primeira execução é no CI).
  **Rodada final de segurança (D321–D327, sem achado bloqueante/alto):** os dois SQL ganharam a guarda
  `carga.ambiente = 'ENSAIO'` (falha fechada antes de qualquer escrita/remoção; negativos no cenário PG) e o
  marcador passou a usar `starts_with` (sem o `.` curinga do `LIKE`); a limpeza não apaga raiz `CARGA4.0` com filha
  (S10, com cenário próprio); o script de medição ganhou `redirect: 'error'` no login/GET, teto de bytes por
  resposta (`Content-Length` + fluxo), prazo total (`FINANCAS_DEADLINE_MS`), logout best-effort em `finally` e
  `FINANCAS_TEXTO` documentado como sintético (vai ao access log); o runbook corrigiu "não cria dado **financeiro**"
  (o login cria sessão com IP/UA) e registrou o limite residual **S11** (quem tem a credencial do role ainda pode
  mentir o ambiente). Autoteste com **37** asserções; nenhum teste enfraquecido, sem dependência nova ou produção.
  Decisões D306–D315; spec `docs/specs/F1-T12-carga-e-p95.md`.
- Entregue em 2026-12-02 (modo autônomo): **F1-T13-web** — **CSP da SPA versionada e testada** (DD-08/P8) e
  **trechos de Nginx para o log sem query** (DD-07/P6). Em `docs/deploy/nginx/`: `csp-spa-bloqueio.conf` e
  `csp-spa-report-only.conf` (**mesma** política; produção × ensaio; no bloco `server` por causa da herança do
  `add_header` — um `location` com `add_header` deixa de herdar os headers do `server`), `financas-log-sem-query.conf`
  (`log_format financas_sem_query` no contexto `http`, sem `$request`/`$request_uri`/`$args`/`$query_string`, com
  `$uri`) e `financas-location-sem-query.conf` (`location ^~ /api/financas/` com `access_log
  /var/log/nginx/financas-access.log`, `proxy_pass` **sem URI** — caminho/query chegam intactos —, mesmos headers de
  proxy e timeout; sem `rewrite`/`add_header`), mais o README dos contextos. A verificação
  `scripts/verificar-csp-financas.mjs` (`frontend/package.json` → `build:verificar-csp`) confere os trechos, o build
  de produção (sem script/estilo/handler inline, só caminhos relativos, CSS sem `@import`/URL externa/`data:` e
  `inlineCritical: false`) e o **runtime real**: sobe o `dist/` com API falsa (401) e abre `/login` no Chrome
  headless **sem CSP** (linha de base), **com a política de bloqueio versionada**, **report-only** e **controle
  negativo `default-src 'none'`** (precisa não renderizar — prova que o header está sendo aplicado). **79
  verificações, 0 falhas** (2026-12-02, Chrome 158.0.8127.107) e prova por mutação (`script-src 'none'` + `$args` +
  `script-src-elem`/diretiva repetida/comentário/`location` sem `^~` → 7 falhas, revertidas e verdes de novo; ver
  rodada 1 abaixo). Runbook `docs/financas/CSP-E-NGINX.md`; §4/§7 do `DEPLOY-VM-NGINX.md`
  apontam os trechos e o novo log. **Sem dependência, backend, banco, migration ou mudança de contrato**; a
  verificação **não** entrou no gate (D331 — mudança de gate é do dono). **Aplicar no Nginx (report-only no ensaio,
  bloqueio no deploy), validar o console/`access.log` + o residual do `error.log` e os cinco headers é do dono** —
  P6/P8 seguem condição da janela; a parte `-api`/`-mobile` não se aplica. Spec `docs/specs/F1-T13-csp-e-nginx.md`;
  decisões D328–D340; **F1-T13 ✅**.
- Correções em 2026-12-02 (rodada 1 da revisão/auditoria, modo autônomo): **F1-T13-web** — sem achado
  bloqueante/alto. **M1:** o verificador passou a exigir **exatamente** as 12 diretivas (extra ou repetida reprova),
  a proibir `script-src-elem`/`script-src-attr` e `unsafe-inline` fora de `style-src`, e a recusar mais de um header
  CSP ativo por arquivo; **B-2:** os extratores ancoram `^add_header`/`^log_format`/`^location` e ignoram `#` (teste
  próprio); **B-1:** o `location` virou `^~ /api/financas/` (precedência sobre `location ~`) com o pré-requisito
  `nginx -T | grep 'location ~'` no runbook; **M2:** o residual do **`error.log`** (linha com query em 5xx/timeout/499)
  foi registrado no runbook §5/§7, na R21 e na P6 (conferir os dois logs; suprimir perderia o detalhe do erro de
  upstream); **B-3:** documentado que `$uri` é decodificado/normalizado (parece query, mas é path, com escape
  padrão — sem log forging) e que `/api/financas` sem barra fica no log padrão; **B-4:** a validação pós-aplicação
  confere CSP + HSTS + nosniff + Referrer-Policy + Permissions-Policy (herança do `add_header`); **nits:** "aplicará"
  no threat model e limpeza dos perfis temporários do Chrome em `SIGINT`/`SIGTERM` (sem `--no-sandbox`). **79
  verificações, 0 falhas** e mutação com **7 falhas** (revertida); gate full verde. Decisões D334–D340.
- Entregue em 2026-12-02 (modo autônomo): **F1-T14-api** — **backup cifrado com `age` + cópia externa diária no
  Backblaze B2 (API S3)** (DD-10). Em `docs/deploy/backup/`: `organiza-backup.sh` (dump `-Fc` com a role
  `organiza_ai_backup`; `pg_restore -l` + smoke da `espacos`; **cifra antes de sair da VM**; **apaga o dump em
  claro**; envia **só o `.age`** com `rclone`/S3; confere o tamanho remoto; poda o local em 14 dias),
  `organiza-ai-backup.service` (oneshot root, `UMask=0077`, `ProtectSystem=strict`, `ReadWritePaths` só de
  backup/log, `NoNewPrivileges`/`PrivateTmp`/`ProtectHome`), `organiza-ai-backup.timer` (02:30, `Persistent`,
  `RandomizedDelaySec=300`), `backup-env.example` e `rclone.conf.example` (só marcadores) e `README.md` (instalação
  `0750`/`0600` + `--verificar`). O guia `docs/DEPLOY-VM-BACKUP.md` foi reescrito (§1 estratégia/role, §2 chaves e
  bucket, §3 instalação, §4 script/códigos, §5 systemd, §6 retenção 14 local + lifecycle remoto, §7 **teste de
  restauração do arquivo baixado** com `age --decrypt` na máquina do dono + `pg_restore` em banco isolado, §8
  restauração real, §9 monitoramento/falhas, §10 limitações). `DEPLOY-VM-ARCHITECTURE.md`/`SECURITY.md`/`OPERATIONS.md`
  deixaram de dizer que não há offsite. **Sem migration, API, cliente, dependência da aplicação ou mudança de gate**;
  a guarda `BackupCriptografadoTests` (**7 testes** H2) roda no gate e a mutação (envio do dump em claro,
  `--passphrase`, chave privada no README) reprovou com **3 falhas** distintas, revertida e verde. **Gate `--backend`
  verde com 573 H2 (566 + 7)**; gate full do orquestrador verde na árvore final. Spec
  `docs/specs/F1-T14-backup-criptografado.md`; decisões D341–D350. **Instalar na VM, criar conta/bucket/chave, rodar
  o primeiro backup, baixar+restaurar e assinar §2.1/§5.5 são do dono** — o R3 só fecha com essa evidência.
- Correções em 2026-12-02 (rodada 1 da revisão, modo autônomo): **F1-T14-api** — **1 alto + 5 médios** fechados.
  **A1:** o guia/README não trocam mais o dono de `/var/log/organiza-ai` (backend `organiza:organiza 0750`); o log só
  é criado se faltar, com o dono do backend, e `/etc`/backups ficam root `0700` separados. **M1:** o smoke do dump
  passou a exigir `espacos`, `contas_financeiras` e `lancamentos`, com nota de que o script vale para o schema 4.0
  (pré-janela 3.3.1 = dump manual). **M2:** a poda de 14 dias roda no início de cada execução e, em falha de cifra,
  só o claro mais recente é mantido (os anteriores são removidos). **M3:** download do teste com o nome do arquivo
  como destino do `copyto`. **M4:** restauração isolada com `--no-owner --no-acl` (GRANTs só na real). **M5:**
  evidência 573 H2 + gate full. **Baixos:** `pg_dump --no-password`, `trap` TERM/INT, `unset BACKUP_DB_PASSWORD`,
  `Documentation` em `current/`, fonte `100755`, texto do `--verificar`/poda manual, footnote do timer no
  `DEPLOY-VM-ARCHITECTURE.md`, `TZ=America/Sao_Paulo` na unit e teste do segredo olhando a mensagem (inclusive fora
  do começo da linha). `BackupCriptografadoTests` segue **7/7** (as asserções aumentaram; nenhum teste
  enfraquecido); `--backend` **573 H2**. Decisões D351–D357.
- Correções em 2026-12-02 (rodada 2, segurança): **F1-T14-api** — **1 alto + médios** de integridade/disponibilidade,
  LGPD, restauração e hardening. **Alto:** a application key do B2 passa a ser **sem `deleteFiles`**
  (`listFiles`/`writeFiles`; `readFiles` só se o HEAD exigir), o bucket exige **Versioning + Object Lock** compatível
  com o lifecycle (condição de release) e o script só envia **um arquivo** por `copyto` (nunca `copy`/`sync`); o
  `.age` ganha **SHA-256** (`*.sha256` 0600 + log) e o dono guarda o hash **fora da VM** (canal separado) para o
  `sha256sum -c` antes de decifrar — o `age` não autentica o remetente. **LGPD:** B2 como operador, transferência
  internacional (região), retenção 14/30, exclusão não imediata (restaurar pode ressuscitar dados e exige
  reconciliação) e base legal/RIPD pendentes no `SEGURANCA-LGPD.md` §5.1/checklist §5.2. **Restauração:** apagar
  `sessoes`/`tentativas_login`, rotacionar senhas/segredos se o backup for antigo, conferir o trigger
  `trg_auditoria_financeira_somente_pii` e aplicar as migrations na ordem do §3.1 (não só a V007). **Chave age:**
  recusa `AGE_SECRET_KEY`/`AGE_IDENTITY`/`SOPS_AGE_KEY_FILE`/identidades óbvias, destinatário `root:root` sem escrita
  de grupo/outro, fingerprint no log e `.gitignore` para `*.age.key`/`age-recipient.txt`/`backup.env`/`rclone.conf`.
  **Unit:** `CapabilityBoundingSet=`, `PrivateDevices`, `ProtectProc=invisible`, `ProcSubset=pid`,
  `RestrictAddressFamilies`, `SystemCallFilter=@system-service`, `RestrictNamespaces`, `LimitCORE=0`, com teste pelo
  **valor efetivo** (duplicata não reabre). **Baixos:** sem `set -a`, `BACKUP_DB_HOST` loopback/`PGSSLMODE=verify-full`,
  `shred -u` best-effort, poda `-maxdepth 1 -xdev`, `backup.env` antes de `DIR`/retenção (precedência documentada).
  `BackupCriptografadoTests` **7/7**; `--backend` **573 H2**; mutação nova (`rclone copy` e `PrivateDevices=no`
  duplicado) reprovada. Decisões D358–D365.
- Entregue em 2026-12-02 (modo autônomo): **F1-T15-web** — **política de privacidade e termos com dados financeiros**
  (checklist 5.2a) e **checklist de release atualizado com DD-04 a DD-11**. `/privacidade` descreve contas,
  categorias, lançamentos, transferências/ajustes, a trilha (antes/depois/autoria) e a PII da trilha (IP/UA
  anonimizados em **6 meses**), finalidades/bases legais, retenção (conta enquanto existir; **14 dias local/30
  remoto**; exclusão não imediata com reconciliação), exclusão de conta (espaço/trilha, DD-03) e exportação
  (F3-T03; pedido pelo canal de contato até lá); corrige o "sem transferência internacional" ao declarar o
  **Backblaze B2** como operador do dump **cifrado**, com a chave privada fora do servidor. `/termos` inclui Finanças
  e o escopo da 4.0 (**sem banco/Open Finance/movimentação de dinheiro/aconselhamento** — DD-11) e `/excluir-conta`
  lista os dados financeiros removidos. Inventário interno novo `docs/privacy/data-inventory.md`; checklist §5.2a/5.2b,
  §5.3 (DD-09), §5.5 (DD-10), §5.8 (DD-11), §7.1 e P1–P16 "Decidida (DD-xx)"; threat model §6/R1. **7 testes Karma
  novos** (5 na política/termos — que fica com 7 casos — e 2 na exclusão) e **469 Karma** no total, sem enfraquecer
  os 2 existentes; gate full verde.
  **Sem API, banco, migration, dependência ou gate alterado.** **A revisão jurídica/base legal/RIPD e a assinatura
  (5.2b/§11) são do dono antes de ligar a flag.** Spec `docs/specs/F1-T15-privacidade-e-termos.md`; decisões D366+.
- Correções em 2026-12-02 (rodada 1 da auditoria): **F1-T15-web** — **1 alto** e médios de fidelidade/inventário/
  testes, sem backend, banco ou job novo. **Alto:** a política e `/excluir-conta` prometiam **6 meses** para
  tentativas/login e registros de segurança, mas só a PII da **trilha financeira** é expurgada em 6 meses (DD-03);
  o texto passou a refletir o código (`TentativaLoginRepository.deleteByEmailIgnoreCase`, autoria da auditoria
  administrativa anonimizada, `sessoes` revogadas/removidas na exclusão, R16/F3-T07), o **5.2a ficou aberto** e o
  **5.2b** lista `tentativas_login`/`auditoria_admin`/`sessoes` e o RIPD. **Médios:** B2 no presente × backup não
  instalado ("quando ativado", DPA/região/art. 33 no 5.2b); "30 dias remoto" como "até 30 dias, conforme o ciclo de
  vida configurado" + lifecycle de 30 dias como condição de release (§2.1/§5.5); armazenamento local (token, perfil,
  preferências) e risco de XSS; inventário com `chaves_idempotencia` (24 h), observação/snapshot, logs do Nginx,
  sessões e backup em claro na falha de cifra; exclusão assistida (e-mail cadastrado, verificação, 15 dias, registro)
  e modal do Perfil; hint de minimização no formulário de lançamento. **4 testes novos/473 Karma** (2 da
  política/termos, 1 do Perfil, 1 do lançamento) e gate full verde. Spec §13; decisões D376–D382.

## Em andamento
- **F1-T01** — partes `-api`/`-web` concluídas em 2026-11-29 e `-mobile` em 2026-12-01; tarefa ✅ no roadmap. A
  Fase 0 está concluída nas três partes.
- **F1-T02** — partes `-api` e `-web` concluídas em 2026-11-29 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T03** — partes `-api` e `-web` concluídas em 2026-11-29 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T04** — partes `-api` e `-web` concluídas em 2026-11-29 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T05** — `-api` e `-web` concluídas em 2026-11-30 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T06** — `-api` e `-web` concluídas em 2026-11-30 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T07** — partes `-api` e `-web` concluídas em 2026-11-30 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T08** — `-api` e `-web` concluídas em 2026-11-30 e a `-mobile` em 2026-12-01; tarefa ✅ no roadmap.
- **F1-T09** — `-web` concluída em 2026-12-01 e a `-mobile` no mesmo dia; tarefa ✅ no roadmap (API não se aplica).
- **F1-T10** — `-api`, `-web` e `-mobile` entregues (E2E do MVP, isolamento geral, cenário PG, E2E de tela, E2E de
  tela do app e roteiro de aparelho); tarefa ✅ no roadmap. **O fechamento depende do dono:** executar §9.1 no
  aparelho + §9.2/§9.3/§10, `--postgres` no CI e assinaturas do checklist.
- **F1-T11** — `-api` entregue em 2026-12-02 (teto `2^53-1`, DD-05/P2); **sem partes Web/Mobile**; tarefa ✅ no
  roadmap.
- **F1-T12** — `-api` entregue em 2026-12-02 (carga por SQL + medição de p95, DD-06/P4); **sem partes
  Web/Mobile**; tarefa ✅ no roadmap. **A execução no ensaio é do dono:** carregar 10 mil, rodar
  `scripts/medir-p95-financas.mjs`, registrar o número no `CHECKLIST-RELEASE-4.0.md` §7/P4 e limpar; a flag só deve
  ser ligada com o P4 assinado (e o número acima de 300 ms abre tarefa de otimização — não foi otimizado).
- **F1-T13** — `-web` entregue em 2026-12-02 (CSP da SPA versionada/testada + trechos de Nginx com log sem query,
  DD-07/DD-08); **sem partes API/Mobile**; tarefa ✅ no roadmap. **A aplicação no Nginx é do dono:** report-only no
  ensaio, bloqueio no deploy, validar console/`access.log` e assinar P6/P8 (§4/§5 do `CSP-E-NGINX.md`).
- **F1-T14** — `-api` entregue em 2026-12-02 (backup `age` + B2/S3, DD-10); **sem partes Web/Mobile**, API só com a
  guarda estática (nenhum código de produção; **7 testes / 573 H2** no gate). Tarefa ✅ no roadmap. **A instalação e a
  restauração são do dono:** criar conta/bucket/application key **sem `deleteFiles`** com **Versioning + Object Lock**,
  instalar `docs/deploy/backup/` (sem trocar o dono de `/var/log/organiza-ai`), rodar `--verificar` e o primeiro
  backup, guardar o hash **fora da VM**, **baixar `.age` + `.sha256` e restaurar** (§7 do guia), registrar no
  checklist §2.1/§5.5 e no RIPD (B2 operador/transferência internacional); a flag só liga depois.
- **F1-T15** — `-web` entregue em 2026-12-02 (privacidade/termos com dados financeiros + checklist DD-04..DD-11) e
  **corrigida na rodada 1 da auditoria** (retenção fiel ao código, 5.2a aberto e 5.2b com R16/DPA/art. 33); **sem partes
  API/Mobile**; tarefa ✅ no roadmap. **A revisão jurídica/base legal/RIPD e a assinatura do checklist (5.2b/§11) são
  do dono** antes de ligar a flag; a política já está versionada e testada.

## Próximas tarefas

> **F1 em fechamento (2026-12-02).** Os itens 1–19 abaixo foram **entregues** e ficam como histórico. O que resta é
> fechamento do dono (itens 20–23): executar o roteiro de aparelho (`organiza-ai/docs/financas/E2E-MOBILE.md`,
> §9.1/§9.2/§9.3),
> decidir R14/§10, **carregar 10 mil e medir o p95 no ensaio** (`scripts/carga-financas.sql` +
> `scripts/medir-p95-financas.mjs`, runbook `docs/financas/CARGA-E-P95.md`; P4 do checklist), **aplicar a CSP e o
> log sem query no Nginx** (P6/P8; `docs/financas/CSP-E-NGINX.md`), **instalar o backup cifrado e restaurar um
> arquivo baixado** (`docs/deploy/backup/` + `docs/DEPLOY-VM-BACKUP.md` §7), **revisar juridicamente/base legal/RIPD
> a política e os termos** (5.2b), rodar `--postgres` no CI e assinar o `CHECKLIST-RELEASE-4.0.md`; a **F1-T15-web**
> foi entregue em 2026-12-02 e a **Fase 1 tem todas as tarefas ✅**; depois, "Fechar a fase" da `AUTOMACAO.md`
> (commit do web, gate, push, PRs e merge).
1. **F1-T01-mobile**: mesmas regras no app (`organiza-ai`), com `Idempotency-Key` por envio e sem saldo em
   `AsyncStorage`.
2. Antes da `F1-T01-mobile`: tratar os gaps registrados na assinatura mobile (401 em chamadas diretas, backup do
   token, caches locais/LGPD, guarda de build da origem) e o upgrade do Expo SDK (P0 do 3.4).
3. **F1-T02-mobile**: tela de categorias no app (`organiza-ai`) consumindo o mesmo contrato — inclusive o aviso de
   nome reservado por categoria arquivada.
4. **F1-T03-mobile** (`organiza-ai`): lista/formulário de lançamento sobre o contrato da spec §8
   (`Idempotency-Key`, `versao`, pago/pendente, aviso de RN-014, 409 de conta/categoria em uso), usando a tela web da
   §13 como referência de comportamento.
5. **F1-T04-mobile**: concluída em 2026-12-01 (par consolidado, `grupoId`/`versao`, edição/exclusão em unidade).
6. **F1-T05-mobile**: concluída em 2026-12-01 (card de saldos na tela de Contas, totais do servidor, `hoje` do
   servidor).
7. **`--postgres`/CA-isolamento da F1-T05:** o gate completo (46 cenários, incluindo os 40 desta tarefa) passou
   **46/46** localmente em 2026-12-01; o job `web-postgres` do CI continua sendo a condição de merge.
8. **F1-T06-mobile**: concluída em 2026-12-01 (consulta paginada em `FlatList`, filtros em sheet, lote e histórico).
9. **`--postgres`/CA13 da F1-T06:** o teste PG novo (consulta/histórico/lote) roda no job `web-postgres`; o gate
   local passou **46/46** em 2026-12-01 e o CI continua sendo a condição de merge.
10. **F1-T07-mobile**: concluída em 2026-12-01 (ajuste com direção/sinal, rota própria `/ajustes`, filtro e fora do
    lote) — **condição da D231 atendida** nas duas superfícies.
11. **`--postgres`/CA-isolamento da F1-T07:** o teste PG do ajuste (fluxo/constraints/isolamento) roda no job
    `web-postgres`; o gate local passou **46/46** em 2026-12-01 e o CI continua sendo a condição de merge.
12. **F1-T08-web** — concluída em 2026-11-30 (`organiza-ai-web`): tela `/financas/resumo` sobre o contrato da
    spec §8, só formatação e sem somar (blocos de ativas/arquivadas, previsto, receitas/despesas/resultado,
    despesas por raiz e próximas contas com link para a lista filtrada da F1-T06), W4 e estados de erro. A rodada 1
    endureceu shape/datas/tetos e o nome acessível, com **434 Karma**. Evidência na spec F1-T08 §13; decisões
    D257–D262.
13. **F1-T08-mobile**: concluída em 2026-12-01 (dashboard na aba Resumo, só formatação, sem somar).
14. **`--postgres`/CA-postgres da F1-T08:** `resumoFinanceiroNoPostgreSQL` e `resumoAgregadosPorEspaco` rodam no job
    `web-postgres`; o gate local passou **46/46** em 2026-12-01 e o CI continua sendo a condição de merge. Medir p95
    com 10 mil lançamentos e avaliar consulta única/índice/`REPEATABLE READ`/teto `2^53-1` na F1-T10
    (D155/D165/D248); o N+1 do lote segue com a F1-T10 (D249).
15. **F1-T09-mobile**: concluída em 2026-12-01 (aba "+" com lançamento rápido, memória por usuário só em memória,
    `Idempotency-Key` e "Usar formulário completo").
16. **F1-T09-web — dívidas conscientes (baixas, dono F1-T10/owner):** atalho global de Finanças via
    `app-financas-nav` (o atual vive na tela de lançamentos) e alinhar a data padrão do rápido ao `hoje`
    do fuso do espaço (hoje usa `dataHojeApi`, como o formulário completo da F1-T03).
17. **F1-T10-web** — concluída em 2026-12-01 (`organiza-ai-web`): E2E de tela integrado
    (`financas-mvp.e2e.spec.ts`, 8 cenários) com rotas/componentes reais e `HttpTestingController`, roteiro manual
    `docs/financas/E2E-WEB.md` (W1–W22) e §8 do checklist em itens verificáveis; **462 Karma** e gate full verde.
    As dívidas da F1-T08 (foco após erro/retry e `[queryParams]` por método) foram fechadas. A rodada 1 da
    revisão/auditoria corrigiu a evidência (previsto com `data=30/11` + valores de hoje, W5 sem contradizer RN-015,
    asserções de transferência dentro da linha, spy de storage antes da navegação, spec do wiring de
    `app.routes.ts`) e registrou o foco de Contas como dívida (D285). O que continua manual (navegador/leitor de
    tela, janela) e as dívidas com dono estão na spec F1-T10 §13 e no checklist §8.11. A `data do rápido` no fuso do
    espaço segue com API/produto (D282).
18. **F1-T10-mobile**: entregue em 2026-12-02 (E2E de tela do MVP com a árvore real de `app/`, roteiro manual de
    aparelho `docs/financas/E2E-MOBILE.md`). **§9.1 no aparelho, §9.2/§9.3 e §10 do checklist seguem do dono.**
19. **`--postgres`/CA da F1-T10:** `fluxoE2EIsolamentoSobRlsNoPostgreSQL` + o cenário novo de isolamento rodam no
    job `web-postgres`; o gate local passou **46/46** com `skipped="0"` em 2026-12-01 e o CI continua sendo a
    condição de merge.
20. **Checklist de release 4.0** (`docs/financas/CHECKLIST-RELEASE-4.0.md`): decisões do dono P1–P16 (rota legada,
    teto `2^53-1`, entrada do módulo, p95/índice/`REPEATABLE READ`, N+1 do lote, R21, rate limit por instância, CSP,
    Expo/P0 3.4, rota individual, ids do histórico, **R17/R18/R10/W10**, IA/Open Finance), privacidade/termos, R14/pinning
    e gaps mobile com dono `organiza-ai` (F1-T01-mobile/3.4/LGPD), supply chain (§6.6), 3.3.1 publicado antes do
    primeiro deploy 4.0 e a janela de migrations. **Atualização F1-T15-web:** DD-04..DD-11 mapeadas no §7.1, P1–P16
    "Decidida (DD-xx)" e §5.2a (texto) separado do §5.2b (revisão jurídica/RIPD/assinatura).
21. **F1-T13-web — P6/P8 (aplicação no Nginx):** a CSP da SPA e o `log_format` sem query estão **versionados e
    testados** (`docs/deploy/nginx/`, `npm run build:verificar-csp` — 79 verificações); falta o **dono** aplicar
    report-only no ensaio, validar o console sem violação, trocar para bloqueio no deploy, conferir o
    `financas-access.log` **e o residual do `error.log`** com termo sintético e validar os **cinco headers**
    (`docs/financas/CSP-E-NGINX.md` §4/§5/§7). O P6/P8 do checklist só fecham aí; a verificação não entrou no gate
    (decisão D331).
22. **F1-T14 — backup cifrado/offsite (instalação e restauração):** os artefatos e o guia estão entregues
    (`docs/deploy/backup/`, `docs/DEPLOY-VM-BACKUP.md`); falta o **dono** criar conta/bucket/application key,
    instalar com `0600`/`0750`, gerar a chave do `age` **fora da VM**, rodar `--verificar` e o primeiro backup,
    **baixar um `.age` e restaurar** num banco isolado (§7) e registrar em §2.1/§5.5 do checklist. O R3 só fecha
    com essa evidência; a chave privada perdida deixa os backups irrecuperáveis.
23. **F1-T15-web — privacidade/termos (revisão jurídica e assinatura):** o texto já está **versionado, testado e
    corrigido após a auditoria** (`/privacidade`, `/termos`, `/excluir-conta`, Perfil e hint do lançamento;
    inventário `docs/privacy/data-inventory.md`). Falta o **dono** validar a base legal/RIPD (incluindo o B2 como
    operador, DPA/cláusulas, região/país, art. 33 e a exclusão não imediata), a retenção do núcleo
    (`tentativas_login`/`auditoria_admin`/`sessoes`, R16/F3-T07) e os gaps de verificação de idade/encarregado, e
    assinar o checklist 5.2b/§11; sem isso o item 5.2 continua bloqueador do release.

## Decisões recentes

> Decisões do dono que valem para todas as fases: **`docs/financas/DECISOES-DONO.md`** (DD-01 a DD-11, 2026-12-02).
| Data | Decisão | Registro |
|---|---|---|
| 2026-11-24 | Finanças na stack existente, monólito modular, lançamento 4.0 com feature flag | ADR-0002 (web) |
| 2026-11-24 | Nomes em português | ADR-0004 (web) |
| 2026-11-24 | Espaço financeiro (`espaco_id`) | ADR-0005 (web) |
| 2026-11-24 | Isolamento código + RLS | ADR-0006 (web) |
| 2026-11-24 | Problem Details compatível em toda a API | ADR-0007 (web) |
| 2026-11-24 | dev-standards v2.0.0 como submódulo | ADR-0010 (web), ADR-0002 (mobile) |
| 2026-11-24 | Seletor de módulo Tarefas \| Finanças | ADR-0011 (web), ADR-0003 (mobile) |
| 2026-11-28 | Gate exige o submódulo `dev-standards` na tag registrada no `STACK.md`; CI usa `submodules: recursive`, `fetch-depth: 0` e `DEV_STANDARDS_TOKEN` | ADR-0010 |
| 2026-11-28 | F0-T02: `code` genérico por status nos erros legados; `message` atual mantido; Problem Details em toda a API, inclusive filtro, login e 404/405/415 | ADR-0007 |
| 2026-11-28 | F0-T02: testes de contrato só no backend; `-web`/`-mobile` não se aplicam; `ErroDominio` em `financas.dominio` + handler em `financas/config` | ADR-0007, ADR-0002 |
| 2026-11-28 | F0-T02 aprovada: handlers explícitos no `ErrosApi` (404/405/415/validação), sem `spring.mvc.problemdetails.enabled`; `X-Correlation-Id` só UUID válido | ADR-0007 |
| 2026-11-28 | F0-T02-api: testes de integração HTTP (sem MockMvc), handler de `HandlerMethodValidationException` e teste de contrato no PostgreSQL | ADR-0007 |
| 2026-11-28 | F0-T02-api `/testar`: 94 H2 + 8 PostgreSQL verdes; RISCO-01 corrigido (`codigo` UPPER_SNAKE); BUG-01 resolvido | ADR-0007 |
| 2026-11-28 | Revisão F0-T02: aprovada com ressalvas; 5xx de `ErroDominio` fail closed, CORS com `X-Correlation-Id`, headers `Allow`/`Accept`, `ErroDominio`/`ErroCampo` com `IllegalStateException` | ADR-0007 |
| 2026-11-28 | Auditoria de segurança: bypass confirmado e corrigido no `AutorizacaoFilter` (`UrlPathHelper` + fail closed); 98 H2 + 8 Postgres; RLS owner (F0-T06), enumeração/lockout/cadastro (F0-T09), logs/XFF/entidades/localStorage registrados | F0-T09 |
| 2026-11-28 | Hotfix de segurança no 3.3.1 antes da publicação: só a checagem de path no filtro antigo, mantendo `{"message"}`; não cherry-pick cego do arquivo com Problem Details | F0-T02 |
| 2026-11-28 | BUG-01: 404 de recurso de Tarefas/Categorias/Hábitos convertido para `RecursoNaoEncontradoException` (mensagem "Registro não encontrado. Atualize a lista.") | ADR-0007 |
| 2026-11-28 | **F0-T02 concluída:** Problem Details, `ErroDominio`, BUG-01, revisão e hotfix de segurança; 98 H2 + 8 PostgreSQL verdes; deploy após o 3.3.1 | ADR-0007, spec F0-T02 |
| 2026-11-28 | 3.3.1 sai da `release/3.3.1`; a main segue para a 4.0 e o deploy da API com Problem Details só acontece depois do 3.3.1 | ROADMAP-4.0 |
| 2026-11-29 | F0-T03: `/api/modulos` no núcleo com a interface `ModuloHabilitado` implementada por `FeatureFlagFinancas`; corpo plano `{"tarefas":true,"financas":<flag>}`; Bearer obrigatório sem RBAC extra | ADR-0002, ADR-0011, spec F0-T03 |
| 2026-11-29 | F0-T03: flag padrão `false` em todos os perfis (`MODULOS_FINANCAS_HABILITADO`); módulo desligado responde 404 Problem Details via `HandlerInterceptor` depois da autenticação | ADR-0002, ADR-0007, spec F0-T03 |
| 2026-11-29 | F0-T03: teste de arquitetura sem ArchUnit (scan com `java.nio.file`), cobrindo núcleo × `financas` e pureza de `financas.dominio` | ADR-0002, spec F0-T03 |
| 2026-11-29 | F0-T03 (revisão): 404 do guard idêntico ao de rota inexistente (mesmo `Content-Type` sem charset); flag vazia = `false` e valor inválido falha o boot; ids de módulo duplicado/reservado falham a inicialização | spec F0-T03, DECISOES-F0 D8/D9 |
| 2026-11-29 | F0-T03 (2ª revisão): prova do 404 usa controle fora de `/api/financas` (`/api/nao-existe`) e `Content-Type` literal; ids normalizados (`strip`+minúsculas, formato `^[a-z][a-z0-9-]*$`, reservado sem caixa); flag com `strip`/`isBlank` e NBSP = `false` | spec F0-T03, DECISOES-F0 D8/D9 |
| 2026-11-29 | F0-T03 (revisão): 405/415 ainda revelam rota mapeada com a flag desligada — correção adiada para a F1-T01; `CorsConfig` precisa de `Idempotency-Key` na F1-T01/F0-T07 | DECISOES-F0, spec F0-T03 (D10) |
| 2026-11-29 | F0-T04-web: leitura única de `GET /api/modulos` em `ModulosService` com falha fechada; seletor no topo da sidebar só com a flag ligada | ADR-0011, spec F0-T04, DECISOES-F0 (D11/D14) |
| 2026-11-29 | F0-T04-web: `/financas` é rota lazy dentro do `AppShellComponent`; com a flag desligada o `financasGuard` redireciona para `/home` (não cria tela de módulo indisponível) | ADR-0011, spec F0-T04, DECISOES-F0 (D12/D13) |
| 2026-11-29 | F0-T04-web: último módulo lembrado por aparelho em `localStorage` e retomado no máximo uma vez ao cair em `/home`; casca de Finanças honesta, sem mock | ADR-0011, spec F0-T04, DECISOES-F0 (D15/D16) |
| 2026-11-29 | F0-T04-web (revisão): estado de módulos limpo no `ngOnDestroy` do shell, timeout de 5 s na leitura, sem margem/deslocamento com a flag desligada e item Finanças na bottom nav só com a flag ligada | spec F0-T04, DECISOES-F0 (D17–D20) |
| 2026-11-29 | F0-T05: `espacos.dono_usuario_id` único identifica o espaço pessoal; criação idempotente por restrição única + transação `REQUIRES_NEW` + releitura, exposta em `GET /api/financas/espaco` (gatilho do "primeiro acesso ao módulo") | ADR-0005, spec F0-T05, DECISOES-F0 (D22–D24) |
| 2026-11-29 | F0-T05: V006 sem RLS — `espacos`/`espaco_membros` (e as futuras tabelas financeiras) recebem política na F0-T06, dona de RLS, `ContextoEspacoRls` e usuário de banco | ADR-0006, spec F0-T05, DECISOES-F0 (D21) |
| 2026-11-29 | F0-T05: exclusão de conta remove espaços em que o titular é o único `DONO` e o retira dos demais; núcleo chama a interface `ExclusaoContaModulo` implementada por `financas` (núcleo não importa o módulo); FK de `dono_usuario_id` sem cascade | ADR-0005, spec F0-T05, DECISOES-F0 (D25) |
| 2026-11-29 | F0-T05 (revisão): tipos de `espacos` fixados por `@JdbcTypeCode` (`CHAR`/`SMALLINT`) + `EspacoMapeamentoTests`, porque `columnDefinition` não protege o `ddl-auto=validate` contra `bpchar`/`int2` | spec F0-T05, DECISOES-F0 (D28) |
| 2026-11-29 | F0-T05 (revisão): só `uk_espacos_dono_usuario` com evidência positiva (nome/texto da unicidade + 23505) é corrida — constraint desconhecida/FK/CHECK/PK relançam; releitura com 3 tentativas e 10 ms de pausa; teste determinístico do conflito; README registra PostgreSQL 17 como pendente e a V005 entra na ordem | spec F0-T05, DECISOES-F0 (D29/D30) |
| 2026-11-29 | F0-T06: `V007__financas_rls.sql` com `ENABLE`/`FORCE ROW LEVEL SECURITY` e 4 políticas idempotentes por tabela; `espacos` lê por dono/associação (bootstrap por `app.usuario_id`, nunca só pelo contexto) e `espaco_membros` lê por `espaco_id`/`usuario_id` com escrita restrita ao espaço em contexto | ADR-0006, spec F0-T06, DECISOES-F0 (D31–D33) |
| 2026-11-29 | F0-T06: `ContextoEspacoRls` usa `set_config(..., true)` na transação corrente (equivalente a `SET LOCAL`), é no-op no H2 e falha fechado sem transação/conexão transacional; criação do espaço e exclusão de conta definem usuário e espaço | ADR-0006, spec F0-T06, DECISOES-F0 (D34) |
| 2026-11-29 | F0-T06: dois usuários de banco — `organiza_ai` (dono/migração) e `organiza_ai_app` (runtime, `NOSUPERUSER NOBYPASSRLS`, só DML + sequences); V007 só depois do backend novo com `DB_USERNAME=organiza_ai_app`, com validação por `pg_roles`/`pg_class`/`pg_policies` no guia de deploy | ADR-0006, spec F0-T06, DECISOES-F0 (D36) |
| 2026-11-29 | F0-T06 (auditoria A2/M1–M3): vínculo de `espaco_membros` exige próprio usuário + dono do espaço; `espacos` só o dono apaga/altera e a troca de dono exige `app.transferencia_posse`; `definirEspaco` confirma a associação | ADR-0006, spec F0-T06, DECISOES-F0 (D39/D42) |
| 2026-11-29 | F0-T06 (auditoria A1/M2/M5): `DB_USERNAME` sem default, verificação de startup do usuário restrito (`app.rls.exigir-usuario-restrito`), `espaco_membros` sem UPDATE e default privileges só SELECT/INSERT | ADR-0006, spec F0-T06, DECISOES-F0 (D40/D41/D43) |
| 2026-11-29 | F0-T06 (revisão): backup com role `organiza_ai_backup` (`BYPASSRLS`, só leitura), consultas manuais sob `FORCE` documentadas e teste Spring+JPA conectado como `organiza_ai_app` dentro de `PostgresIntegrationTests` | ADR-0006, spec F0-T06, DECISOES-F0 (D44/D45) |
| 2026-11-29 | F0-T07: `Moeda`/`Dinheiro` em centavos com `Math.addExact`/`subtractExact`, `HALF_UP` num único ponto (`Dinheiro.arredondar`), parcelamento com sobra na 1ª parcela e rateio por maior resto; `BigDecimal` só no arredondamento/formatação e `BigInteger` no produto do rateio | ADR-0003, ADR-0009, spec F0-T07, DECISOES-F0 (D49/D50) |
| 2026-11-29 | F0-T07: `V008__financas_idempotencia_auditoria.sql` com `auditoria_financeira` (append-only por privilégio, `REVOKE UPDATE/DELETE/TRUNCATE`) e `chaves_idempotencia` (PK `(espaco_id, chave)`), RLS `ENABLE`/`FORCE` por `app.espaco_id` e `GRANT` mínimo | ADR-0006, ADR-0008, spec F0-T07, DECISOES-F0 (D52) |
| 2026-11-29 | F0-T07: idempotência como serviço (`IdempotenciaFinanceira`), leitura em transação própria e efeito + chave em `REQUIRES_NEW` com a linha no fim; hash SHA-256 do JSON canônico e envelope `{"status","corpo"}` em `resposta JSONB`; `Idempotency-Key` no CORS | RN-100/101, spec F0-T07, DECISOES-F0 (D53/D54/D57) |
| 2026-11-29 | F0-T07: H2 usa espelho `v008-h2.sql` (mesmas colunas, guardado por teste) e `DialetoBanco` só para o cast `jsonb`; `@Version` documentado (RN-103) sem entidade especulativa — a escrita da trilha entra na F1-T01 | spec F0-T07, DECISOES-F0 (D55/D56/D48) |
| 2026-11-29 | F0-T08-web: funções puras em `financas/dominio` — formatação por `Math.trunc`/`% 100` com `Intl` só no símbolo/agrupamento (nunca `centavos / 100`); leitura pt-BR + ponto decimal da RN-002, sem `parseFloat` e sem negativos no campo; data por parse manual, sem `Date`/fuso | ADR-0003, ADR-0009, spec F0-T08, DECISOES-F0 (D60–D64) |
| 2026-11-29 | F0-T08-web: `app-campo-dinheiro` (valor inteiro de centavos ou `null`, máscara da direita para a esquerda, 15 dígitos, aria) e `app-campo-data` (`AAAA-MM-DD` ↔ `dd/mm/aaaa`, "Data inválida." no blur); erro/tocado dirigidos pelo formulário | spec F0-T08, DECISOES-F0 (D63/D64) |
| 2026-11-29 | F0-T08-web: `traduzirErroApi(HttpErrorResponse)` usa `message` só em 4xx, traduz `DADOS_INVALIDOS`/`CONFLITO`/`CHAVE_IDEMPOTENCIA_REUTILIZADA`/`NAO_AUTENTICADO`, mapeia `errors[]` para `campos` e devolve texto genérico em 5xx/rede, sem `detail` nem texto interno | ADR-0007, spec F0-T08, DECISOES-F0 (D65) |
| 2026-11-29 | F0-T08-web (revisão): Problem Details só para `400–499`, `campos` com protótipo nulo/50 itens/300 caracteres e texto sem controles/bidi; moeda normalizada com fallback `BRL` e escala 2 (`JPY` recusada); colagem usa o símbolo da moeda e o mesmo teto da digitação; data aceita colar `AAAA-MM-DD`/`dd/mm/aaaa` e valida no Enter | spec F0-T08, DECISOES-F0 (D67–D72) |
| 2026-11-29 | F0-T09: um único `docs/financas/THREAT-MODEL.md` cobre API e Web; a seção Mobile fica pendente de revisão/assinatura no `organiza-ai` e a tarefa fica 🟨 até lá | spec F0-T09, DECISOES-F0 (D73/D74/D79) |
| 2026-11-29 | F0-T09: cada ameaça tem teste existente, fase dona ou risco aceito com "revisar em"; "Mitigado" só para o que roda no gate local e "Mitigado (PG/CI)" para o que depende de PostgreSQL/Testcontainers | spec F0-T09, DECISOES-F0 (D75) |
| 2026-11-29 | F0-T09: 15 riscos aceitos (token em `localStorage`, retenção/PII, backup com `BYPASSRLS`, sem TLS app↔banco em loopback, XFF, rate limit, 405/415, contexto/papel, expurgo, flag, núcleo, env e pinning) e 8 itens de decisão do dono | spec F0-T09, DECISOES-F0 (D76/D77/D80) |
| 2026-11-29 | F1-T01: rotas de conta sob `/api/financas/contas` com `PUT` completo + `versao` obrigatória, arquivamento por `POST /arquivar`/`/desarquivar` e 404 indistinguível para conta de outro espaço | spec F1-T01, DECISOES-F1 (D3/D6/D14) |
| 2026-11-29 | F1-T01: dinheiro em centavos + moeda do espaço (422 `MOEDA_INCOMPATIVEL`), `cor` `#RRGGBB` e sem unicidade de nome; saldo inicial pode ser negativo (RN-010) | spec F1-T01, DECISOES-F1 (D4/D5) |
| 2026-11-29 | F1-T01: trilha via `AuditoriaFinanceiraService` (JDBC/jsonb), idempotência com `headers` no envelope (`Location`), expurgo de chaves de 24 h no contexto do espaço e rate limit de 60/min por conta (DD-02) | spec F1-T01, DECISOES-F1 (D8–D11) |
| 2026-11-29 | F1-T01: 405/415 com a flag desligada fechados por `HandlerExceptionResolver` do módulo (sem tocar no núcleo); controllers continuam mapeados e o guard segue como defesa | spec F1-T01, DECISOES-F1 (D12) |
| 2026-11-29 | F1-T01-web: `/financas` redireciona para `/financas/contas` (primeira tela real); casca da F0-T04 ficou sem rota e a remoção do arquivo é do dono (shell do executor bloqueia) | spec F1-T01 §12, DECISOES-F1 (D27) |
| 2026-11-29 | F1-T01-web: lista única com `incluirArquivadas=true` e grupos Ativas/Arquivadas; recarga após cada escrita | spec F1-T01 §12, DECISOES-F1 (D28) |
| 2026-11-29 | F1-T01-web: `Idempotency-Key` por payload, reusada em retentativa idêntica e renovada após sucesso/alteração; botão bloqueado no envio | RN-100/101, DECISOES-F1 (D29) |
| 2026-11-29 | F1-T01-web: saldo inicial negativo por checkbox de sinal + magnitude (campo da F0-T08 intacto) e prévia assinada | RN-010, DECISOES-F1 (D31) |
| 2026-11-29 | F1-T01-web: `PUT` sem `moeda` e com a `versao` lida; 409 recarrega a lista e encerra a edição | RN-103, DECISOES-F1 (D30/D32) |
| 2026-11-29 | F1-T01-web: 178 testes frontend verdes na entrega (193 após a rodada 1 e 200 após a rodada 2); sem backend, banco, migration ou dependência nova | spec F1-T01 §12.3 |
| 2026-11-29 | F1-T01-web (revisão/auditoria): foco no primeiro inválido e no "Confirmar", rótulos/aria de cor e ícone, `POST` preservado em 404/409 e `bloqueado` nas ações | spec F1-T01 §12.5, DECISOES-F1 (D38) |
| 2026-11-29 | F1-T01-web (auditoria): `Idempotency-Key` sem `Math.random` (fallback `crypto.getRandomValues`, 32 hex) e prova da ausência de storage financeiro (W4) | DECISOES-F1 (D37), THREAT-MODEL W4/§9.2 |
| 2026-11-29 | F1-T01-web (revisão): **193 testes frontend verdes** no gate `--frontend` e gate completo verde; nenhum teste enfraquecido | spec F1-T01 §12.3/§12.5 |
| 2026-11-29 | F1-T01-web (rodada 2 da revisão): `writeValue` limpa o erro local também no descarte, foco devolvido ao "Excluir"/título da lista com `Escape`, 401 reseta formulário e chave, `acoesBloqueadas` durante a recarga com mensagem de 409 preservada e evidência W4 honesta (**200 testes frontend**) | spec F1-T01 §12.6, DECISOES-F1 (D39–D44), THREAT-MODEL W4/§9.2 |
| 2026-11-29 | F0-T06 (correção pós-verificação PG): `espacos_leitura` também aceita `id = app.transferencia_posse`, porque o PostgreSQL exige que a linha nova do `UPDATE` passe no `SELECT` e o novo dono é outro usuário; `espaco_membros` não muda (a remoção do titular usa `usuario_id`) | ADR-0006, spec F0-T06, DECISOES-F0 (D86) |
| 2026-11-29 | F1-T02-api: `V010` com dois níveis, `@Version`, FK do pai `RESTRICT`, índice único parcial das raízes e RLS/`GRANT` no padrão da V009; a exclusão de conta remove filhas e raízes antes do espaço | RN-070/103, ADR-0006/0008, spec F1-T02, DECISOES-F1 (D46) |
| 2026-11-29 | F1-T02-api: conjunto padrão de 36 categorias semeado na criação do espaço, sem trilha e sem recriar depois de excluído; `Idempotency-Key` na criação e `versao` no `PUT`; natureza/pai imutáveis | RF-021, RN-100/103, DECISOES-F1 (D48–D50) |
| 2026-11-29 | F1-T02-web: lista plana da API agrupada no cliente (natureza → raiz → filhas) e "Mostrar arquivadas" ligado por padrão, porque o nome arquivado continua reservado | RF-03/RF-08, DECISOES-F1 (D62) |
| 2026-11-29 | F1-T02-web: `PUT` sem `natureza`/`categoriaPaiId` (opcionais no RC-04 e imutáveis na tela), evitando o 400 de `null` explícito na filha | RC-04, DECISOES-F1 (D63) |
| 2026-11-29 | F1-T02-web: 409 `CATEGORIA_DUPLICADA` acrescido do aviso de nome reservado por arquivada (comparação NFC + `strip` sensível a caixa, só para o texto) e sub-navegação `app-financas-nav` sem tocar no shell | reviewer #9/D60, DECISOES-F1 (D64/D66) |
| 2026-11-29 | F1-T02-web: **229 testes frontend verdes** na entrega (234 após a rodada de revisão) no gate `--frontend`; sem backend, banco, migration ou dependência nova; `problema-api.ts` intacto | spec F1-T02 §13, DECISOES-F1 (D65/D67) |
| 2026-11-29 | F1-T02-web (revisão): componente renomeado para `CategoriasFinanceirasComponent` (colidia com Tarefas), foco no título do formulário após salvar e no título da lista ao falhar a exclusão; subcategorias contadas com as arquivadas ("N ativas · M arquivadas") | reviewer #1/#3/#4/#7, DECISOES-F1 (D68/D69) |
| 2026-11-29 | F1-T02-web (revisão): sufixo de nome reservado só sobre `message` do servidor, `Escape` no contêiner da linha, `aria-label` no Cancelar e `/financas/categorias` coberta com a flag desligada | reviewer #6/#8/#10, DECISOES-F1 (D70/D71) |
| 2026-11-29 | F1-T02-web (revisão): **234 testes frontend verdes** (200 + 34), incluindo `acoesBloqueadas` na recarga provado por mutação; sem backend/banco | spec F1-T02 §13 |
| 2026-11-29 | F1-T03-api: lançamentos com FK composta por espaço `RESTRICT`, `pagoEm` como status, validação de conta/categoria/natureza/moeda, limites de texto/corpo (64 KB → 413) e guarda estática de log | RF-030/031/033, ADR-0003/0008, DECISOES-F1 (D72–D79/D81/D82) |
| 2026-11-29 | F1-T03-api: expurgo de IP/UA após 6 meses **por espaço**, com `GRANT UPDATE (ip,user_agent)` + política de RLS e job `@Scheduled` (DD-03/ADR-0012); a trilha continua append-only no resto | DD-03, ADR-0012, DECISOES-F1 (D80) |
| 2026-11-29 | F1-T03-api: **351 testes H2 verdes**; `--postgres` executa 33 e fica ignorado no ambiente (Ryuk/Colima) — CI/Docker antes do merge | spec F1-T03 §12 |
| 2026-11-29 | F1-T03-api (revisão): 409 do `DELETE` × edição concorrente provado com barreira no repositório (sem trilha na perdedora); expurgo de PII **um espaço por transação** com falha isolada, corte futuro recusado e bean do job condicionado à flag | RN-103, DD-03/ADR-0012, DECISOES-F1 (D85–D88) |
| 2026-11-29 | F1-T03-api (revisão): trigger `trg_auditoria_financeira_somente_pii` + autoria técnica (`criado_por`/`atualizado_por`) amarrada a `app.usuario_id`; índice global de expurgo removido (o `(espaco_id, ocorrido_em)` da V008 serve) | ADR-0008/0012, DECISOES-F1 (D90/D91) |
| 2026-11-29 | F1-T03-api (revisão): teto de **R$ 100 bi** por lançamento, `observacao` sem `<`/`>` e **limite real de 64 KB no chunked** (filtro com o mesmo 413); o 413 passou a consumir cota (rate limit antes do limite de corpo) | RN-001/RC-05/RC-08, D1, DECISOES-F1 (D89/D92/D93) |
| 2026-11-29 | F1-T03-api (revisão): guarda de log por instrução (multilinha + handler do núcleo); lista sem paginação fica como **risco aceito** com dono F1-T06 (único freio: `60 escritas/min`) e PII do núcleo (`sessoes`/`auditoria_admin`/`tentativas_login`) registrada como R16 (F3-T07) | DECISOES-F1 (D94–D96), THREAT-MODEL R16 |
| 2026-11-29 | F1-T03-api (revisão): **366 testes H2 verdes**, 0 falhas/erros/skips; os testes PG ficam ignorados no ambiente (40 reportados) — `--postgres` no CI/Docker antes do merge | spec F1-T03 §12 |
| 2026-11-29 | F1-T03-api (revisão 2): trigger da trilha aceita `ator_usuario_id` → `NULL` na exclusão de conta (FK) e as políticas de `lancamentos` exigem as **duas** colunas de autoria no INSERT e no UPDATE; `FormContentFilter` desligado e `usuarioId` lido só da query string; 413 chunked consulta a cota (429 quando esgotada); condição do job pelo parser da flag; trigger com comparação `to_jsonb`; guarda de log ampliada; `@Transactional` inertes removidos | ADR-0008/0012, DECISOES-F1 (D97–D101) |
| 2026-11-29 | F1-T03-api (revisão 2): **385 testes H2 verdes**, 0 falhas/erros/skips; os testes PG seguem ignorados no ambiente — `--postgres` no CI/Docker antes do merge (CA14) | spec F1-T03 §12 |
| 2026-11-29 | F1-T03-api (verificação final): form-urlencoded em escrita → **415** no `AutorizacaoFilter` (fecha o IDOR de `usuarioId` no corpo de Tarefas; 401 primeiro, sem ler o corpo); métodos internos do expurgo **package-private**; teste PG do expurgo pelo caminho público com dois espaços e falha isolada; novo cenário PG A1 **sob RLS com o role restrito**; autoria no espaço compartilhado registrada para a F4-T01 | ADR-0008/0012, DECISOES-F1 (D102–D106), spec F1-T03 (CA-form/CA13/CA14) |
| 2026-11-29 | F1-T03-api (verificação final): **388 testes H2 verdes**, 0 falhas/erros/skips; **36 testes PG** (17 do fluxo + 19 da base) ignorados no ambiente — `--postgres` no CI/Docker antes do merge (CA14) | spec F1-T03 §12 |
| 2026-11-29 | F1-T03-api (rodada final do security-auditor): **allowlist JSON** em escrita com corpo (form, multipart, `text/plain`, ausente/malformado → 415; JSON `charset`/`chunked` e `DELETE` sem corpo normais), fechando o IDOR de `usuarioId` por multipart e pelo `Content-Type` malformado que escapava do `parseMediaType`; carve-out da importação F3-T04 e dívida estrutural (`@RequestParam usuarioId` → usuário da sessão) registrados como R18 com dono F1-T10/tarefa própria | DECISOES-F1 (D107), spec F1-T03 (CA-form/§11), THREAT-MODEL (S2/I5/R7/R18/D1), USER-ACCOUNT-SECURITY |
| 2026-11-29 | F1-T03-api (rodada final): gate completo verde — **394 testes H2**, **234 testes Karma**, build/tsc verdes; **36 testes PG** seguem ignorados no ambiente (CA14) | spec F1-T03 §12 |
| 2026-11-29 | F1-T03-web: `/financas/lancamentos` com carga conjunta das três listas (`incluirArquivadas=true`), lista plana na ordem do servidor e sinal de exibição pelo tipo — sem filtros/totais/paginação (F1-T05/F1-T06) | spec F1-T03 §13, DECISOES-F1 (D108/D112) |
| 2026-11-29 | F1-T03-web: pago/pendente por checkbox + `pagoEm` (nulo = pendente); payload sem `pago`/`moeda`; `Idempotency-Key` por envio e `versao` no `PUT` | RN-100/103, DECISOES-F1 (D109/D111) |
| 2026-11-29 | F1-T03-web: conta/categoria arquivadas só na edição do lançamento que já as usa; categoria filtrada pela natureza e limpa ao trocar o tipo; aviso de RN-014 sem bloquear | RF-09/RN-014/RN-071, DECISOES-F1 (D110) |
| 2026-11-29 | F1-T03-web: 409/404 na edição saem e recarregam; `POST` preserva formulário/chave; 401 reseta; 409 de conta/categoria em uso exibido pela `message` nas telas de contas/categorias (com teste), sem mapa novo | ADR-0007, DECISOES-F1 (D113) |
| 2026-11-29 | F1-T03-web: **276 testes Karma verdes** no gate `--frontend` e gate completo verde (backend 394 H2); sem dependência/backend/migration; Tarefas/Admin intactos | spec F1-T03 §13, DECISOES-F1 (D115) |
| 2026-11-29 | F1-T03-web (revisão): formulário e títulos sempre montados (o "Carregando…" é do corpo da lista), com foco provado por `Subject`/`whenStable` após salvar, excluir e na recarga que falha; asserção do aviso de categoria corrigida e cenário positivo/negativo; aviso de conta só sem conta selecionável; `<form autocomplete="off">` (A4) | reviewer (médio + baixo + cosmético), spec F1-T03 §13, DECISOES-F1 (D114/D116) |
| 2026-11-29 | F1-T03-web (revisão): aceitos registrados — A1 (fallback da chave sem Web Crypto, D37/W11), A2 (`message` de 4xx sanitizada, W1/W6), A5 (paginação F1-T06, D94), A6 (rate limit por instância, R6/D4) e A7 (logout entre abas, W10); nenhum teste enfraquecido | `security-auditor` A1–A7, THREAT-MODEL §7 |
| 2026-11-29 | F1-T03-web (revisão): **283 testes Karma verdes** no gate completo (backend 394 H2 + package + tsc/build + 283 Karma); sem backend/migration/dependência | spec F1-T03 §13 |
| 2026-11-29 | F1-T04-api: `V012` aditiva sobre `lancamentos` (grupo/direção, CHECK do tipo ampliado, CHECKs do par, índice único parcial) sem tabela/política/`GRANT` novo; par `SAIDA`/`ENTRADA` na mesma transação com `Idempotency-Key`, `versao` das duas pernas, 422 `TRANSFERENCIA_MESMA_CONTA`/`MOEDAS_DIFERENTES` e edição/exclusão por `grupoId`; auditoria por perna e 422 `TRANSFERENCIA_EM_PAR` na rota individual; `pagoEm` (D75) e lista com os campos do grupo (aditivo) | spec F1-T04 §8, DECISOES-F1 (D117–D126) |
| 2026-11-29 | F1-T04-api (revisão rodada 1): defesa de entrada em `CamposLancamento`; `TransferenciaResponse` exige a mesma versão nas pernas (fail closed) e o `PUT` confere a versão antes das validações (409 na sessão velha); trilha asserida por perna/direção; replay sem `Location`; `-1`/`-teto` no CA-limite; §3.1 do deploy com a V012 antes do jar e guarda ordenada; gate full verde com **423 H2** e **283 Karma** | reviewer/security-auditor, spec F1-T04 §10, DECISOES-F1 (D127–D132) |
| 2026-11-29 | F1-T04-web: modo **Transferência** na tela de lançamentos (origem/destino/valor/data/`pagoEm`/descrição, sem categoria/observação), `Idempotency-Key` por envio, `PUT`/`DELETE` pela unidade (`grupoId`) com a `versao` das duas pernas e tipo travado na edição; lançamento comum não vira transferência | spec F1-T04 §12, DECISOES-F1 (D133/D135/D136) |
| 2026-11-29 | F1-T04-web: a lista consolida as duas pernas em **uma linha** na posição da primeira (valor neutro, `Origem → Destino`), com o par classificado em `completa`/`parcial`/`divergente` e somente leitura fora do canônico; sem filtro por conta/paginação (F1-T06) e sem somar saldos (F1-T05) | RF-03/RN-020/RN-022, DECISOES-F1 (D134/D143) |
| 2026-11-29 | F1-T04-web: contas arquivadas só na edição das já usadas, origem fora das opções de destino, aviso de moedas diferentes (422 é a autoridade), 422 da mesma conta no `contaDestinoId` e 409/404/401 no padrão das telas anteriores | RN-005/RN-022/D77, DECISOES-F1 (D137–D139) |
| 2026-11-29 | F1-T04-web: **313 testes Karma verdes** no gate `--frontend` (283 + 30: 6 de domínio com propriedade de 200 rodadas, 3 do serviço e 21 do componente); sem backend/migration/dependência e Tarefas/Admin/shell intactos | spec F1-T04 §12, DECISOES-F1 (D140/D141) |
| 2026-11-29 | F1-T04-web (revisão rodada 1): foco no campo marcado pelo servidor (`errors[]` de `contaOrigemId`/`contaDestinoId`) e aviso de erro focável; `parcial` × `divergente` na lista; nome acessível com contas + data; 409 do `DELETE`/422 `MOEDAS_DIFERENTES` cobertos; `Content-Type` JSON asserido; `readonly tipos` removido; gate full verde com **423 H2** e **313 Karma** (flake de `AdminApiTests` registrado) | reviewer/security-auditor, spec F1-T04 §12.6, DECISOES-F1 (D142–D148) |
| 2026-11-30 | F1-T05-api: `GET /api/financas/saldos` (somente leitura) com realizado na data (RN-010) e previsto na mesma data ancorado no realizado de hoje (RN-011), `data`/`incluirArquivadas` e totais = contas devolvidas (RN-015); sem rota por conta, sem migration e sem trilha | spec F1-T05 §8, DECISOES-F1 (D149–D153) |
| 2026-11-30 | F1-T05-api: "hoje" no fuso do espaço com `Clock` injetável (RN-080), sinal RN-012 no serviço (`SinalLancamento`) e agregação por tipo/direção no SQL; âncora dupla do realizado (competência + `pagoEm` na data inicial, RN-014); 2–3 consultas indexadas por conta | RN-012/RN-014/RN-080, DECISOES-F1 (D151/D152/D154/D155) |
| 2026-11-30 | F1-T05-api: `data` como texto `AAAA-MM-DD` validado na borda (400 `VALOR_INVALIDO` + `errors[data]`; vazio = hoje); domínio `CalculadoraSaldo`/`MovimentoSaldo` como referência comparada com a consulta no teste; **469 H2** e gate full verde (Karma 313); **40 testes PG** ignorados no ambiente (condição de merge no CI) | skill `organiza-financas-dominio`, spec F1-T05 §12, DECISOES-F1 (D156–D163) |
| 2026-11-30 | F1-T05-api (revisão rodada 1): `Clock` bean + `RelogioAjustavel` no H2/PG (previsto determinístico em 2025/2027), moeda divergente e `dataSaldoInicial` nulo falham alto antes da consulta, DTO montado no `SaldosResponseMapper` (teste de arquitetura), transferência na comparação agregada; borda de conta arquivada e fator contas × consultas na F1-T08 | reviewer/security-auditor, spec F1-T05 §12.6, DECISOES-F1 (D161–D164) |
| 2026-11-30 | F1-T05-api (verificação final): estouro de dado gravado na leitura vira 500 `ERRO_INTERNO` com correlação (nunca 422) e o mesmo furo da moeda corrompida (D160) foi fechado — original como suprimido, porque o Spring casa handler pela cadeia de causas; `RelogioAjustavel` sem execução paralela e teto do saldo inicial com a F1-T10/owner | verificação final (orquestrador), spec F1-T05 §12.7, DECISOES-F1 (D165) |
| 2026-11-30 | F1-T05-web: card **Saldos** em `/financas/contas` (sem rota nova) com data de referência, "Ver saldo", "Hoje" e "Incluir arquivadas"; o campo recebe o `hoje` do servidor e a data aplicada fica separada da digitação; recarga dos saldos após escrita de conta | spec F1-T05 §13, DECISOES-F1 (D166/D167/D169/D171) |
| 2026-11-30 | F1-T05-web: valores e totais **literais** do servidor, sem soma no cliente; `incluirArquivadas` controla lista/total (RN-015), `errors[data]` marca o campo, erro dos saldos não esconde a lista e valor não seguro vira `—` (W4) | RN-001/RN-015/ADR-0003/ADR-0007, DECISOES-F1 (D168/D170) |
| 2026-11-30 | F1-T05-web: **325 testes Karma verdes** no gate full (313 + 12: 3 do `SaldoFinanceiroService` e 9 do componente); sem backend/migration/dependência e Tarefas/Admin/shell intactos | spec F1-T05 §13, DECISOES-F1 (D172/D173) |
| 2026-11-30 | F1-T05-web (revisão rodada 1): data **pedida** no retry/recargas (a da resposta só no rótulo), primeira carga preserva digitação, shape da resposta vira erro genérico com retry, região viva persistente + `aria-busy`, copy "incluídas no saldo" e moeda sem escala 2 = `—`; `data`/`incluirArquivadas` fora da URL (dono F1-T06) | reviewer/security-auditor, spec F1-T05 §13.6, DECISOES-F1 (D174–D177) |
| 2026-11-30 | F1-T05-web (revisão rodada 1): **334 testes Karma verdes** no gate full (325 + 9 do componente); nenhum teste enfraquecido; Tarefas/Admin/shell e backend intactos | spec F1-T05 §13.6, DECISOES-F1 (D175/D177) |
| 2026-11-30 | F1-T06-api: consulta `/financas/lancamentos/consulta` com cursor keyset `(data,id)`, `limite` 50/100, filtros de período/conta/categoria (raiz inclui filhas)/status/tipo/texto e `temMais` sem `COUNT`; rota antiga mantida em array com teto de 1.000 e 422 `CONSULTA_MUITO_AMPLA` acima | RF-032, D94, DECISOES-F1 (D179–D182/D188) |
| 2026-11-30 | F1-T06-api: histórico de alterações lido da `auditoria_financeira` em `id desc`, com antes/depois e autor, **sem IP/UA/espacoId**; lançamento alheio/excluído é 404 e a leitura não grava trilha | RF-033/RN-112, ADR-0008/DD-03, DECISOES-F1 (D184) |
| 2026-11-30 | F1-T06-api: ações em lote atômicas (`MARCAR_PAGO`/`MARCAR_PENDENTE`/`MUDAR_CATEGORIA`/`EXCLUIR`) com `versao` por item, 1..100, transferência recusada em par e uma trilha por item; a cota do DD-02 é consumida **por item** | RN-021/RN-103/RN-112, DD-02, DECISOES-F1 (D185/D186) |
| 2026-11-30 | F1-T06-api: gate **full verde** (backend **501 H2** = 472 + 29 de cursor/erros/limite, consulta, histórico, lote, cota, item nulo e corrida; frontend/Admin inalterados, Karma 334); sem migration/entidade/dependência e Tarefas/Admin intactos; `--postgres`/CA13 pendente de CI | spec F1-T06 §12, DECISOES-F1 (D178–D195) |
| 2026-11-30 | F1-T06-api (revisão rodada 1): `itens:[null]` → 400 `DADOS_INVALIDOS` (`errors[itens[i]]`) + guarda no serviço, sem cota por item; contrato de erro do lote fixado (`DADOS_INVALIDOS` × `VALOR_INVALIDO`); histórico valida `limite`/`cursor` antes do 404 e `ocorridoEm` ISO-8601; `GET/PUT/DELETE` no caminho literal do lote → 405; última página cheia/acento negativo/corrida real do `@Version` (`TransactionTemplate`, 409 sem efeito) cobertos; `LimitesConsulta` (50/100) e `Deprecation: true` na rota legada; D187/spec §9 sem `COUNT` | reviewer/security-auditor, spec F1-T06 §12, DECISOES-F1 (D191–D195) |
| 2026-11-30 | F1-T06-web: lista migrada para `/consulta` (cursor keyset, filtros de período/conta/categoria/status/tipo/texto, "carregar mais" sem repetir), seleção múltipla com lote atômico, diálogo de histórico por perna e filtros estruturados na URL (texto em memória); **365 Karma** no gate full e nenhum arquivo de backend/migration/Tarefas/Admin | spec F1-T06 §13, DECISOES-F1 (D196–D203) |
| 2026-11-30 | F1-T06-web (revisão rodada 1): trap de Tab trata título/foco externo como antes do primeiro; back/forward preserva o texto e a URL inválida é canonicalizada com `replaceUrl`; 404 de conta/categoria do link descarta o recorte e recarrega uma vez; histórico sem `grupoId` desabilitado; `errors[categoriaId]` do 409 do lote preservado; `@let` nos campos do histórico; 401 em leitura limpa listas/seleção e fecha o diálogo; `Retry-After` limitado a 0–3600; **risco aceito R21** para `?texto=` no access log (dono infra/F1-T10) | reviewer/security-auditor, spec F1-T06 §13, DECISOES-F1 (D204–D213) |
| 2026-11-30 | F1-T06-web (revisão rodada 1): **376 testes Karma verdes** no gate full (365 + 11); nenhum teste existente enfraquecido; Tarefas/Admin/shell e backend intactos | spec F1-T06 §13, DECISOES-F1 (D214) |
| 2026-11-30 | F1-T07-web: ajuste de saldo no formulário da tela de lançamentos (direção, valor, data, conta, descrição; `pagoEm` nulo = pendente; `Idempotency-Key`), exibição com sinal/“Sem categoria”, filtro `tipo=AJUSTE`, linha fora do lote e edição/exclusão por `/ajustes/{id}` com `versao`/409; **397 Karma verdes** (376 + 17 da entrega + 4 da rodada 1) e gate completo (`bash scripts/verify-premium.sh`) verde; sem backend/migration/dependência, flag continua desligada até a `-mobile` | spec F1-T07 §14, DECISOES-F1 (D233–D242) |
| 2026-11-30 | F1-T08-web: tela `/financas/resumo` sobre `GET /api/financas/resumo` (só formatação, sem somar; blocos ativas/arquivadas, previsto, receitas/despesas/resultado, categorias por raiz e próximas contas com link para a lista filtrada da F1-T06); `/financas` continua abrindo `contas` (D27) e o nav ganhou Resumo (D257); W4/401, shape inválido e retry; **397 → 419 Karma** (22 novos) e gate full verde; sem backend/migration/dependência | spec F1-T08 §13, DECISOES-F1 (D257–D262) |
| 2026-11-30 | F1-T08-web (rodada 1): label in name no link da próxima conta, `null`/omitido no shape, `dataApiValida` + tetos 10/1.000, `formatarData` com `—` e tabela de 11 casos de shape + retry; **434 Karma**; foco após erro/retry e `[queryParams]` por método como dívida consciente da F1-T10 | spec F1-T08 §13.5/§13.6, DECISOES-F1 (D262) |
| 2026-12-01 | F1-T09-web: lançamento rápido como **o formulário existente preparado** (`Alt+N` + `?novo=1` + botão "Lançamento rápido", sem modal/rota/backend), com despesa/data de hoje/pendente, conta/categoria lembradas em memória, foco na descrição e Enter pelo `ngSubmit`/`Idempotency-Key`; rápido só de receita/despesa e saída para o completo; **444 Karma** (434 + 10) e gate full verde (backend 559 H2 inalterado) | spec F1-T09 §12, DECISOES-F1 (D263–D268) |
| 2026-12-01 | F1-T09-web (rodada 1): categoria da nova natureza reaplicada ao trocar despesa ↔ receita; rascunho de transferência/ajuste **preservado** pelo atalho/botão (com `preventDefault` só quando o rápido age); `?novo=1` não aplica sobre formulário digitado (carga/erro + retry); `?novo=1` só no `ngOnInit`; **450 Karma** (444 + 6) e gate full verde | reviewer/security-auditor, spec F1-T09 §12.8, DECISOES-F1 (D269/D270) |
| 2026-12-01 | F1-T10-api: escopo só API (E2E HTTP no H2, isolamento geral, cenário PG sob RLS e checklist); `-web`/`-mobile` nas próprias partes e a tarefa segue 🟨 | spec F1-T10 §12, DECISOES-F1 (D271) |
| 2026-12-01 | F1-T10-api: E2E em classes novas com `HttpClient` e relógio fixo; PG com aplicação secundária como `organiza_ai_app` (`FORCE` + política); sem dependência nova | spec F1-T10 §12.2/§12.4, DECISOES-F1 (D272) |
| 2026-12-01 | F1-T10-api: 404 de outro espaço idêntico ao inexistente (status/`code`/`message`), sem vazar nome/descrição/valor e com estado/trilha intactos; filtro `contaId`/`categoriaId` alheio é 404 (contrato da F1-T06) e o previsto sem `data` é o de hoje (RN-011) | spec F1-T10 §12.3, DECISOES-F1 (D273) |
| 2026-12-01 | F1-T10-api: `CHECKLIST-RELEASE-4.0.md` verificável (versão/3.3.1, migrations/roles/`ddl-auto`, RLS/`FORCE`, flag, LGPD/privacidade, CI, dívidas P1–P11, web/mobile, R14, assinaturas) | spec F1-T10 §12.5, DECISOES-F1 (D274) |
| 2026-12-01 | F1-T10-api: R14 (pinning) mantido **aceito até o 4.0**, com decisão final e ações no build 4.0 do `organiza-ai`; ATS/token/backup/caches/guarda de build/revisão humana do threat model mobile no §10 do checklist (dono `organiza-ai`) | THREAT-MODEL R14/§8, DECISOES-F1 (D275) |
| 2026-12-01 | F1-T10-api: decisões de produto P1–P11 (rota legada, teto `2^53-1`, entrada do módulo, p95/índice/`REPEATABLE READ`, N+1 do lote, R21, rate limit por instância, CSP, Expo/P0 3.4, rota individual, ids do histórico) registradas com opção/recomendação/dono/gatilho, **sem implementação** | CHECKLIST-RELEASE-4.0 §7, DECISOES-F1 (D276) |
| 2026-12-01 | F1-T10-api: **3 testes H2 + 1 PG** (559 → **562 H2**, linha do Maven `Tests run: 608, Skipped: 46`; 45 → **46 PG**, ignorados no ambiente por Ryuk/Colima) e gate full verde; nenhum bug de produção, teste enfraquecido ou arquivo de Tarefas/Admin/frontend | spec F1-T10 §12.5/§12.6, DECISOES-F1 (D277, D278) |
| 2026-12-01 | F1-T10-api (rodada 1): `mesmo404` com `code` `NAO_ENCONTRADO` + valores de A, 200 do dono antes do par de 404 (categoria/lançamento/transferência/ajuste), `contaB1 → contaB2` no `PUT` alheio, ids de A no corpo das criações → 404 sem criar em B, mesma `Idempotency-Key` em A e B (201 nos dois), bloco de centavos ímpares `123457` e trilha por `entidade`/`operacao` (2 pernas); PG compara `code`/`message` e usa `@postgres.invalid`; checklist com P12–P15 (R17/R18/R10/W10), supply chain §6.6 e print da branch protection; threat model 23 `@Test`/46 no gate | reviewer/security-auditor (rodada 1), spec F1-T10 §6/§12, DECISOES-F1 (D279) |
| 2026-12-01 | F1-T10-web: E2E de tela integrado (`financas-mvp.e2e.spec.ts`, 8 cenários) com rotas lazy/componentes reais e `HttpTestingController` (navegação, carga/erro/retry/vazio, contas/categorias, lançamentos, transferência, ajuste, histórico com `Escape`/foco, `Alt+N`/`?novo=1`, lote, 401/W4, saldos/resumo e flag desligada); roteiro manual `E2E-WEB.md`; sem dependência nova e flag `false` | spec F1-T10 §13, DECISOES-F1 (D280, D284) |
| 2026-12-01 | F1-T10-web: dívidas da F1-T08 fechadas — foco no erro/carregando/título do resumo (`tabindex="-1"`, `ViewChild`) e `[queryParams]` materializado/estável; 3 testes de regressão, sem mudança de contrato | spec F1-T10 §13.5, resumo.component.spec, DECISOES-F1 (D281) |
| 2026-12-01 | F1-T10-web: §8 do checklist em 8.1–8.12 (evidência × execução manual × dívidas dono/gatilho; P1–P15 preservadas) e **11 testes novos / 461 Karma** com gate full verde; backend/banco intocados | CHECKLIST-RELEASE-4.0 §8, spec F1-T10 §13.4/§13.7, DECISOES-F1 (D282, D283, D284) |
| 2026-12-01 | F1-T10-web (rodada 1): previsto do `E2E-WEB.md` §4 com `data=30/11` **e** valores de hoje (Corrente `R$ 2.995,00`/total `R$ 3.495,00`), W5 alinhado à RN-015/§4 (conta descartável, cartão arquivado até W15), foco de Contas como dívida no 8.11, W19/build de produção só no ensaio; badge "Pendente" e "Corrente → Poupança" conferidos dentro de `li.lancamento-item.transferencia`; spy de `Storage` antes do harness/navegação (3/7/8); spec nova do wiring de `app.routes.ts`; referências `§3.6`→`§6`, `§8.3`→`§8.9`, `P8/§6.5`→§6.5 do `THREAT-MODEL.md` e PII de `usuario` vinculada a R1/P8; **12 testes novos / 462 Karma** | reviewer/security-auditor (rodada 1), spec F1-T10 §13.7/§13.8, DECISOES-F1 (D285) |
| 2026-12-02 | F1-T11-api: teto `2^53-1` no padrão de `@CentavosInteiros` (com `minimo` simétrico) e em `LimiteCentavos.TETO_SEGURO`; 400 `DADOS_INVALIDOS`/`VALOR_INVALIDO` por campo no saldo inicial, limite inclusivo e mensagem com a faixa; sem migration/backfill (dado legado lido como antes); tetos de R$ 100 bi do lançamento/transferência/ajuste inalterados e JSON numérico mantido | DD-05, spec F1-T11, DECISOES-F1 (D291–D298) |
| 2026-12-02 | F1-T11-api (rodada 1): exemplo de Problem Details canônico (`type` da base de erros, `detail`/`message` de validação); T5 qualifica o teto como regra de **entrada** (agregados/dado legado = F3-T03); notas de revogação em F1-T01/F1-T03; mensagem padrão de `@CentavosInteiros` com a faixa num único ponto; `CA-postgres` desmarcado; JSON `isIntegralNumber`, os dois lados do serviço e idempotência cobertos; modelo de dados e Javadoc do setter atualizados | reviewer/security-auditor (rodada 1), spec F1-T11 §12, DECISOES-F1 (D299–D305) |
| 2026-12-02 | F1-T13-web: CSP da SPA versionada (bloqueio × report-only com a mesma política, no `server` por causa da herança do `add_header`) e `log_format` sem query + `location /api/financas/` (contexto `http`/`server`); verificação `build:verificar-csp` confere os trechos, o build de produção sem inline/origem externa e **abre o `dist/` no Chrome sob a política**, com controle negativo e report-only — **63 verificações, 0 falhas** e mutação reprovando; sem dependência/backend/banco e sem entrar no gate | DD-07/DD-08, spec F1-T13, DECISOES-F1 (D328–D333) |
| 2026-12-02 | F1-T13-web (rodada 1): verificador exige **exatamente** as 12 diretivas (extra/repetida e `script-src-elem`/`script-src-attr` reprovam; `unsafe-inline` só em `style-src`; um header ativo por arquivo; extratores ignoram `#`); `location ^~ /api/financas/` com `nginx -T \| grep 'location ~'`; residual do **`error.log`** (query em 5xx/timeout/499) registrado em R21/P6; `$uri` decodificado/normalizado (sem log forging); validação dos cinco headers; `SIGINT` limpa perfis do Chrome — **79 verificações, 0 falhas** e mutação com 7 falhas | DD-07/DD-08, spec F1-T13 §12, DECISOES-F1 (D334–D340) |
| 2026-12-02 | F1-T14-api: `docs/deploy/backup/` com script (dump `-Fc` da role de backup → `pg_restore -l` + smoke de `espacos`/`contas_financeiras`/`lancamentos` → **age com a chave pública antes de sair da VM** → apaga o claro → `rclone copyto` S3 do **só `.age`** → confere tamanho remoto → poda local 14 dias no início), units (oneshot endurecido, timer 02:30 America/Sao_Paulo persistente) e exemplos só com marcadores; guia reescrito com custódia da chave fora da VM e **restauração do arquivo baixado** (`age --decrypt` + `pg_restore --no-owner --no-acl` em banco isolado); sem migration/API/cliente/dependência da aplicação | DD-10, spec F1-T14, DECISOES-F1 (D341–D348, D350) |
| 2026-12-02 | F1-T14-api (teste): `BackupCriptografadoTests` (**7 testes** H2 no gate) guarda ordem poda→cifra→remoção→envio, `copyto` só do `.age`, três tabelas, `--no-password`, `trap`, `unset`, 14 dias local, ausência de `rclone delete`, recusa de chave privada/`--passphrase`/`age-keygen`, `0600`, units e guia; **`--backend` 573 H2 (566 + 7)**; mutação (envio em claro, `--passphrase`, chave privada no README) → **3 falhas** revertidas | DD-10, spec F1-T14 §10/§12, DECISOES-F1 (D349) |
| 2026-12-02 | F1-T14-api (rodada 1): **A1** log do backend não tem o dono trocado (`organiza:organiza`), **M1** smoke das três tabelas com nota pré-4.0, **M2** poda cedo/um claro, **M3** download com nome, **M4** `--no-owner --no-acl`, **M5** 573 H2; baixos (`--no-password`, trap, unset da senha, `Documentation`, `100755`, `TZ`, texto do `--verificar`/poda e teste de segredo) | reviewer (rodada 1), spec F1-T14, DECISOES-F1 (D351–D357) |
| 2026-12-02 | F1-T14-api (rodada 2, segurança): application key **sem `deleteFiles`** + **Versioning/Object Lock** (condição de release) + script só com `copyto`; **SHA-256** do `.age` (`*.sha256` 0600 + log, hash guardado fora da VM, `sha256sum -c` antes de decifrar); LGPD do B2 (operador/transferência internacional/14-30/exclusão não imediata/RIPD); restauração com `DELETE FROM sessoes`/`tentativas_login`, rotação de senhas e trigger/`GRANT`s da auditoria; recusa de `AGE_SECRET_KEY`/`AGE_IDENTITY`/identidades óbvias, destinatário `root:root` e fingerprint; unit com `CapabilityBoundingSet=`, `PrivateDevices`, `ProtectProc`, `ProcSubset`, `RestrictAddressFamilies`, `SystemCallFilter`, `RestrictNamespaces`, `LimitCORE` e teste pelo valor efetivo; baixos (`set -a` fora, loopback/`PGSSLMODE`, `shred`, `-maxdepth 1 -xdev`, precedência do `backup.env`) | security-auditor (rodada 2), spec F1-T14, DECISOES-F1 (D358–D365) |
| 2026-12-02 | F1-T15-web: política/termos passam a cobrir **dados financeiros** (contas, categorias, lançamentos, transferências/ajustes, trilha e PII IP/UA em 6 meses), finalidades/bases legais, retenção (conta; backup **14/30**; exclusão não imediata com reconciliação), exclusão de conta (espaço/trilha, DD-03), exportação (F3-T03) e **B2 operador + transferência internacional** com chave fora do servidor; termos delimitam o escopo da 4.0 (**sem banco/Open Finance/movimentação/aconselhamento**, DD-11); `/excluir-conta` lista os dados financeiros; inventário interno novo; **sem backend/banco/dependência** | spec F1-T15, DECISOES-F1 (D366–D371) |
| 2026-12-02 | F1-T15-web: checklist de release aplica **DD-04 a DD-11** (§5.2a texto × 5.2b revisão jurídica/RIPD/assinatura, §5.3/DD-09, §5.5/DD-10, §5.8/DD-11, §7.1 e P1–P16 "Decidida (DD-xx)"); threat model §6/R1 atualizado; **7 testes Karma novos/469 no total** (5 da política/termos + 2 da exclusão) e gate full verde; Tarefas/Admin/backend intactos | spec F1-T15 §12, CHECKLIST-RELEASE-4.0, DECISOES-F1 (D372–D375) |
| 2026-12-02 | F1-T15-web (auditoria, rodada 1): **1 alto** fechado — a retenção pública deixa de prometer 6 meses para tentativas/login/registros do núcleo e passa a refletir o código (6 meses só para a PII da trilha financeira; tentativas removidas por e-mail na exclusão, autoria da auditoria administrativa anonimizada, sessões até expirar/revogar, R16/F3-T07); 5.2a aberto e 5.2b com R16/DPA-região-art. 33/verificação de idade/DPO; B2 "quando ativado", backup "até 30 dias conforme o lifecycle" (30 como condição de release), armazenamento local/XSS, inventário com idempotência/logs Nginx/observação/snapshot/backup em claro, exclusão assistida e hint de minimização; **4 testes novos/473 Karma** e gate full verde | auditoria da F1-T15-web, spec §13, DECISOES-F1 (D376–D382) |
| 2026-11-20 | Edição de lançamentos com auditoria; `HALF_UP`; sobra na 1ª parcela; RN-030 próxima fatura | ADR-0008, ADR-0009 (web) |

## Pendências e riscos conhecidos
- **F1-T14 — instalação do backup cifrado e restauração do arquivo baixado (dono, antes do flag):** os artefatos
  estão **versionados e testados** (`docs/deploy/backup/`, `BackupCriptografadoTests` 7 testes + mutação; `--backend`
  573 H2) e o guia é `docs/DEPLOY-VM-BACKUP.md`; **nada foi instalado na VM** e **nenhuma conta/bucket foi criada**.
  Falta o dono: criar o bucket privado + application key (S3, **sem `deleteFiles`**) com **Versioning + Object Lock**
  compatível com o lifecycle, gerar a chave do `age` **fora da VM** e instalar só a pública, preencher
  `backup.env`/`rclone.conf` `0600`, rodar `--verificar` e o primeiro backup, **guardar o hash SHA-256 do `.age` fora
  da VM**, **baixar `.age` + `.sha256` e restaurar** num banco isolado (§7, com `sha256sum -c` +
  `--no-owner --no-acl`, limpando `sessoes`/`tentativas_login`) e assinar §2.1/§5.5. **Não troque o dono de
  `/var/log/organiza-ai`** (é `organiza:organiza`; o backend perde o log). **Perder a chave privada deixa os backups
  irrecuperáveis** (por desenho); a retenção remota depende do lifecycle/Object Lock (30 dias) e não há alerta externo
  (o sinal é `systemctl --failed`/log). O R3 e o **T8** só fecham com a imutabilidade e a restauração feitas; a
  LGPD do B2 (operador/transferência internacional/exclusão não imediata) e o RIPD são pendência do dono.
- **F1-T13 — aplicação da CSP e do log sem query (dono, janela de deploy):** os trechos estão **versionados e
  testados** (`docs/deploy/nginx/`, `cd frontend && npm run build && npm run build:verificar-csp` → 79 verificações)
  e o runbook é `docs/financas/CSP-E-NGINX.md`; **nada foi aplicado no Nginx**. Falta o dono: report-only no
  ensaio + console sem violação, bloqueio no deploy, `nginx -t`/`reload`, `nginx -T | grep 'location ~'`, conferir o
  `financas-access.log` sem query **e o residual do `error.log`** (5xx/timeout — aceito, suprimir perderia o detalhe
  do erro) e validar os **cinco headers** (P6/P8 do checklist). A verificação **não** entrou no gate (D331); o
  `style-src 'unsafe-inline'` é necessário para os estilos de componente do Angular (D328) e não habilita script.
- **F1-T10 — `-mobile`, execução manual no navegador e decisões do dono (condição de release):** a `-api` entregou o
  E2E do MVP, o isolamento geral, o cenário PG e o `CHECKLIST-RELEASE-4.0.md`; a `-web` entregou o E2E de tela
  integrado, o roteiro `E2E-WEB.md` e a §8 verificável. Ficam `F1-T10-mobile` (app/aparelho) e a execução manual do
  roteiro (8.2/8.4/8.8/8.12) com a flag ligada no ensaio. O `--postgres` compila **46 testes**, todos ignorados no
  ambiente (Ryuk/Colima): rodar no job `web-postgres` com `skipped="0"` antes do merge. As decisões de produto
  P1–P16 foram tomadas (DD-04..DD-11) e a privacidade/termos foi entregue na F1-T15-web — a **revisão jurídica/RIPD e
  a assinatura** são do dono; a **supply chain** (§6.6) é mudança de CI com o dono segurança/CI; R14/pinning e os gaps do
  `THREAT-MODEL-MOBILE.md` têm dono no `organiza-ai` (§10 do checklist). Spec F1-T10 §12.6/§13.6;
  decisões D271–D284.
- **F1-T11 — agregados acima de `2^53-1` e dado legado (baixo):** a DD-05 limita a **entrada**; a soma de várias
  contas no teto pode, em tese, passar do inteiro seguro (o servidor continua exato e o cliente mostra `—`). Volume
  irreal no espaço pessoal; revisar na **F3-T03 (exportação)**. Não há backfill: conta gravada acima do teto (só em
  desenvolvimento, a 4.0 não foi publicada) segue lida como antes e só corrige pela edição (que exige a faixa) ou
  SQL manual do dono.
- **F1-T08 — `--postgres`/performance (condição de merge):** `resumoFinanceiroNoPostgreSQL` (fluxo/isolamento) e
  `resumoAgregadosPorEspaco` (RLS) estão escritos e os **45 testes PG** ficaram ignorados no ambiente (Ryuk/Colima);
  rodar `bash scripts/verify-premium.sh --postgres` no job `web-postgres` antes do merge. Medir p95 com 10 mil
  lançamentos e avaliar consulta única/índice, `REPEATABLE READ` e o teto `2^53-1` na **F1-T10/owner**
  (D155/D165/D248); o N+1 do lote da F1-T06 não é usado pelo dashboard e segue com a F1-T10 (D249). A
  **`-web` foi entregue em 2026-11-30** (spec F1-T08 §13; D257–D262) e a `-mobile` do resumo continua pendente;
  `/saldos` e Tarefas/Admin intactos; threat model R22.
- **F1-T08-web — dívidas conscientes (fechadas na F1-T10-web, 2026-12-01):** foco após erro/retry (o botão "Tentar
  novamente"/card focado saía do DOM e o foco caía no `body`) e `[queryParams]` chamando
  `filtrosDaCategoria`/`filtrosDaProxima`/`filtrosDoMes` (objeto novo a cada detecção de mudanças). A `-web` da
  F1-T10 corrigiu com `tabindex="-1"` + `ViewChild` (erro → carregando → título) e materialização dos filtros na
  resposta (objeto estável), com 3 testes de regressão; sem mudança de contrato. Registro na spec F1-T10 §13.5
  (D281) e na spec F1-T08 §13.5/§13.6 (D262).
- **F1-T09 — `-mobile` (concluída) e dívidas baixas (dono F1-T10/owner):** o botão "+" na aba de Finanças do app
  (`organiza-ai`) foi entregue em 2026-12-01 (ver entrega abaixo); o atalho global de Finanças via `app-financas-nav`
  e o alinhamento da data padrão do rápido ao `hoje` do fuso do espaço (hoje usa `dataHojeApi`, como o formulário
  completo da F1-T03) ficam para a F1-T10/owner. A memória de conta/categoria é só em memória (por usuário, sem
  storage) e a flag continua `false`. O `?novo=1` é lido só no `ngOnInit` (navegar para a
  mesma rota com a tela montada não reaplica; o botão "Lançamento rápido" cobre a descoberta). Spec F1-T09
  §12.5/§12.8; decisões D263–D270.
- **F1-T03 (assimetria de contrato, baixa):** o `PUT` individual de lançamento confere a `versao` depois de resolver
  conta/categoria/moeda/arquivamento, então uma sessão velha pode receber 404/409 enganoso em vez de
  `CONFLITO_CONCORRENCIA`; a transferência já confere logo após carregar o par (D129). Corrigir junto da F1-T06 (lista/
  filtros) ou na próxima edição de `LancamentoFinanceiroService`, com teste de versão vencida + conta inexistente.
- Checkstyle/Spotless no backend e lint/Prettier no frontend continuam pendentes (dívida P2); tarefa própria
  antes da Fase 1, a criar no roadmap.
- Usuário do PostgreSQL de produção sem privilégio de dono/sem BYPASSRLS antes de ligar Finanças (ADR-0006).
- **F1-T15 — política/termos: revisão jurídica, base legal/RIPD e assinatura (dono, antes do flag):** o texto de
  `/privacidade`, `/termos`, `/excluir-conta`, Perfil e o hint do lançamento está **versionado, testado
  (11 novos/473 Karma) e corrigido na rodada 1**; inventário `docs/privacy/data-inventory.md`. A retenção pública
  agora reflete o código (**6 meses só para a PII da trilha financeira**; tentativas/login, auditoria administrativa
  e sessões conforme o núcleo/R16) e o B2 aparece **quando o backup estiver ativado**. Falta o dono validar a base
  legal/RIPD (operador, **DPA/cláusulas**, **região/país**, **art. 33**), a retenção do núcleo (R16/F3-T07), os gaps
  de verificação de idade/encarregado e assinar o checklist 5.2b/§11; a flag não liga antes disso.
- ID do modelo DeepSeek no `opencode.jsonc`.
- Publicação do 3.3.1 ainda pendente (sai da `release/3.3.1`; não bloqueia a main, mas bloqueia o primeiro
  deploy da 4.0).
- Deploy da API com Problem Details (F0-T02) só depois do 3.3.1 publicado.
- **Alto (latente):** RLS inócuo se a aplicação for owner das tabelas; `FORCE RLS`/role de migração antes da V006 (F0-T06).
  **Resolvido na F0-T06** (`V007` + `FORCE` + `organiza_ai_app` sem `BYPASSRLS`); resta validar em PostgreSQL real
  (CI/Docker) e executar a janela de deploy na ordem do guia.
- **Médios pré-existentes:** enumeração no login, lockout remoto, cadastro sem rate limit/oráculo de e-mail; threat model F0-T09.
- **Baixos:** IAE refletida, 500 loga stack trace (valores podem aparecer no `PSQLException` do log — **R17**, dono F1-T10/owner; nenhum detalhe vai ao cliente), `X-Forwarded-For` forjável, 401/403 sem auditoria, entidades com `Usuario`, token em `localStorage`; registrar no F0-T09/F0-T04.
- F0-T02: validar o CA-compat no navegador/app (login + Tarefas); o dono confirma no `/wrap-up`.
- F0-T03: `--postgres` não rodou no ambiente do modo Desktop (Colima falha ao montar o socket do Ryuk; a env
  `TESTCONTAINERS_RYUK_DISABLED=true` é bloqueada pelo shell do agente). Rodar no CI/na máquina com
  `.auto/config.sh` antes do PR da fase; não há migration nem SQL nesta tarefa.
- **F1-T02-api — `--postgres` pendente (condição de merge):** a V010, o índice parcial das raízes, a FK
  composta/`CHECK` de auto-referência, o `FORCE`/4 políticas, a corrida de raiz via API e a exclusão de conta só
  ficam provados no PostgreSQL 17 real (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`); **30
  testes** PG ficam ignorados no ambiente local (Ryuk/Colima). CA12/CA13 seguem pendentes de CI, não concluídos.
- **F1-T02 — pendências de produto/UX (baixas):** teto/paginação de categorias (auditor A3; decidir na F1-T06 ou
  no início da Fase 4). Quando a lista paginar, `montarSecoes` precisa anexar a filha cuja raiz ficou fora da página
  (hoje ela seria órfã e sumiria) — a tela atual não pagina. O nome arquivado reservado já é explicado no `-web`.
- **F1-T03-api — `--postgres` pendente (condição de merge):** a V011, as FKs compostas por espaço, a RLS de
  `lancamentos`, a autoria técnica, o trigger da trilha, o cascade da exclusão de conta e o expurgo de PII (job
  rodando com o role restrito em dois espaços, pelo caminho público e com falha isolada), além da anulação de
  autoria/trilha sob RLS com `organiza_ai_app` (A1), só ficam provados no PostgreSQL 17 real
  (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`); os **36 testes PG** (17 do fluxo + 19 da base
  RLS) ficam ignorados no ambiente local (Ryuk/Colima). CA14 da spec segue pendente de CI, não concluído.
- **F1-T03 — autoria no espaço compartilhado (débito consciente, gatilho F4-T01):** a política de UPDATE de
  `lancamentos` exige `criado_por`/`atualizado_por` iguais ao usuário do contexto; num espaço compartilhado um
  `EDITOR` não editará lançamento do `DONO` (42501). A **F4-T01** revê a política por papel/membro (e/ou um trigger
  de imutabilidade de `criado_por`) — registrado em ADR-0008, spec (RC-11) e DECISOES-F1 (D104).
- **F1-T03 — pendências baixas:** teto de parcelas é F2-T04; reatribuição automática de lançamentos ao excluir
  categoria é F1-T06; a lista não pagina (**risco aceito**, dono F1-T06, ver abaixo); a retenção completa da
  trilha/espaço compartilhado e a PII das tabelas do núcleo (`sessoes`/`auditoria_admin`/`tentativas_login`,
  R16) são F3-T07/F4-T01. A tela `-web` foi entregue na `F1-T03-web`; a `-mobile` continua pendente.
- **F1-T03 — lista sem paginação (resolvida na F1-T06-api):** a rota antiga (`GET /api/financas/lancamentos`,
  array) continua por compatibilidade, agora limitada a **1.000** (acima → 422 `CONSULTA_MUITO_AMPLA`); a consulta
  paginada/filtrada é `/api/financas/lancamentos/consulta` (cursor keyset, sem `COUNT`). A remoção da rota antiga
  fica para a **F1-T10**, quando Web/Mobile migrarem. A busca textual é full scan do espaço (sem índice de
  texto/fold de acento) e o filtro por `pagoEm` ficou fora (período é a competência).
- F0-T03: documentar `MODULOS_FINANCAS_HABILITADO` nos guias de deploy (`docs/ADMIN-DEPLOYMENT.md`,
  `docs/DEPLOY-VM-INSTALLATION.md`) antes do primeiro deploy da 4.0 — hoje o padrão `false` mantém o
  comportamento atual e não exige variável.
- **F0-T04-mobile pendente (outro repositório):** o app `organiza-ai` ainda precisa do seletor, da casca de
  Finanças e da preferência local; a F0-T04 fica 🟨 até lá. Para exercitar o web localmente, ligar
  `MODULOS_FINANCAS_HABILITADO=true` no backend.
- **F0-T04-web — aviso de budget (baixo):** o build de produção emite `WARNING` de chunk inicial e agora está em
  **664,43 kB** contra o limite de aviso de 650 kB (erro em 1 MB). O gate passa; o aumento veio do chunk lazy de
  Finanças (`contas`, F1-T01-web). Acompanhar para não estourar o limite de erro; ajuste de orçamento em tarefa
  própria antes da F1-T08 (dashboard).
- **F0-T08-mobile pendente (outro repositório):** o app `organiza-ai` ainda precisa das funções de dinheiro/data,
  dos campos e da leitura de Problem Details equivalentes; a F0-T08 fica 🟨 até lá. A spec
  `docs/specs/F0-T08-dinheiro-e-data.md` é a fonte das regras (centavos, sem arredondar, sem fuso, 5xx genérico).
- **F0-T08-web — validação manual (dono):** conferir no navegador a digitação/cola do valor, a máscara de data e o
  anúncio do erro com leitor de tela. A tela de contas (`/financas/contas`, F1-T01-web) é o primeiro consumidor
  real; a confirmação visual fica no `/wrap-up` da fase.
- **F0-T08-web — comportamento do campo de dinheiro (baixo):** com o valor em `R$ 0,00`, o `Backspace` não esvazia
  o campo (a máscara reaplica os zeros); para limpar, selecionar tudo e apagar. A digitação em centavos e a
  redução de qualquer valor maior que zero funcionam como descrito na spec.
- **F0-T08-web — `Intl` e moedas (baixo):** o símbolo/agrupamento vêm do `Intl` do navegador; moedas além de
  `BRL`/`USD`/`EUR` são formatadas com o código quando o runtime não tem símbolo próprio. A escala é sempre 2
  casas (modelo de centavos da ADR-0003); moedas sem centavos (JPY) ficam para a Fase 4.
- **F0-T08-web — divergência UI × `FormControl` (F1-T01):** **resolvida na F1-T01-web (D33)** — o formulário de
  contas tem o validador `centavosInteiros`, a data é validada contra o calendário (`dataCalendario`) e o envio é
  bloqueado com `form.invalid`; valor inválido vindo por código nunca chega à API (`errors[]` do servidor ainda são
  exibidos por campo).
- **F1-T01-web — casca `financas-placeholder` sem rota (limpeza do dono):** o componente e o spec da F0-T04 continuam
  no repositório (sem rota) porque `rm`/`git rm` são negados no shell do executor autônomo. Remover os quatro
  arquivos no wrap-up da fase; o contrato de rota equivalente já está em `financas.routes.spec.ts` (flag on →
  `contas`; flag off → `/home`).
- **F1-T01-web — saldo fora do intervalo seguro (baixo):** a API aceita `long` até 9,2e18, mas o JSON no navegador só
  representa com precisão até 2^53−1. A tela trabalha até 15 dígitos de centavos (teto da F0-T08) e mostra `—` para
  valor não seguro — só alcançável por chamada direta à API; a edição bloqueia com "centavos inteiros".
- **F1-T01-web — lista sem paginação e 429 sem contagem regressiva (baixo):** a API devolve todas as contas do espaço
  e a tela não pagina (volume típico pequeno); o 429 exibe a mensagem do servidor e o `Retry-After` não vira timer.
  Ajustes de produto se o volume/uso crescer.
- **F1-T01-web — moeda padrão em espaço vazio (baixo, D44):** com a lista vazia o saldo inicial é exibido em `BRL`,
  sem consultar `espacos.moeda_padrao` (que só aceita `BRL` até a F4-T03). Gatilho para revisitar: **primeira moeda
  diferente de BRL / F4-T03**; até lá o fallback é explícito no código e não há chamada extra a
  `GET /api/financas/espaco`.
- **F1-T01-web — `--postgres` não se aplica:** a parte é só frontend; o gate `--frontend` (tsc, build e 200 testes
  Karma) cobre o diff, e o gate completo (`bash scripts/verify-premium.sh`) rodou verde no fim da tarefa e após as
  correções da revisão (backend H2 + package + frontend). Nenhum arquivo de backend/banco/migration foi tocado.
- **F0-T08-web — skill protegida desatualizada (dono):** o snippet em
  `.opencode/skills/organiza-financas-dominio/SKILL.md` (linha do exemplo `valorCentavos / 100`) ainda mostra a
  conversão fracionária que a F0-T08 removeu. `.opencode/` é protegido no modo autônomo: **o dono** precisa atualizar
  o exemplo para a formatação por centavos.
- **F0-T04-web — validação manual (dono):** conferir no navegador os dois estados da flag e a preferência por
  aparelho; o teste automatizado cobre o comportamento, a confirmação visual fica no `/wrap-up` da fase.
- **F0-T03 — latente (médio), gatilho explícito:** o guard da flag é `HandlerInterceptor`, então uma rota
  `/api/financas/**` mapeada mas bloqueada ainda responde 405/415 em vez de 404 (revela que o caminho existe).
  **Antes da primeira rota `/api/financas/**` real (F1-T01)**, o guard precisa cobrir 405/415 — opções:
  `@ConditionalOnProperty` nos controllers financeiros (rota não é mapeada com a flag desligada) ou filtro depois
  do `AutorizacaoFilter` normalizando 404 — decisão do orquestrador.
  **F0-T05:** `GET /api/financas/espaco` é a primeira rota real; com a flag desligada o `GET` responde 404
  idêntico ao de rota inexistente (testado), mas outro método (ex.: `POST`) ainda recebe 405 e revela o caminho.
  **Resolvido na F1-T01-api** (`ModuloFinancasErrosResolver`, D12): com a flag desligada, 405/415 de rota financeira
  respondem o mesmo 404 do guard, sem `Allow`/`Accept`; com a flag ligada o `ErrosApi` responde normalmente.
- **F0-T03/F0-T07 — CORS (resolvido):** `CorsConfig` passou a permitir `Idempotency-Key` na F0-T07, com teste de
  preflight; a primeira escrita financeira (F1-T01) já pode enviar o header.
- **F0-T07 — `--postgres` não validado no ambiente:** Ryuk/Colima segue bloqueando; o gate `--postgres` executa
  **25 testes** (11 de fluxo + 13 de RLS herdados + o Spring+JPA como `organiza_ai_app`) e todos ficam ignorados.
  É a única evidência das políticas/`FORCE` da V008, do `23505` da chave, dos `42501` da trilha e das colunas
  `jsonb`; rodar no CI/na máquina com Docker antes do PR da fase.
- **F0-T07 — corrida ponta a ponta em PostgreSQL:** o teste de 6 requisições com a mesma chave roda no H2; o
  bloqueio na PK real e a releitura da vencedora após o aborto da transação só são observáveis no PostgreSQL —
  rodar junto do `--postgres` no CI (e de novo na F1-T01 com o primeiro endpoint real).
- **F0-T07 — escopo da chave por operação:** a chave é única por espaço (RN-100) e a operação entra no hash; a
  mesma chave em outra operação é 422, não replay. Permitir a mesma chave em operações diferentes exigiria a
  operação na PK (`espaco_id, chave, operacao`) com ADR/RN novo — fora da F0-T07.
- **F0-T07 — trilha sem escritor:** `auditoria_financeira` nasce na V008, mas `AuditoriaFinanceiraService.registrar`
  e o histórico visível entram na F1-T01, junto do primeiro serviço que cria/altera lançamento (ADR-0008); a
  retenção é da F3-T07.
- **F0-T07 — expurgo das chaves:** `chaves_idempotencia` guarda por 24 h no mínimo (RN-100); o `DELETE` periódico
  por `(espaco_id, criado_em)` ainda não foi agendado (F1/F2, quando a primeira criação real existir).
- **F0-T07 — moeda por espaço:** `espacos.moeda_padrao` continua só `BRL`; a validação de que a moeda do lançamento
  é a do espaço e a cotação de multi-moeda ficam para a F1-T01/Fase 4.
- **F0-T05 — deploy:** a API com as entidades de `financas.model` exige a **V006 aplicada antes** de subir
  (`ddl-auto=validate`); a ordem está no `database/migrations/README.md`. A `release/3.3.1` não contém a mudança.
- **F0-T05 — `--postgres` não validado no ambiente:** o `ryuk` não sobe no Colima (`operation not supported`) e
  os **11 testes de `PostgresIntegrationTests`** (3 novos: constraints/idempotência, exclusão de conta e espaço
  compartilhado) foram ignorados; o gate `--postgres` reprova por isso. Rodar no CI/na máquina com Docker antes
  do PR da fase — é a única evidência de `ddl-auto=validate` contra a V006 (a paridade de tipo está coberta por
  `EspacoMapeamentoTests` no H2, mas não substitui o PostgreSQL real).
- **Fase 4 — posse transferida × `uk_espacos_dono_usuario` (LGPD):** quando o titular é `DONO` e há outro
  `DONO`, `ExclusaoContaFinancas` transfere a posse; se o destinatário já tiver espaço pessoal, o `UPDATE`
  viola a unicidade e a exclusão de conta falha (`500`), **bloqueando o direito de eliminação**. A Fase 4 troca
  a unicidade por índice parcial (`WHERE pessoal`) **antes** de permitir `DONO` adicional, com teste com
  destinatário sem espaço e com espaço próprio. **Gatilho:** primeira entrega de espaço compartilhado.
  *(F0-T06 corrigiu só a ordem do flush da transferência — D46; a colisão de unicidade segue.)*
- **Fase 4 — dono inativo na transferência:** filtrar candidatos por `status = ATIVO` (hoje só existe o
  espaço pessoal e o caso é inalcançável).
- **F0-T06 — RLS de `espacos`/`espaco_membros`:** `espacos` não tem `espaco_id`; além da política das tabelas
  financeiras, a F0-T06 precisa de política de **bootstrap** em `espacos` por
  `current_setting('app.usuario_id', true)::bigint`, leitura de `espaco_membros` por `usuario_id`,
  `FORCE ROW LEVEL SECURITY`, usuário de banco **não-dono** (sem `BYPASSRLS`) e teste conectando **como o
  usuário da aplicação** — hoje o `SET LOCAL` sozinho é inócuo se a aplicação for dona das tabelas.
  **Implementado na F0-T06** (`V007`, `ContextoEspacoRls`, `organiza_ai_app`, `PostgresRlsIsolationTests`).
- **F0-T06 — `--postgres` não validado no ambiente:** Ryuk/Colima segue bloqueando; o gate `--postgres` executa
  **23 testes** (11 de `PostgresIntegrationTests` + 11 de RLS herdados + o Spring+JPA como `organiza_ai_app`) e
  todos ficam ignorados. É a única evidência de que as políticas, o `FORCE`, a verificação de startup e o fluxo
  com usuário restrito funcionam em PostgreSQL 17; rodar no CI/na máquina com Docker antes do PR da fase.
  `ddl-auto=validate` com a V007 também só é provado ali.
- **F0-T06 — janela de deploy:** a V007 exige o backend com `ContextoEspacoRls` no ar e `DB_USERNAME=organiza_ai_app`;
  aplicá-la antes quebra `GET /api/financas/espaco` e a exclusão de conta (ordem no
  `docs/DEPLOY-VM-POSTGRESQL.md` §3.1). Smoke test obrigatório na janela.
- **F0-T06 — contexto é do servidor:** a RLS é a segunda camada de *tenant*; a associação do usuário ao espaço é
  conferida por `ContextoEspacoRls.definirEspaco` no banco (dono ou membro) e o espaço vem da sessão
  (`EspacoPessoalService`) — um `app.espaco_id` forjado não abre o contexto. Um `EspacoAtual` com múltiplos
  espaços/papéis é da F4-T01.
- **F0-T06 — backup (resolvido no runbook):** com `FORCE`, o usuário da aplicação não serve para `pg_dump`; a role
  `organiza_ai_backup` (`BYPASSRLS`, só `SELECT`) ou `postgres` via `runuser` faz o dump
  (`docs/DEPLOY-VM-BACKUP.md`). Consultas manuais como dono também são filtradas (§5.2 do guia de deploy).
- **F0-T06 — Fase 4 (compartilhamento):** a leitura de `espacos` é só do dono e a escrita de `espaco_membros`
  exige dono do espaço; quando houver espaço compartilhado, a migration da Fase 4 amplia a leitura do membro e o
  `UPDATE` de papel (e concede o privilégio), junto do `EspacoAtual`.
- **F0-T05 — dívida de modelo (Fase 4):** a unicidade `UNIQUE (dono_usuario_id)` é o que identifica o espaço
  pessoal; ao existir espaço compartilhado, trocar por índice parcial (`pessoal`) numa migration própria.
- **F0-T09-mobile pendente (outro repositório):** a seção 8 de `docs/financas/THREAT-MODEL.md` precisa ser
  revisada/assinada no `organiza-ai` (SecureStore, deep links, offline/retry, anexos, notificações, pinning). A
  F0-T09 fica 🟨 até lá.
- **F0-T09 — decisões do dono em aberto:** token em `localStorage` × cookie `HttpOnly`/BFF, retenção da trilha/PII
  (F3-T07), TLS app↔banco e criptografia do backup, CSP da SPA, IA/Open Finance e janela de deploy (seção 6 do
  threat model). Rate limit (DD-02) e escopo da `Idempotency-Key` (DD-01) foram **decididos e implementados**.
- **F0-T09 — `--postgres` continua pendente:** os itens "Mitigado (PG/CI)" do threat model só fecham com o gate no
  CI/Docker; sem ele não há evidência de RLS/`FORCE`/`42501`/`23505`/Spring+JPA em PostgreSQL 17.
- **F0-T09 — riscos com gatilho na F1-T01:** 405/415 do guard (R7), rate limit (R6), IP/UA da trilha (R5), expurgo
  de chaves (R9) e replay com headers foram **fechados na F1-T01**. Continuam para a F1-T03: guarda estática de log
  financeiro (quando a trilha gravar descrição de lançamento) e teto de parcelas. R5 segue aberto no hardening do
  Nginx (F1-T10).
- **F0-T09 (correções) — F1-T01:** a tabela financeira nova entrou em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS` e
  no initdb/isolamento (`contas_financeiras`), com `ContasBaseTests`/`RlsCoberturaMigracoesTests` verdes.
- **F0-T09 (correções) — cascata da auditoria (F1/F4):** o escritor e o teste da cascata entraram na F1-T01; a
  decisão `SET NULL`/pseudonimização × `RESTRICT` + expurgo no espaço compartilhado segue na F4-T01 (R2).
- **F0-T09 (correções) — mínimos de R2/R3/R4:** escritor/cascata (F1-T01) e expurgo de chaves (F1-T01) feitos;
  expurgo de IP/UA em 6 meses fica na F1-T03 (DD-03); criptografia do dump no checklist de release (F1-T10); log de
  exclusão/exportação segue pendente (F1-T10/F3-T07).
- **F1-T01 — exclusão de conta com lançamentos (F1-T03):** hoje `DELETE /api/financas/contas/{id}` exclui mesmo
  arquivada. Quando `lancamentos.conta_id` existir, a FK deve ser `ON DELETE RESTRICT` e a exclusão com histórico
  responde 409, com arquivamento como caminho (RC-05/D15).
- **F1-T01 — cascade de contas no H2:** o mapeamento usa `Long` (padrão do projeto), então o H2 dos testes não tem a
  FK `ON DELETE CASCADE`; o cascade de `contas_financeiras` é provado no `PostgresIntegrationTests` e a trilha
  (espelho H2 tem FK) no teste rápido. Não é regressão de contrato.
- **F1-T01 — rate limit de uma instância:** o contador é em memória (DD-02); com mais de uma instância o limite é por
  instância. Trava/contador distribuído é decisão futura (antes da F2-T05 ou no ADR de multi-instância).
- **F1-T01 — `--postgres` pendente no CI:** o gate executa **27 testes** de `PostgresIntegrationTests` (inclui o
  fluxo de contas com `Location`/replay/409 e o cenário de RLS de `contas_financeiras`) e todos ficam ignorados neste
  ambiente (Ryuk/Colima). Rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`) antes
  do PR da fase; é a prova de `ddl-auto=validate` da V009, do cascade e das políticas (CA11/CA12 da spec).
- **F1-T03 — `--postgres` pendente no CI (condição de merge):** o gate executa a suíte de
  `PostgresIntegrationTests` (fluxo de lançamentos com `Location`/replay/409, FKs compostas por espaço, RLS de
  `lancamentos` com as duas colunas de autoria, expurgo de PII por espaço pelo caminho público, o ator anulado sem
  bloquear a exclusão de conta, o trigger genérico e o novo cenário A1 **sob RLS com o role restrito**) e a base
  RLS; **36 testes** no total, todos ignorados neste ambiente (Ryuk/Colima). Rodar
  `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`); CA14 da spec pendente.
- **F1-T03 — payload sem `Content-Length` (chunked): resolvido** — o `LimiteCorpoFinancasFiltro` drena 64 KB + 1
  e responde o mesmo 413 (consumindo a cota quando há identidade); com a cota esgotada responde 429 +
  `Retry-After` (sem contar duas vezes); dentro do limite, o corpo vai ao MVC por um wrapper em memória. Testes:
  `LancamentosFinanceirosApiTests.corpoChunkedAcimaDoLimiteEh413`, `LimiteCorpoFinancasFiltroTests` (fronteira
  65 536/65 537) e `LimiteCorpoChunkedCotaTests` (413 → 429 → escrita pequena 429). O `FormContentFilter` está
  desligado, o `usuarioId` legado é lido só da query string e **escrita com corpo não JSON é 415** pela allowlist
  do `AutorizacaoFilter` desde a rodada final (IDOR no corpo de Tarefas por form **e** multipart/mídia malformada;
  ver `PremiumApiTests`).
- **F1-T03 — dívida estrutural de `usuarioId` (R18):** Tarefas/Hábitos/Categorias ainda aceitam
  `@RequestParam Long usuarioId` (legado de compatibilidade). A allowlist JSON fecha o vetor de escrita com corpo,
  mas o desenho continua dependendo da borda; trocar para `request.getAttribute("usuarioAutenticado")` é da
  **F1-T10 ou tarefa própria de segurança**, com ajuste do contrato Web/Mobile.
- **F1-T03 — teto de parcelas:** não há parcelamento nesta tarefa; o teto entra na F2-T04.
- **F1-T03 — reatribuição automática (RF-022):** o 409 `CATEGORIA_COM_LANCAMENTOS` bloqueia e o usuário
  reclassifica/exclui manualmente; a ação em lote é F1-T06.
- **F1-T03 — lista sem paginação (risco aceito, D94):** a API devolve todos os lançamentos, sem `limit`, e as
  leituras ficam fora do rate limit; o único freio atual é o `60 escritas/min` (DD-02). Gatilho **F1-T06** (dona
  de filtros/paginação), com teste de volume; um `limit` defensivo opcional não foi adicionado para não fixar
  contrato antes da tarefa dona.
- **F1-T03 — job de expurgo: resolvido** — uma transação por espaço (`REQUIRES_NEW`), falha isolada e corte
  validado; com volume grande, processar em lote é tarefa de performance (F1-T10/F2).
- **F1-T03 — retenção da trilha/espaço compartilhado (F3-T07/F4-T01):** só a PII é anonimizada; a trilha
  (valor/descrição/operação) e a cascata do espaço compartilhado seguem nas tarefas donas. A PII guardada nas
  tabelas do núcleo (`sessoes`/`auditoria_admin`/`tentativas_login`) é **R16** (threat model), também F3-T07.
- **F1-T03 — mobile pendente:** a tela web (`/financas/lancamentos`, spec §13) e o contrato da spec §8 são a
  referência; o app vive no `organiza-ai` (lista/formulário, `Idempotency-Key`, `versao`, pago/pendente, RN-014,
  409 de conta/categoria arquivada/em uso, 413/429).
- **F1-T03-web — lista sem paginação/filtros (baixo, D112):** a tela renderiza todos os lançamentos que a API
  devolve, na ordem do servidor, sem busca nem "carregar mais"; a F1-T06 é dona do contrato (risco aceito D94) e,
  quando paginar, a tela precisa acompanhar. Não há soma/saldo na tela por decisão (F1-T05).
- **F1-T03-web — A1 fallback da `Idempotency-Key` sem Web Crypto (baixo, aceito):** já documentado em D37 e no
  threat model (W11); `randomUUID` → `getRandomValues` e o último recurso (`Date` + contador) só existe em ambiente
  sem Web Crypto, coberto por `idempotencia.spec.ts`. Nenhum navegador suportado cai nele hoje.
- **F1-T03-web — A2 `message` de 4xx desconhecido (baixo, aceito):** é o contrato compartilhado da F0-T08
  (`traduzirErroApi`); a mensagem é sanitizada (controles/bidi, 300 caracteres) e limitada a 50 campos, coberta por
  `problema-api.spec.ts` e registrada em W1/W6. `detail`/5xx nunca são exibidos.
- **F1-T03-web — A6 rate limit por instância (baixo, aceito):** contador em memória (DD-02/R6/D4); com mais de uma
  instância o limite é por instância. Trava/contador distribuído é decisão futura antes da F2-T05.
- **F1-T03-web — A7 logout entre abas (baixo, aceito):** registrado como **W10** no threat model; a próxima
  requisição da outra aba vai sem Bearer e cai em 401/`/login`, restando o dado já renderizado em memória até
  navegar/recarregar. Sincronização por `storage`/`BroadcastChannel` fica com a tarefa de sessão do núcleo/F1-T10.
- **F1-T03-web — validação manual (dono):** conferir no navegador a digitação do valor, o checkbox de pago e a
  data do pagamento, o aviso de RN-014, os selects com conta/categoria arquivadas na edição e o anúncio de erro com
  leitor de tela; os testes automatizados cobrem o comportamento, não o visual.
- **F1-T04-web — pendências baixas:** a lista não tem filtro por conta, então "mostrar a perna daquela conta"
  (RF-03) não tem caso de uso até a F1-T06 (filtros/paginação), que também deve manter a consolidação ao paginar
  (uma transferência pode ficar com as duas pernas em páginas diferentes). A tela não mostra saldos/totais (F1-T05).
  Validação manual no navegador pendente (modo transferência, selects, aviso de moedas, foco/leitor de tela). A
  parte `-mobile` segue pendente no `organiza-ai`.
- **F1-T04-web — A2 chave de idempotência só em memória (baixo, aceito):** recarregar/fechar a aba depois de uma
  queda perde a chave; reenviar o mesmo payload pode duplicar a transferência. Registrado como **W12** no threat
  model; persistir em `sessionStorage` com TTL fica com a **F1-T06/F1-T10** (herdado de D29/D111). Hoje nenhum
  valor/estado financeiro vai ao storage (W4).
- **F1-T04-web — A1/A3/A5 da rodada (baixos/informativos, sem ação):** A1 é o fallback da chave sem Web Crypto
  (W11, já registrado), A4 foi fechado com a asserção do `Content-Type` JSON e A3/A5 ficam cobertos por W4/W6/W11 e
  pela decisão de filtros/paginação da F1-T06; revisar no checklist da F1-T10.
- **F1-T04-web — flake do `AdminApiTests` (ambiente):** a primeira execução do gate full falhou em
  `adminManagesUsersButNotAdminsOrRoles` (login 401, teste fora do diff); `--backend` isolado e a segunda execução
  full passaram com os mesmos 423 testes. Se reaparecer, investigar a ordem/estado do teste, sem afrouxar asserção.
- **F1-T05-api — `--postgres` pendente (condição de merge):** os **40 testes PostgreSQL** (2 novos:
  `saldosRealizadoEPrevistoNoPostgreSQL`, com `ddl-auto=validate` e isolamento por espaço, e
  `saldosAgregadosPorEspaco`, agregação sob RLS com `organiza_ai_app`) ficam ignorados no ambiente (Ryuk/Colima).
  Rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`); o CA-isolamento da spec
  depende disso.
- **F1-T05 — semântica registrada (produto):** o previsto é ancorado no realizado de **hoje** (RN-011), então com
  `data` no passado ele pode ficar abaixo do realizado(D); um lançamento pago com `pagoEm` futuro não entra no
  previsto (a regra projeta só pendentes). Se o produto quiser outro comportamento, é decisão nova (RN/ADR), não
  ajuste silencioso — os testes prendem o literal atual (D151).
- **F1-T05 — performance (baixo, medir antes de otimizar):** o endpoint faz 2–3 agregações por conta (sem carregar
  lançamentos); com muitas contas, a consulta única por `join`/índice novo é da **F1-T08/F1-T10**, com medição de
  p95 em volume real (D155). A medição da F1-T08 deve incluir o fator **nº de contas × consultas por conta**; o
  `GET` segue fora do rate limit de escritas (DD-02). A lista de lançamentos segue sem paginação (F1-T06), o que
  também limita o volume hoje.
- **F1-T05 — borda do total com conta arquivada (produto, F1-T08):** com `incluirArquivadas=false`, uma
  transferência com uma perna em conta arquivada entra só pela perna ativa e faz o total variar pelo valor da
  transferência (D153/D164). O dashboard decide: total de todas as contas, arquivadas em bloco separado ou exclusão
  do par inteiro. Sem mudança de contrato agora; o comportamento literal está documentado na spec §8.2/§12.5.
- **F1-T05 — RLS × JPQL (registrado):** o cenário `saldosAgregadosPorEspaco` usa SQL equivalente na conexão crua do
  role `organiza_ai_app`, não o JPQL do repositório; usar o mesmo JPQL exigiria segundo datasource/repositório no
  role restrito — fica para a F1-T10 (D163).
- **F1-T05 — telas pendentes:** a `-web` foi entregue em 2026-11-30 (spec §13); a `-mobile` precisa exibir os saldos
  consumindo o contrato §8 (só formatar centavos/datas, nunca somar) para a tarefa sair do 🟨.
- **F1-T05-web — validação humana (baixo):** não há teste visual/E2E; falta conferir no navegador a digitação da data,
  "Hoje", o checkbox de arquivadas, os totais em telas estreitas, o anúncio pela região viva e o `aria-busy` da
  seção durante a consulta.
- **F1-T05-web — URL dos filtros (F1-T06):** `data` e `incluirArquivadas` do card ficam só no estado do componente;
  persistir em query string, se necessário, entra na decisão de formato dos filtros/lista da F1-T06 (D176).
- **F1-T06-api — `--postgres`/CA13 pendente (condição de merge):** o teste PG novo (consulta JPQL com cursor/texto,
  histórico em `jsonb` e ação em lote) está escrito e roda no job `web-postgres`; no ambiente local os testes PG
  ficam ignorados (Ryuk/Colima), como nas tarefas anteriores.
- **F1-T06 — clientes:** a tela web já usa `/consulta` (filtros, carregar mais, lote e histórico — F1-T06-web); a
  `F1-T06-mobile` implementa o mesmo contrato. A rota legada responde `Deprecation: true`, ignora query e,
  **acima de 1.000 lançamentos, responde 422** `CONSULTA_MUITO_AMPLA` até a migração; a rota, o teto e o teste de
  1.000 saem na F1-T10 depois das duas partes.
- **F1-T06 — N+1 do lote (F1-T08):** a validação carrega 1 lançamento por item (até 100 SELECTs). Aceitável no
  volume pessoal; avaliar `findByIdInAndEspacoId(ids, espacoId)` (uma consulta + mapa por id) quando o dashboard
  medir o p95.
- **F1-T06 — aceitos na revisão:** busca textual full scan sem rate limit de leitura (F1-T10; risco documentado);
  cursor forjável só devolve o próprio espaço (sem vazamento); ids globais do histórico a rever na F4, junto do
  nome/apelido do autor (R20/D213); `?texto=` da consulta pode ir ao access log do Nginx (**R21**, dono
  infraestrutura/F1-T10 — `log_format` sem query ou busca por POST); XFF herdado segue o R5; `--postgres`/CA13 é
  condição de merge no CI.
- **F1-T06 — busca/índice e `pagoEm` (baixos):** a busca é `locate(lower(...))` full scan do espaço, sem
  `pg_trgm`/`unaccent` e sem fold de acento; medir na F1-T08/F1-T10 antes de uma migration de índice. O período
  filtra a competência (`data`); um filtro por data de pagamento (`pagoEm`) exige decisão de UX/índice própria.
- **F1-T06 — W12 (cliente):** a chave de idempotência em memória segue como decisão de cliente
  (`F1-T06-web`/`-mobile`/F1-T10); a API não muda a criação nem exige chave no lote (a versão por item é a
  barreira).
- **F1-T05 — teto do saldo inicial (produto, F1-T10/owner):** a API aceita qualquer `long` em
  `saldoInicialCentavos` (F1-T01), acima do que o JSON do cliente representa com exatidão (`> 2^53-1`; a web mostra
  `—` para valor não seguro, ver F1-T01-web). A leitura converte estouro de dado gravado em 500 (D165), mas o teto
  de contrato (proposta `2^53-1`), a migração de contas acima dele e o texto dos clientes ficam para a
  **F1-T10/owner**; não foi aplicado na verificação para não mudar o contrato da F1-T01.
- **F1-T07-web — flake de `CategoriasFinanceirasApiTests` (baixo, ambiente):** um full intermediário do executor
  teve **17 falhas (200→404)** nessa classe, não reproduzidas em `--backend` nem nos dois full seguintes (executor e
  orquestrador); a parte é só frontend e não tocou backend. Se reaparecer, investigar ordem/estado de contexto sem
  afrouxar asserção (dono F1-T10/CI).

## Notas para a próxima sessão
- Ciclo: `/proxima-tarefa` → `/spec` (no web) → `/feature <ID>-<parte>` → `/testar` → `/review` → `/wrap-up`. Ordem das partes: API → Web → Mobile.
- F0-T01 encerrada: web/API no PR #15 e mobile no PR #10 (`organiza-ai`), ambos com CI verde em 2026-11-28.
- Auditoria de segurança (2026-11-28): bypass do `AutorizacaoFilter` **confirmado** (`/ap%69/tarefas` e
  `/api;x/tarefas` retornavam 200 sem token) e corrigido com `UrlPathHelper` + fail closed; 4 testes de
  regressão verdes. Os demais achados são pré-existentes/futuros (F0-T09/F0-T06).
- F0-T02 concluída (spec `Concluída`, CAs técnicos marcados), PR #18.
- F0-T03 concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T03-feature-flag-e-modulos.md`, decisões
  em `docs/auto/DECISOES-F0.md`. Arquivos: `config/ModuloHabilitado`, `controller/ModulosController` (núcleo);
  `financas/config/FeatureFlagFinancas`, `ModuloFinancasInterceptor`, `FinancasWebConfig`; propriedade em
  `application.properties`; testes `ModulosApiTests` (5), `ModulosComFlagLigadaTests` (2),
  `ArquiteturaModulosTests` (3) + `FinancasTesteController` (rota de teste em `src/test`).
- F0-T03: o guard da flag é um `HandlerInterceptor` em `/api/financas/**` (roda depois do `AutorizacaoFilter`:
  401 antes de 404); com a flag desligada o corpo é o mesmo 404 de rota inexistente do `ErrosApi`. O teste de
  arquitetura foi validado por mutação (import temporário reprovado) e tem contagem mínima para não passar vazio.
- F0-T03: 120 testes H2 verdes no gate `--backend` (as duas rodadas de correções da revisão incluídas); gate
  `--postgres` bloqueado pelo ambiente (ver pendências). Correções: 404 do guard com `Content-Type` idêntico ao
  `ErrosApi` (bytes UTF-8, sem charset; controle `/api/nao-existe` fora do prefixo guardado e literal
  `application/problem+json`), flag lida como texto com `strip`/`isBlank` (ausente/vazio/NBSP = `false`; válido =
  `true`/`false` sem caixa; inválido falha o boot), ids de módulo normalizados (`strip`+minúsculas) e validados
  contra `^[a-z][a-z0-9-]*$` no startup, e `Cache-Control: no-store` coberto. Testes: `ModulosControllerTests` (5)
  e `FeatureFlagFinancasTests` (6, com `ApplicationContextRunner`).
- F0-T04-web concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T04-seletor-de-modulo.md`, decisões
  em `docs/auto/DECISOES-F0.md` (D10–D20). Arquivos: `services/modulos.service.ts`,
  `shell/modulo-seletor.component.{ts,html,css}` (novos), `financas/financas.guard.ts`,
  `financas/financas.routes.ts`, `financas/pages/financas-placeholder/*` (novos), `app.routes.ts` e
  `shell/app-shell.component.{ts,html,css}` (alterados). Testes: **30 novos nesta tarefa**; totais por arquivo:
  `modulos.service.spec.ts` (10), `modulo-seletor.component.spec.ts` (10), `financas.guard.spec.ts` (3),
  `financas.routes.spec.ts` (2), `financas-placeholder.component.spec.ts` (2) + shell spec (9); gate
  `--frontend` com **73 testes verdes**.
- F0-T04-web: `GET /api/modulos` é lido uma vez por sessão com `shareReplay` e falha fechada; `financasGuard`
  redireciona `/financas` para `/home` com a flag desligada (mesma leitura do seletor, sem requisição duplicada);
  a preferência `organiza-modulo-ativo` é local por aparelho. A parte `-mobile` continua pendente no `organiza-ai`.
- F0-T04-web (correções da revisão): `timeout(5_000)` antes do `catchError`; `limpar()` chamado no
  `AppShellComponent.ngOnDestroy` (logout, 401 e saída do shell) e nova sessão relê o endpoint; margem do seletor
  movida para o elemento renderizado com `:host(:empty) { display:none }` (sem deslocar Tarefas); "Voltar para
  Tarefas" grava a preferência; bottom nav ganha "Finanças" antes de Perfil só com a flag ligada; subscrições do
  seletor canceladas no `ngOnDestroy`. 2ª rodada: token de geração impede resposta em voo de repovoar o estado
  depois de `limpar()`; stubs de teste passam a usar `signal` e cobrem a chegada tardia da flag; na sidebar
  colapsada os rótulos completos são ocultados e os botões mantêm `aria-label`/`title`. 73 testes no gate
  `--frontend`.
- F0-T05 concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T05-espaco-financeiro.md`, decisões em
  `docs/auto/DECISOES-F0.md` (D21–D30). Arquivos: `database/migrations/V006__financas_base.sql`;
  `financas/model/{Espaco,MembroEspaco,MembroEspacoId,PapelEspaco}`;
  `financas/repository/{EspacoRepository,MembroEspacoRepository}`;
  `financas/service/{EspacoPessoalService,CriacaoEspacoPessoal,ExclusaoContaFinancas}`;
  `financas/controller/EspacoFinanceiroController` + `financas/dto/EspacoResponse`;
  `config/ExclusaoContaModulo` (núcleo) e `ContaService` (hooks de exclusão); testes
  `EspacoFinanceiroApiTests` (6), `EspacoFinanceiroFlagDesligadaTests` (3), `EspacoPessoalServiceTests` (6),
  `EspacoPessoalClassificacaoTests` (5), `EspacoMapeamentoTests` (2), `ExclusaoContaEspacoTests` (2),
  `MigrationTests` (V006) e 3 novos em `PostgresIntegrationTests`.
- F0-T05 (revisão): tipos de `espacos` fixados por `@JdbcTypeCode` (`CHAR`/`SMALLINT`) e guardados por
  `EspacoMapeamentoTests`, que confere o metamodelo **e** o DDL da V006 (sem Docker); o `catch` da criação só
  absorve `uk_espacos_dono_usuario` com evidência positiva (nome/texto da unicidade) e SQLState 23505 —
  constraint desconhecida, FK, CHECK, PK são relançadas; releitura com 3 tentativas e 10 ms entre elas;
  conflito real coberto por `@MockitoSpyBean` com transação própria; exclusão de conta testada com a flag
  desligada; `README` das migrations registra PostgreSQL 17 como pendente e inclui a V005 na ordem.
- F0-T05: o espaço pessoal é resolvido por `dono_usuario_id` (único); `GET /api/financas/espaco` cria no primeiro
  acesso e devolve o mesmo espaço depois, com Bearer e o guard da flag (404 desligado, 401 sem sessão). A
  concorrência é resolvida pela restrição única + `REQUIRES_NEW` + releitura com 3 tentativas, sem `ON CONFLICT`
  específico; só a violação de `uk_espacos_dono_usuario` é tratada como corrida.
- F0-T05: `DELETE /api/usuarios/conta` continua 204 e sem corpo; o núcleo chama `ExclusaoContaModulo`, que apaga o
  espaço de dono único, transfere a posse quando há outro `DONO` e remove o vínculo do titular dos demais.
- F0-T05: `--postgres` segue bloqueado pelo Ryuk/Colima (11 testes ignorados). Antes da F0-T06, rodar o gate
  `--postgres` no CI para validar `ddl-auto=validate` contra a V006.
- F0-T06 concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T06-rls.md`, decisões em
  `docs/auto/DECISOES-F0.md` (D31–D38). Arquivos: `database/migrations/V007__financas_rls.sql`;
  `financas/config/ContextoEspacoRls`; `financas/service/{EspacoPessoalService,CriacaoEspacoPessoal,
  ExclusaoContaFinancas}`; `docs/DEPLOY-VM-POSTGRESQL.md` (roles, grants, ordem, validação); comentário do
  `DB_USERNAME` em `application.properties`; testes `ContextoEspacoRlsTests` (4), `RlsMigrationTests` (5),
  `PostgresRlsIsolationTests` (base abstrata com 7 cenários herdados por `PostgresIntegrationTests`), verificação
  de chamada do contexto em `EspacoPessoalServiceTests`/`ExclusaoContaEspacoTests` e `00-papeis-teste.sql` no
  `initdb`. **154 testes H2 verdes**.
- F0-T06: `set_config(nome, valor, true)` é o equivalente parametrizável de `SET LOCAL`; o componente só age em
  PostgreSQL (H2 é no-op), exige transação e conexão transacional (fail closed) e a associação ao espaço é
  responsabilidade do servidor (`EspacoAtual`, F1-T01) — a RLS é a segunda camada.
- F0-T06: `--postgres` executou 23 testes e todos foram ignorados (Ryuk/Colima). Rodar no CI/na máquina com Docker
  antes do PR da fase; é a única evidência das políticas e do `FORCE` em PostgreSQL 17.
- F0-T06 (correções da auditoria/revisão, commit desta rodada): `ContextoEspacoRls.definirEspaco` exige
  `definirUsuario` antes e confirma a associação (dono ou membro) com `SELECT` na transação; `espacos` passou a ser
  **dono-only** na leitura/exclusão para permitir a checagem de dono em `espaco_membros` sem recursão; a exclusão de
  conta marca `app.transferencia_posse` antes do `UPDATE`. **161 testes H2** (novos `ConfiguracaoRlsTests` e 3 de
  `ContextoEspacoRlsTests`). Fase 4 amplia leitura de membro e papel. Rodada final: `saveAndFlush` na transferência
  (M1), `verify` da marca no H2 (B3), backup com `SELECT` default, runbooks com `organiza_ai_app`, V006 antes do
  backend na janela, dono restrito ao schema `public` (B1) e CAs por onde foram provados — **163 testes H2**.
- F0-T07 concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T07-base-financeira.md`, decisões em
  `docs/auto/DECISOES-F0.md` (D48–D58). Arquivos: `financas/dominio/{Moeda,Dinheiro,ChaveIdempotencia}` e 7
  exceções; `financas/service/{JsonFinanceiro,TransacoesIdempotencia,IdempotenciaFinanceira,CorridaIdempotenciaException}`;
  `financas/config/{DialetoBanco,VerificacaoUsuarioRls}`; `config/CorsConfig`;
  `database/migrations/V008__financas_idempotencia_auditoria.sql`;
  `backend/src/test/resources/financas/v008-h2.sql`; testes `DinheiroTests` (15), `ChaveIdempotenciaTests` (2),
  `ErrosFinancasDominioTests` (1), `JsonFinanceiroTests` (6), `IdempotenciaBaseTests` (7),
  `IdempotenciaFinanceiraApiTests` (10), `FinancasIdempotenciaTesteController` e 2 cenários em
  `PostgresRlsIsolationTests`. **204 testes H2**.
- F0-T07: a idempotência é um serviço (`IdempotenciaFinanceira.executar`) com duas transações de propósito — leitura
  em `readOnly` e efeito + chave em `REQUIRES_NEW` — porque no PostgreSQL a violação da PK aborta a transação e a
  perdedora da corrida só relê a vencedora em transação nova. Não existe linha "sem resposta" e a requisição
  perdedora desfaz o próprio efeito.
- F0-T07: o arredondamento é único (`Dinheiro.arredondar`, HALF_UP); parcelas e rateio são inteiros com distribuição
  determinística (sobra na 1ª / maior resto) e têm laço de propriedades com 3 000 casos e seed fixa. `BigDecimal`
  só no arredondamento/formatação; o produto do rateio usa `BigInteger`.
- F0-T07: a V008 é PostgreSQL-only; o H2 usa `v008-h2.sql` com as mesmas colunas (conferido por
  `IdempotenciaBaseTests`) e `resposta` textual — `CAST(texto AS JSON)` no H2 trata o texto como *string* JSON.
  Na primeira escrita financeira real (F1-T01) entra o `AuditoriaFinanceiraService` e o expurgo das chaves.
- F0-T08-web concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F0-T08-dinheiro-e-data.md`, decisões em
  `docs/auto/DECISOES-F0.md` (D59–D66). Arquivos novos em `frontend/src/app/financas/`: `dominio/{dinheiro,data,
  problema-api}.ts` com specs; `components/campo-dinheiro/` e `components/campo-data/` (standalone + CVA + CSS +
  specs). **145 testes frontend verdes** (72 novos), `tsc` e build ok; `WARNING` de budget inicial inalterado
  (656,43 kB contra 650 kB de aviso).
- F0-T08-web: a formatação monta `R$ 1.234,56` a partir de `Math.trunc(centavos / 100)` + resto e usa `Intl` só
  para símbolo e agrupamento; o `Intl` de `style: "currency"` **não** recebe `centavos / 100`. A leitura aceita a
  RN-002 (`1234.56`) além do pt-BR e não usa `parseFloat`; a data usa parsing manual (nunca `new Date("AAAA-MM-DD")`)
  e o campo mantém `AAAA-MM-DD` como valor.
- F0-T08-web: o leitor de Problem Details fica como função pura (`traduzirErroApi`) para ser usada em qualquer
  formulário sem serviço global; `message` só é exibido em 4xx de verdade (`400–499`), `detail` nunca é lido e
  5xx/rede devolvem texto fixo — o teste de 500 inclui SQL/NPE no corpo e garante que nada vaza. Na revisão,
  `campos` passou a ter protótipo nulo, limite de 50 itens/300 caracteres e remoção de controles/bidi; 200/302 com
  `message`/`SyntaxError` também caem no texto genérico.
- F0-T09 concluída em 2026-11-29 (modo autônomo, API + Web): spec `docs/specs/F0-T09-threat-model.md`, decisões em
  `docs/auto/DECISOES-F0.md` (D73–D80) e documento `docs/financas/THREAT-MODEL.md`. Um único documento cobre API e
  Web; a seção Mobile (armazenamento local, SecureStore, deep links, offline/retry, anexos, notificações, pinning)
  está marcada como pendente de assinatura no `organiza-ai` e a tarefa fica 🟨. O threat model usa status honesto
  (`Mitigado` × `Mitigado (PG/CI)` × `Parcial/Planejado/Futuro (fase)` × `Aceito (R#)`), 15 riscos aceitos com
  "revisar em", 8 itens de decisão do dono e a lista de testes por classe. Gate completo verde (204 H2 + 145 Karma)
  na entrega original; `--postgres` segue pendente no ambiente. As correções da auditoria (M1–M5/B1–B12) adicionam
  D81–D85, o teste de IP ≤ 45 e `RlsCoberturaMigracoesTests`, elevando o backend a **209 testes H2**.
- F1-T01-api concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F1-T01-contas-financeiras.md`, decisões em
  `docs/auto/DECISOES-F1.md` (D1–D25). Arquivos principais: `database/migrations/V009__financas_contas.sql`;
  `financas/model/{ContaFinanceira,TipoConta,OperacaoAuditoria,EntidadeAuditada}`;
  `financas/repository/ContaFinanceiraRepository`; `financas/dto/ContaFinanceira*` e
  `financas/dto/{CentavosInteiros,CentavosInteirosValidator}`;
  `financas/dominio/{ContaNaoEncontradaException,ContaArquivadaException,ConflitoConcorrenciaException}`;
  `financas/service/{ContaFinanceiraService,AuditoriaFinanceiraService}`;
  `financas/controller/ContaFinanceiraController`; `financas/config/{FinancasDesligado,
  ModuloFinancasErrosResolver,LimiteEscritasFinancas,LimiteEscritasFinancasInterceptor}`; alterados
  `FinancasWebConfig`, `ModuloFinancasInterceptor`, `IdempotenciaFinanceira`, `TransacoesIdempotencia`,
  `JsonFinanceiro`, `VerificacaoUsuarioRls`, `CorsConfig`, `application.properties`, `v008-h2.sql`
  (antes/depois como texto).
  Testes novos: `ContasFinanceirasApiTests` (26, inclui centavos inteiros/limites do `long`, nome/ícone, `GET` por
  id, `versao` ausente, `PUT` com moeda e data inválida, snapshot JSON), `ContasFinanceirasConcorrenciaTests` (4,
  PUT/arquivamento/exclusão com duas transações reais e delete do repositório), `ContasFinanceirasFlagDesligadaTests`
  (3), `ContasFinanceirasMapeamentoTests` (2), `ContasBaseTests` (4), `LimiteEscritasFinancasTests` (6),
  `LimiteEscritasFinanceirasApiTests` (2), `ExpurgoChavesIdempotenciaTests` (1) e +1 em `JsonFinanceiroTests`;
  `PostgresIntegrationTests`/`PostgresRlsIsolationTests` ganharam o fluxo de contas e o cenário de RLS da tabela
  nova. **259 testes H2 verdes** no gate `--backend` (rodada 2).
- F1-T01 (correções da revisão/auditoria, D18–D22): centavos lidos como `JsonNode` + `@CentavosInteiros` (decimal,
  string e inteiro fora do `long` → 400 antes do hash; `Long.MAX_VALUE`/`MIN_VALUE` preservados); `nome` sem
  controle/`<`/`>` e `icone` slug; `PUT` aceita `moeda` igual e recusa divergente com 422; `DELETE` concorrente
  vira 409 (nunca 500); `CorsConfig` expõe `Location`/`Retry-After`; ordem da janela de deploy corrigida
  (V006/V008/V009 antes do jar; só V007 depois).
- F1-T01 (correções da rodada 2, D23–D25): `dataSaldoInicial` restrita ao ano 0001–9999 com `@DataCalendarioIso`
  (400 `DADOS_INVALIDOS` no campo, nunca 409 vindo do PostgreSQL); `nome` recusa invisíveis (`Cf`/`Cs`/`Co`),
  exige ao menos uma letra/número e é normalizado em NFC antes do `strip()`; defesa em profundidade do serviço
  usa `ValorInvalidoException` com `ErroCampo`; README de migrations e §2.1 do deploy criam a role `organiza_ai_app`
  **antes** da V006/V008/V009 (bloco idempotente de `GRANT`s para o caso de a role chegar depois); spec §8.1
  documenta o 409 `CONFLITO_CONCORRENCIA` do `DELETE` perdedor (D21). Gate `--backend` verde com 259 testes H2.
- F1-T01: o 405/415 da flag é fechado por `ModuloFinancasErrosResolver`, adicionado por
  `WebMvcConfigurer.extendHandlerExceptionResolvers`; controllers continuam mapeados e o
  `ModuloFinancasInterceptor` segue como defesa. Com a flag ligada o `ErrosApi` responde 405/415 normalmente — os
  dois estados têm teste.
- F1-T01: a idempotência grava o envelope `{"status","corpo","headers"}` e revalida nome/valor de header no replay
  (`Location`); linhas antigas sem `headers` continuam legíveis. O expurgo de 24 h roda no contexto do espaço, na
  transação da nova chave (sem job/contexto privilegiado).
- F1-T01: `contas_financeiras` no H2 é criada pelo Hibernate (`ddl-auto=create`) e não tem a FK de cascade (o
  mapeamento usa `Long`); paridade de tipos/DDL é guardada por `ContasFinanceirasMapeamentoTests`/`ContasBaseTests`
  e o cascade real pelo `PostgresIntegrationTests`. `--postgres` executou 27 testes e todos ficaram ignorados
  (Ryuk/Colima) — rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker (job `web-postgres`) antes do PR
  da fase; CA11/CA12 da spec ficam pendentes de CI.
- F1-T01-web concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F1-T01-contas-financeiras.md` §12, decisões
  em `docs/auto/DECISOES-F1.md` (D26–D44). Arquivos novos: `financas/models/conta-financeira.ts`,
  `financas/services/conta-financeira.service.ts`, `financas/dominio/idempotencia.ts`,
  `financas/pages/contas/contas.component.{ts,html,css,spec.ts}`; alterados `financas.routes.ts` (+ spec),
  `dominio/data.ts` (`dataHojeApi`) e a casca `financas-placeholder` (sem rota). **200 testes frontend verdes** no
  gate `--frontend` (178 da entrega + 15 da rodada 1 + 7 da rodada 2: 1 do `campo-data` e 6 na tela).
- F1-T01-web (rodada 2, D39–D44): `writeValue` limpa o erro local também ao descartar valor fora do contrato; o foco
  volta ao "Excluir" da conta ao cancelar (e com `Escape`) e vai ao título da lista após excluir; o 401 encerra a
  edição, reseta o formulário e descarta a chave pendente; `acoesBloqueadas = bloqueado || carregando` fecha a janela
  da recarga e a mensagem de 409/404 sobrevive a um erro de recarga; W4 provado com exclusão confirmada e
  `localStorage.length`/`sessionStorage.length` zero. Pendência registrada: moeda padrão em espaço vazio continua
  `BRL` até **F4-T03** (primeira moeda diferente de BRL), sem chamada extra a `GET /api/financas/espaco`.
- F1-T01-web: `/financas` redireciona para `/financas/contas`; a lista usa `incluirArquivadas=true` e separa
  ativas/arquivadas; recarregar depois de cada escrita deixa o servidor como fonte da verdade.
- F1-T01-web (revisão/auditoria, D37/D38): `app-campo-data` limpa o erro local no `writeValue` (reset/cancelar);
  o envio foca nome → saldo → data e o "Confirmar" da exclusão recebe foco com `aria-label` da conta; `cor`/`ícone`
  têm `aria-describedby`/`id`; `POST` preserva o formulário no 404/409 (só a edição reseta); `bloqueado =
  salvando || ocupado` desabilita Editar/Excluir/Atualizar/envio; a chave usa `crypto.getRandomValues` no fallback
  (32 hex, sem `Math.random`). O teste de renovação da chave foi provado por mutação local (removeu a renovação →
  falhou; restaurado). W4 provado com `Storage.prototype.setItem` espionado; `THREAT-MODEL.md` atualizado.
- F1-T01-web: a `Idempotency-Key` nasce na primeira submissão, é reusada só na retentativa do mesmo payload
  (impressão via `JSON.stringify`) e renovada após sucesso ou alteração dos dados; o botão fica desabilitado durante
  o envio. O `PUT` não envia `moeda` (opcional na spec) e envia a `versao` lida; 409 encerra a edição e recarrega.
- F1-T01-web: o `app-campo-dinheiro` da F0-T08 ficou intacto (só magna não negativa); o saldo inicial negativo é um
  checkbox explícito com prévia assinada e o valor é convertido para centavos negativos só no envio.
- F1-T01-web: `rm`/`git rm` são negados no shell do executor autônomo, então a casca `financas-placeholder` (F0-T04)
  ficou no repositório **sem rota**; remover os quatro arquivos no wrap-up da fase (pendência do dono).
- F1-T03-web concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F1-T03-lancamentos.md` §13, decisões em
  `docs/auto/DECISOES-F1.md` (D108–D116). Arquivos novos: `financas/models/lancamento-financeiro.ts`,
  `financas/services/lancamento-financeiro.service.ts`, `financas/pages/lancamentos/lancamentos.component.{ts,html,css,spec.ts}`;
  alterados `financas.routes.ts` (+ spec), `financas-nav.component.html` (+ spec) e os specs de contas/categorias
  (409 de registro em uso). **283 testes frontend verdes** no gate (`234 + 49`) e gate completo verde.
- F1-T03-web (revisão): lista e formulário deixaram de ser desmontados na recarga (antes o `@if (carregando)`
  envolvia a seção inteira): o "Carregando…" é do corpo do card da lista e os dois `<h2 tabindex="-1">` permanecem no
  DOM, então o `focus()` após salvar/excluir chega ao título mesmo com resposta assíncrona (testes com `Subject` +
  `fixture.whenStable()`); no erro de recarga o foco pendente do salvamento também vai ao título do formulário. O
  aviso "Nenhuma categoria de ... ativa." é testado no texto real e nos dois sentidos, o de conta só aparece quando
  `contasDisponiveis` está vazio, e o `<form>` leva `autocomplete="off"` (A4).
- F1-T03-web (revisão): aceitos do `security-auditor` registrados — A1 já em D37/threat model W11; A2 é o contrato da
  F0-T08 (W1/W6); A5 é D94 (dona F1-T06); A6 é R6/D4 (contador por instância); A7 virou **W10** no threat model
  (logout entre abas, revisar na tarefa de sessão/F1-T10).
- F1-T03-web: a tela carrega lançamentos + contas + categorias em `forkJoin` (`incluirArquivadas=true`), usa
  `pagoEm` como status (checkbox + data), não envia `moeda`/`pago`/ids de espaço e recarrega as três listas depois de
  cada escrita; o sinal `+`/`-` do valor é só exibição do tipo, sem soma. Conta/categoria arquivadas aparecem apenas
  para o lançamento que já as usa, e o aviso de RN-014 é informativo (não bloqueia).
- F1-T03-web: 409/404 na edição saem da edição e recarregam com a mensagem do servidor; no `POST` o formulário e a
  chave são preservados; 401 reseta e descarta a chave; o 409 de conta/categoria em uso é exibido pela `message` nas
  telas de contas/categorias (regressão coberta), sem mapa novo em `problema-api.ts`.
- F1-T03-web: `/financas` continua abrindo contas (D27); a sub-navegação passa a Contas · Lançamentos · Categorias e
  Tarefas/Admin/shell não foram tocados; nenhuma dependência nova e nenhum arquivo de backend/banco.
- F1-T04-web concluída em 2026-11-29 (modo autônomo): spec `docs/specs/F1-T04-transferencias.md` §12, decisões em
  `docs/auto/DECISOES-F1.md` (D133–D148). Arquivos novos: `financas/models/transferencia.ts`,
  `financas/services/transferencia.service.ts`, `financas/dominio/transferencias.ts` (+ specs); alterados
  `models/lancamento-financeiro.ts` (tipo de resposta/categoria nula/grupo/direção), `pages/lancamentos/*` e as
  fixtures dos specs de lançamento. **313 testes frontend verdes** no gate `--frontend` (283 + 30).
- F1-T04-web: o modo transferência vive no mesmo formulário da tela de lançamentos (seletor de tipo) e a lista
  consolida as pernas por `grupoTransferenciaId` no cliente, na posição da primeira perna; o valor da transferência
  é neutro (sem `+`/`-`) e o par é classificado em `completa`/`parcial` (perna faltando) × `divergente` (versões
  diferentes/perna repetida), com textos próprios e somente leitura fora do canônico. Editar/excluir sempre pela
  unidade (`grupoId`); ao editar um lançamento comum a opção Transferência não aparece e, ao editar uma transferência,
  o tipo fica travado. Nenhum saldo/total é calculado (F1-T05).
- F1-T04-web: contas arquivadas são oferecidas apenas quando já usadas pela transferência em edição; a origem não
  aparece no destino (RN-022) e moedas diferentes geram aviso não bloqueante (o 422 da API é a autoridade). O
  `errors[]` `contaOrigemId`/`contaDestinoId` marca o select certo; 409/404 na edição saem e recarregam; 401 reseta
  estado/chave. Sem backend, migration, dependência ou mudança fora de `financas/`; `--postgres` não se aplica.
- F1-T05-api concluída em 2026-11-30 (modo autônomo): spec `docs/specs/F1-T05-saldos.md` (§8 contrato, §12 entrega),
  decisões em `docs/auto/DECISOES-F1.md` (D149–D160). Arquivos novos: `financas/dominio/{MovimentoSaldo,
  CalculadoraSaldo}`, `financas/service/{SaldoFinanceiroService,SinalLancamento,SaldosDoEspaco}`,
  `financas/controller/SaldoFinanceiroController`, `financas/dto/{SaldosResponse,ContaSaldoResponse}`; alterado
  `LancamentoFinanceiroRepository` (2 agregações); testes `CalculadoraSaldoTests`, `CalculadoraSaldoPropriedadesTests`,
  `SinalLancamentoTests`, `SaldoFinanceiroServiceTests`, `SaldosFinanceirosApiTests`,
  `SaldosFinanceirosFlagDesligadaTests` e 2 cenários PG (`PostgresIntegrationTests` e `PostgresRlsIsolationTests`).
  **464 H2 verdes**, gate full verde (Karma 313); sem migration/tabela/índice/dependência e sem tocar no núcleo.
- F1-T05-api: a fórmula fica no domínio (`CalculadoraSaldo.compor`, usado pelo serviço; `calcular` é a referência
  comparada com a consulta no teste HTTP). O SQL agrega por tipo/direção e o sinal da RN-012 é aplicado em Java
  (`SinalLancamento`, fail closed); a âncora do realizado é dupla (competência ≥ data inicial e `pagoEm` ≥ data
  inicial) e a do previsto é o realizado de hoje no fuso do espaço (`Clock` injetável). Totais somam exatamente as
  contas devolvidas; arquivadas ficam fora por padrão (RN-015).
- F1-T05-api: `GET /api/financas/saldos?data=AAAA-MM-DD&incluirArquivadas=false`; `data` inválida vira 400
  `VALOR_INVALIDO` com `errors[data]`, vazio/ausente usa o hoje do espaço. Se `-web`/`-mobile` precisarem do saldo
  de uma data passada, o contrato já suporta — não recalcular no cliente.
- F1-T05-web concluída em 2026-11-30 (modo autônomo): spec `docs/specs/F1-T05-saldos.md` §13, decisões D166–D173.
  Arquivos novos: `financas/models/saldo-financeiro.ts`, `financas/services/saldo-financeiro.service.ts` (+ spec);
  alterados `pages/contas/contas.component.{ts,html,css,spec.ts}` e o stub de `financas.routes.spec.ts`. **325 testes
  frontend verdes** no gate full (313 + 12); sem backend/migration/dependência/rota nova.
- F1-T05-web: o card vive na tela de contas e a primeira consulta omite `data`; o campo exibe o `hoje` devolvido pelo
  servidor (nunca a data da máquina) e "Hoje" reconsulta sem `data`. "Ver saldo" aplica a data digitada; a última data
  aplicada é usada nas recargas em segundo plano (Atualizar, checkbox de arquivadas e pós-escrita). Totais e linhas são
  os valores exatos do servidor — o cliente não soma, nem para conferir. Arquivo fora do intervalo seguro vira `—`.
- F1-T05-web: dois `app-campo-data` na mesma tela (saldo e saldo inicial) exigem `ViewChild` por template ref
  (`#campoDataSaldo`/`#campoDataFormulario`); os specs passaram a selecionar o formulário de conta por `.grid form`
  para não colidir com o formulário do card de saldos.
- F1-T05-web (correções da rodada 1): `dataSolicitada` é o que o retry/recargas enviam — gravada no início da
  consulta, atualizada para a `data` da resposta no sucesso — e `dataAplicada` só alimenta o rótulo (D174). A
  primeira resposta não sobrescreve o campo quando ele está dirty; uma resposta fora do shape do contrato (§8.1)
  vira erro genérico com retry em vez de exceção e "Carregando" eterno (D175). Os totais vivem em `dl` com
  `aria-live="polite" aria-atomic="true"` persistente e a seção tem `aria-busy` durante a consulta. A URL não
  persiste `data`/`incluirArquivadas` até a F1-T06 (D176). `formatarValor` exige moeda de escala 2 e mostra `—`
  para JPY (D177). **334 Karma** no gate full.
- F1-T06-api concluída em 2026-11-30 (modo autônomo): spec `docs/specs/F1-T06-lista-de-lancamentos.md` (§8 contrato,
  §12 entrega), decisões D178–D195. Arquivos novos: `financas/dominio/{CursorLancamentos,LimitesConsulta,
  StatusLancamento,
  ConsultaMuitoAmplaException,MuitasRequisicoesException}`,
  `financas/repository/LancamentoFinanceiroConsultaRepository`, DTOs `LancamentosConsultaResponse`/`Historico*`/
  `AcaoLote*`, `financas/service/{FiltrosConsultaLancamentos,LancamentosConsultaMapper,HistoricoLancamentoService,
  LancamentoFinanceiroLoteService}`; alterados `LancamentoFinanceiroController` (rotas `/consulta`,
  `/{id}/historico`, `/acoes-em-lote`), `LancamentoFinanceiroService` (`consultar` + teto 1.000),
  `LancamentoFinanceiroRepository` (sobrecarga paginada `findByEspacoIdOrderByDataDescIdDesc(espacoId, Pageable)`
  para 1.001 linhas, sem `COUNT`), `CategoriaFinanceiraRepository` (`idsFilhas`),
  `LimiteEscritasFinancas` (`registrar(n)`) e `ErrosFinancasApi` (`Retry-After`). **501 H2 verdes** no gate
  `--backend`; sem migration/entidade/dependência e Tarefas/Admin intactos. O cursor é `base64url(data:id)`;
  `categoriaId` de raiz inclui as filhas; o histórico não seleciona IP/UA; o lote é atômico com `versao` por item e
  recusa transferência em par. `--postgres`/CA13 pendente no CI (`web-postgres`). Correções da revisão (rodada 1):
  `itens:[null]` → 400 `DADOS_INVALIDOS` (`errors[itens[i]]`) + guarda no serviço; contrato de erro do lote fixado
  (`DADOS_INVALIDOS` × `VALOR_INVALIDO`); histórico valida entrada antes do 404 e `ocorridoEm` ISO-8601; caminho
  literal do lote em `GET/PUT/DELETE` → 405; `LimitesConsulta` (50/100); rota legada com `Deprecation: true` e
  query ignorada; corrida real do `@Version` provada com `TransactionTemplate`; D187/spec §9 sem `COUNT`.
- F1-T06-web **concluída**: `LancamentoFinanceiroService.listar()` saiu e a tela usa `/consulta` (o array legado
  continua válido até 1.000, mas o novo contrato é `{itens, proximoCursor, temMais}`); os filtros e o "carregar
  mais" usam o cursor devolvido como veio. A tela de contas (F1-T05-web) segue com `data`/`incluirArquivadas` fora
  da URL; persistir esses campos é decisão própria da tela de contas (a D176 cobre os filtros de lançamentos).
- **Hotfix de segurança em produção (2026-11-28):** backport na `release/3.3.1` (PR #19) e só o `backend.jar`
  trocado na VM (`/opt/organiza-ai/releases/20261128-2350-3.3.1f-hotfix1`, SHA-256 `3f7f412a…8e59`); smoke tests
  ok e bypass respondendo 400 no backend. Rollback: symlink para `releases/20261123-3.3.1f` + restart.
- F0-T02: 98 testes H2 + 8 PostgreSQL verdes; `--postgres` via Colima
  (`DOCKER_HOST=unix://$HOME/.colima/default/docker.sock`, `TESTCONTAINERS_RYUK_DISABLED=true`).
- Revisão aprovada com ressalvas; correções aplicadas: 5xx de `ErroDominio` fail closed, CORS com `X-Correlation-Id`, headers `Allow`/`Accept`, `ErroDominio`/`ErroCampo` com `IllegalStateException`.
- RISCO-01 e BUG-01 resolvidos.
- F0-T01 fechada na main (`5c0a6c0`); gate `--backend` verde em 2026-11-28.
- Nunca editar dentro de `dev-standards/`; a tag fica registrada só no `STACK.md` (o gate lê de lá).
- **F1-T13-web (2026-12-02):** a CSP da SPA e o `log_format` sem query estão **versionados e testados** em
  `docs/deploy/nginx/` (`csp-spa-bloqueio.conf`, `csp-spa-report-only.conf`, `financas-log-sem-query.conf`,
  `financas-location-sem-query.conf`) e verificados por `cd frontend && npm run build && npm run
  build:verificar-csp` (79 verificações; Chrome 158; exatamente 12 diretivas, `location ^~`, extratores sem
  comentários; controle negativo e mutação). **Nada foi aplicado no Nginx:** o passo do dono (report-only no ensaio →
  bloqueio no deploy, `nginx -t`/`nginx -T | grep 'location ~'`, conferir o `financas-access.log` **e o residual do
  `error.log`**, e validar os cinco headers) está em `docs/financas/CSP-E-NGINX.md` §3–§5/§7 e nos P6/P8 do
  checklist. A verificação não está no gate (decisão D331).
