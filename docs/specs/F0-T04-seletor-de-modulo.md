# Spec F0-T04: Seletor de módulo "Tarefas | Finanças"

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: cria o seletor e a casca de Finanças nos
> clientes, sem nenhuma tela financeira de negócio, sem mock de dados e sem migration.

- **Status:** Aprovada (modo autônomo, 2026-11-29)
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T04 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-15 (feature flag), RNF-14 (compatibilidade) · **Regras:** nenhuma RN de dinheiro se aplica
  (ver §4) · **ADRs:** 0011, 0002, 0004
- **Sub-tarefas:** `F0-T04-web` (organiza-ai-web, **concluída nesta entrega**) · `F0-T04-mobile`
  (organiza-ai, **explícita e pendente** — ver §9). A API não tem parte nesta tarefa (`—` no roadmap): o
  contrato `GET /api/modulos` já foi entregue na F0-T03.
- **Depende de:** F0-T03 ✅ (`GET /api/modulos` autenticado) e F0-T02 ✅ (Problem Details, para tratar falhas).

## 1. Problema e objetivo

Os clientes já sabem que Tarefas existe sempre e que Finanças depende da flag
`app.modulos.financas.habilitado`, anunciada por `GET /api/modulos` (F0-T03). Falta a navegação: hoje web e app
só têm as abas de Tarefas, então uma pessoa não consegue trocar de módulo nem enxergar que Finanças existe
quando está habilitado. Ao mesmo tempo, com a flag desligada nada de Finanças pode aparecer — nem item de menu,
nem rota acessível — e Tarefas não pode mudar.

**Objetivo:** entregar nos dois clientes (a) a leitura única de `GET /api/modulos` por sessão, (b) o seletor
"Tarefas | Finanças" no topo da navegação, visível **somente** com `financas=true`, (c) uma casca de Finanças
honesta (sem tela de negócio e sem dado fictício) e (d) a lembrança local do último módulo usado por aparelho,
sem alterar abas, rotas ou fluxos de Tarefas. Sucesso observável: flag ligada mostra o seletor e a casca;
flag desligada esconde o seletor e digitar `/financas` não quebra o app; falha de `/api/modulos` esconde Finanças
(falha fechada); nenhuma chamada repetida do endpoint por sessão.

## 2. Usuários e cenários

- **Pessoa no web (Tarefas):** "continuo vendo Início, Tarefas, Planejar, Foco, Hábitos, Revisão, Categorias,
  Lixeira e Perfil exatamente como hoje; com a flag ligada aparece o seletor no topo da barra lateral".
- **Pessoa no web (Finanças com a flag ligada):** "clico em Finanças, vejo uma página honesta dizendo que as
  telas chegam na 4.0 e volto para Tarefas quando quiser".
- **Pessoa no web (flag desligada):** "não vejo Finanças em lugar nenhum; se eu digitar `/financas` na URL, o app
  me leva para Início em vez de mostrar erro ou tela em branco".
- **Pessoa no app (F0-T04-mobile):** "faço a mesma troca de módulo no cabeçalho/Início, com as abas de Finanças
  próprias quando a flag estiver ligada; o app lembra o último módulo no aparelho".
- **Suporte:** "com Finanças desligada, o cliente não oferece o módulo e a rota não responde como se existisse
  (coerente com o 404 do backend)".
- **Desenvolvedor:** "o consumo do endpoint está em um serviço só, testável, com falha fechada".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | O cliente lê `GET /api/modulos` uma única vez por sessão, depois do login, e expõe o estado dos módulos | Must |
| RF-02 | O seletor "Tarefas \| Finanças" aparece no topo da navegação **somente** quando `financas=true` | Must |
| RF-03 | Com a flag ligada, selecionar Finanças leva a `/financas` (web) e a rota existe dentro do `AppShellComponent` | Must |
| RF-04 | A casca de Finanças é uma página vazia/placeholder honesta ("Finanças ainda não tem telas nesta versão"), sem mock de dados e sem chamada financeira | Must |
| RF-05 | Com a flag desligada, o seletor não é renderizado e digitar `/financas` redireciona para `/home` sem erro | Must |
| RF-06 | Falha ao ler `/api/modulos` equivale a `financas=false` (falha fechada): seletor oculto e `/financas` redireciona | Must |
| RF-07 | O último módulo usado é lembrado por aparelho (preferência local) e retomado ao cair na home quando Finanças está habilitado | Should |
| RF-08 | O menu, as rotas, os fluxos e os textos de Tarefas e do Admin não mudam | Must |
| RF-09 | O app (mobile) replica o seletor e a regra da flag na F0-T04-mobile, consumindo o mesmo endpoint | Must (mobile) |

## 4. Regras de negócio

Nenhuma RN de `REGRAS-DE-NEGOCIO.md` se aplica: não há dinheiro, saldo, parcela, cálculo nem escrita. As regras
abaixo são **regras de contrato (RC)** desta spec, rastreadas nos nomes dos testes.

- **RC-01** O contrato consumido é o da F0-T03: `GET /api/modulos` autenticado responde
  `{"tarefas": true, "financas": <boolean>}`; novas chaves podem aparecer e devem ser ignoradas. O cliente não
  muda a API.
- **RC-02** O seletor é **derivado do servidor**: só aparece com `financas === true`. Valor ausente, não booleano
  ou chamada com erro vale `false` (falha fechada, coerente com o 404 do backend).
- **RC-03** A leitura acontece uma vez por sessão. O resultado é cacheado em memória e reutilizado pelo guard e
  pelo seletor; nova leitura só em novo carregamento da aplicação (recarregar a página).
- **RC-04** Com a flag desligada, `/financas` **redireciona para `/home`** (rota padrão já existente). Não se cria
  uma tela "módulo não disponível" nem se revela o módulo: o comportamento é o de rota comum não oferecida. O app
  mobile aplica a mesma regra (volta à aba de Tarefas).
- **RC-05** A preferência do último módulo é **por aparelho**, armazenada em `localStorage` na chave
  `organiza-modulo-ativo` com os valores `tarefas` ou `financas`; padrão `tarefas`; valor inválido ou
  `localStorage` indisponível não quebra o app (cai em `tarefas`). No web ela é retomada no máximo uma vez por
  carregamento do shell, e só quando a rota de entrada é `/home`.
- **RC-06** A casca de Finanças não consulta `/api/financas/**`, não renderiza valores, não usa dado fictício e
  não cria componente de dinheiro (F0-T08). O seletor de módulo e o menu de Tarefas são os únicos elementos
  novos na navegação.
- **RC-07** Acessibilidade: o seletor é um grupo de botões com rótulo acessível, estado selecionado
  (`aria-pressed`) e foco visível; a casca tem título e texto legíveis. Nada depende só de cor.
- **RC-08** Sem dependência nova e sem migration. O web usa `HttpClient`, `Router` e `localStorage` já presentes.

## 5. Fora de escopo

- Qualquer tela financeira real (resumo, lançamentos, contas, cartões, orçamentos, metas, relatórios,
  categorias): chegam a partir da Fase 1.
- Componentes de dinheiro/data, `Idempotency-Key`, Problem Details de escrita e chamadas a `/api/financas/**`
  (F0-T08 e Fase 1).
- Abas/itens de menu próprios de Finanças. ADR-0011 prevê o menu completo; nesta tarefa só o seletor e a casca.
- Alterar `GET /api/modulos`, a flag ou o guard do backend.
- Preferência sincronizada entre aparelhos ou por conta (a decisão do ADR-0011 é local por aparelho).
- Implementação da parte `-mobile` neste repositório.

## 6. Critérios de aceite

- [x] **CA1** — Dado `GET /api/modulos` respondendo `financas=true`, quando o shell autenticado abre, então o
  seletor "Tarefas | Finanças" aparece no topo da barra lateral e clicar em Finanças navega para `/financas`,
  que renderiza a casca honesta (sem dados).
- [x] **CA2** — Dado `financas=false`, quando o shell autenticado abre, então o seletor não é renderizado.
- [x] **CA3** — Dado `financas=false` e a URL `/financas` digitada, quando a rota é resolvida, então o app
  redireciona para `/home` sem erro, tela em branco ou mensagem de módulo inexistente.
- [x] **CA4** — Dado que a chamada a `/api/modulos` falha (rede/5xx/401), quando o shell abre, então Finanças fica
  escondido (falha fechada), `/financas` redireciona para `/home` e Tarefas continua funcionando.
- [x] **CA5** — Dado o mesmo carregamento, quando o seletor e o guard precisam do estado, então
  `GET /api/modulos` é chamado **uma vez** (sem duplicar a requisição).
- [x] **CA6** — Dado que a pessoa escolhe Finanças, quando volta ao app em `/home` no mesmo aparelho e com a flag
  ligada, então Finanças é retomado uma vez; com a flag desligada ou preferência `tarefas`, a home continua em
  Tarefas. A escolha de Tarefas sobrescreve a preferência.
- [x] **CA7** — Dado a preferência com valor inválido ou `localStorage` indisponível, quando o app abre, então
  não há exceção e o padrão é Tarefas.
- [x] **CA8** — Dado `financas=false`, quando o shell autenticado abre, então o host do seletor **não ocupa
  espaço** (a margem de 14 px pertence ao seletor renderizado e `:host(:empty)` fica `display:none`), de modo que
  o menu de Tarefas não desce.
- [x] **CA9** — Dado que a pessoa está na casca de Finanças, quando clica em "Voltar para Tarefas", então a
  preferência local passa a ser `tarefas` e o próximo acesso não reabre Finanças.
- [x] **CA10** — Dado que a área autenticada é destruída (logout, 401 ou troca de sessão), quando uma nova sessão
  abre, então o estado em memória é descartado e `GET /api/modulos` é lido de novo; a preferência do aparelho
  permanece.
- [x] **CA11** — Dado que `GET /api/modulos` não responde em 5 s, quando o timeout dispara, então o estado fica
  `financas=false` (falha fechada) e o guard não fica pendurado.
- [x] **CA12** — Dado `financas=true` em largura ≤980 px (sidebar off-canvas), quando a navegação inferior é
  exibida, então ela ganha o item "Finanças" para `/financas`; com `financas=false` continua com os cinco itens
  atuais e sem deslocamento de layout.
- [ ] **CA-mobile** — Dado o app `organiza-ai` na F0-T04-mobile, quando `financas=true`, então o cabeçalho mostra
  o seletor, as abas de Finanças existem e a preferência local é respeitada; com `financas=false`, o seletor some
  e as rotas de Finanças voltam para Tarefas. **Pendente (outro repositório).**
- [x] **CA-tarefas** — O menu e as rotas de Tarefas, o Admin, os textos e os fluxos existentes permanecem
  idênticos; a suíte do frontend e o gate `--frontend` seguem verdes, sem teste enfraquecido.

> Não há critério com valores em reais: não há campo monetário, cálculo nem dado financeiro nesta tarefa.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** o cliente não decide autorização; apenas reflete o que o servidor autenticado anuncia.
  Falha fechada (RC-02). A preferência não é dado pessoal sensível e fica só no `localStorage` do aparelho; nada
  de token ou segredo é gravado nela. Nenhuma rota nova é pública: `/financas` herda `authGuard` do shell.
- **Dados pessoais e retenção:** nenhum dado novo no servidor; a preferência local pode ser apagada pelo usuário
  limpando os dados do navegador. Nada é enviado ao backend. Sair da área autenticada descarta o estado de módulos
  em memória, mas **não** apaga a preferência do aparelho.
- **Performance:** uma única chamada a `GET /api/modulos` por sessão, sem polling, com **timeout de 5 s** e falha
  fechada; o chunk de Finanças é lazy (`loadChildren`), então quem não usa Finanças não baixa a casca.
- **Acessibilidade:** grupo com rótulo, `aria-pressed`, foco visível, contraste pelos tokens do design system;
  casca com título semântico. Sidebar colapsada continua utilizável e, abaixo de 980 px (sidebar off-canvas), a
  navegação inferior ganha o item "Finanças" quando a flag está ligada, sem depender de abrir a sidebar.
- **Compatibilidade:** nenhum menu/rota/texto de Tarefas ou Admin muda; com a flag desligada o comportamento
  visível é o atual (Finanças simplesmente não existe) e o seletor não reserva espaço (sem deslocamento de 14 px).
- **Observabilidade:** nenhum log novo; falha de `/api/modulos` é tratada silenciosamente como módulo desligado.

## 8. Contrato da API (consumo)

A tarefa **não altera** o contrato; consome o da F0-T03.

| Método | Rota | Request | Response | Erros tratados no cliente |
|---|---|---|---|---|
| GET | `/api/modulos` | — (Bearer pelo `authInterceptor`) | 200 `{"tarefas": true, "financas": false}` | 401 (interceptor manda ao login), 5xx/rede → falha fechada (`financas=false`) |

**200 — Finanças desligada (padrão)**:
```json
{ "tarefas": true, "financas": false }
```

**200 — Finanças ligada**:
```json
{ "tarefas": true, "financas": true }
```

O cliente só lê `financas` (booleano) e ignora chaves futuras. `tarefas` é sempre `true` e não controla o menu
atual.

## 9. Impacto por camada

- **API:** nenhuma mudança. Reaproveita `GET /api/modulos` (F0-T03); sem migration, sem DTO novo.
- **Web (F0-T04-web, concluída):**
  - `services/modulos.service.ts` (novo): `GET /api/modulos` uma vez (cache em memória com `shareReplay`),
    `timeout(5_000)`, `limpar()` para descartar o estado ao sair da área autenticada, sinal `financasHabilitado`,
    estado `carregado`, falha fechada e preferência local do último módulo (`organiza-modulo-ativo`).
  - `shell/modulo-seletor.component.ts|html|css` (novo): seletor "Tarefas | Finanças" no topo da barra lateral;
    oculto quando a flag está desligada, sem reservar espaço; navega e persiste a preferência; retoma o último
    módulo ao cair em `/home` uma vez por carregamento; cancela as subscrições no `ngOnDestroy`.
  - `shell/app-shell.component.ts|html|css` (alterado): importa o seletor e o posiciona acima do menu; acrescenta
    "Finanças" à navegação inferior só com a flag ligada (sem alterar os 5 itens com a flag desligada); chama
    `modulos.limpar()` no `ngOnDestroy`. Menu, rotas e textos de Tarefas não mudam.
  - `financas/financas.routes.ts` (novo): rota lazy `financas` (`loadChildren`) com a casca.
  - `financas/financas.guard.ts` (novo): `CanActivateFn` que libera com `financas=true` e redireciona para
    `/home` caso contrário (inclui falha fechada).
  - `financas/pages/financas-placeholder/financas-placeholder.component.ts|html|css` (novo): página honesta, sem
    dados, falando em "neste ambiente", com retorno para Tarefas que grava `tarefas` na preferência local.
  - `app.routes.ts` (alterado): filho `financas` do `AppShellComponent` com o guard e o lazy load. Nenhuma rota
    existente muda.
- **Mobile (F0-T04-mobile, pendente em `organiza-ai`):** replicar o comportamento no Expo/React Native —
  ler `GET /api/modulos` uma vez após o login (mesmo serviço/estado), mostrar o seletor no cabeçalho/aba Início
  só com `financas=true`, criar as rotas em `app/(main)/financas/` com layout de abas próprio (ADR-0011), casca
  honesta sem dados e preferência local por aparelho (ex.: `AsyncStorage`), voltando para Tarefas com a flag
  desligada. Não implementar neste repositório nem marcar como concluída.
- **Skills:** `ds-frontend` + `organiza-financas-web` (+ `ds-code-nodejs` para o TS dos serviços), `ds-security`,
  `ds-testing`.
- **Threat model:** não nesta tarefa (entra no F0-T09). O risco tratado aqui é não expor módulo desligado e não
  abrir rota sem autenticação.
- **ADR:** nenhuma nova. ADR-0011 decide o seletor; ADR-0002 a flag; ADR-0004 os nomes em português.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| `GET /api/modulos` com `financas=true` → estado habilitado e uma única chamada | Web | Jasmine + `HttpTestingController` | RF-01, CA5, RC-01/RC-03 |
| `financas=false` → estado desabilitado | Web | Jasmine + `HttpTestingController` | RF-02, RC-02 |
| Falha (5xx/rede) → `financas=false` (falha fechada) | Web | Jasmine + `HttpTestingController` | RF-06, CA4, RC-02 |
| Sem resposta em 5 s → `financas=false` (timeout, falha fechada) | Web | Jasmine + `fakeAsync`/`tick` | RF-06, CA11 |
| Após `limpar()`, nova leitura de `GET /api/modulos` (segunda requisição) e preferência preservada | Web | Jasmine + `HttpTestingController` | RF-01/RF-07, CA10 |
| Resposta em voo que chega depois de `limpar()` não repovoa o estado; a nova sessão relê | Web | Jasmine + `fakeAsync` | RF-01, CA10 |
| Seletor visível com a flag ligada e oculto com a flag desligada | Web | componente | RF-02, CA1/CA2 |
| Flag chega depois da montagem (`signal` false → true) e a bottom nav/seletor reagem | Web | componente | RF-02, CA1/CA12 |
| Sidebar colapsada mantém os botões acessíveis (aria-label/title) e esconde o rótulo completo | Web | componente/DOM | RC-07 |
| Com a flag desligada, o host do seletor não ocupa espaço (display none, margem 0, altura 0) | Web | componente/DOM | RF-02, CA8 |
| "Voltar para Tarefas" na casca grava `tarefas` na preferência | Web | componente | RF-07, CA9 |
| Navegação inferior com 5 itens com a flag desligada e com Finanças antes de Perfil com a flag ligada | Web | componente | RF-02, CA12 |
| Clique em Finanças navega para `/financas` e grava a preferência; Tarefas grava e vai para `/home` | Web | componente | RF-03/RF-07, CA6 |
| Preferência Finanças retomada uma vez ao cair em `/home`; flag desligada ou preferência Tarefas não retoma | Web | componente | RF-07, CA6 |
| `/financas` com a flag ligada renderiza a casca honesta (sem dados) | Web | rota + `RouterTestingHarness` | RF-03/RF-04, CA1 |
| `/financas` com a flag desligada redireciona para `/home` | Web | guard/rota | RF-05, CA3, RC-04 |
| `/financas` com falha em `/api/modulos` redireciona para `/home` | Web | guard/rota | RF-06, CA4 |
| Menu, rotas e testes existentes de Tarefas/Admin seguem verdes | Web | suíte existente | RF-08, CA-tarefas |
| Seletor e regra da flag no app | Mobile | Jest / RN Testing Library (na F0-T04-mobile) | RF-09, CA-mobile |
| Gate `--frontend` (tsc, build, testes) | repo | script | DoD |

Execução final da parte web em 2026-11-29, já com as duas rodadas de correções do `reviewer`:
`bash scripts/verify-premium.sh --frontend` verde — **73 testes** Karma/Jasmine, 0 falhas (30 novos entre
serviço, seletor, guard, rota, casca e shell; o restante é a suíte existente), `tsc --noEmit` e `ng build` sem
erro. As rodadas acrescentaram timeout de 5 s e `limpar()` com token de geração no serviço, host sem espaço com a
flag desligada, gravação da preferência no "Voltar", limpeza do estado no `ngOnDestroy` do shell, item Finanças na
navegação inferior, stubs reativos com `signal` e rótulos acessíveis na sidebar colapsada. O build emite
**WARNING** de budget do chunk inicial (656,43 kB contra o aviso de 650 kB; o erro só em 1 MB) — o gate passa e o
aviso ficou registrado no `PROGRESS.md`. A parte `-mobile` **não** foi executada neste repositório (ver
CA-mobile); a tarefa permanece 🟨 no roadmap até lá.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções e motivo) em
`docs/auto/DECISOES-F0.md` (seção F0-T04-web, D10–D20):

- **D10 — Escopo:** entregar a parte web agora e deixar a mobile explícita para o repositório `organiza-ai`.
- **D11 — Leitura única:** serviço com cache em memória, falha fechada.
- **D12 — Flag desligada em `/financas`:** redirecionar para `/home` (não criar tela "não disponível").
- **D13 — Rota lazy:** `loadChildren` em `financas/financas.routes.ts` dentro do shell.
- **D14 — Seletor:** topo da sidebar, oculto quando a flag está desligada, menu de Tarefas intacto.
- **D15 — Preferência:** `localStorage` por aparelho, retomada única ao cair em `/home`.
- **D16 — Casca:** placeholder honesto, sem mock e sem chamada financeira.
- **D17 — Sessão:** `ModulosService.limpar()` chamado no `AppShellComponent.ngOnDestroy`; cobre logout, 401 e
  saída da área autenticada sem acoplar o interceptor.
- **D18 — Timeout:** `timeout(5_000)` antes do `catchError`; resultado fechado e guard sem pendurar.
- **D19 — Navegação inferior:** item "Finanças" só com a flag ligada, antes de Perfil e com 6 colunas; com a flag
  desligada a bottom nav continua com os 5 itens atuais.
- **D20 — Regressão visual/casca:** margem do seletor no elemento renderizado e `:host(:empty)` sem espaço;
  "Voltar para Tarefas" grava a preferência; texto da casca fala em "neste ambiente".
