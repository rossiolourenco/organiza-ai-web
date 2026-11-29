# Decisões — Fase F0 (modo autônomo)

> Registro das decisões tomadas sem humano respondendo (seção "Modo autônomo" do `AGENTS.md`).
> Contexto, opções, escolha e motivo. Ordem cronológica por sub-tarefa.

## F0-T03-api (2026-11-29) — feature flag e `GET /api/modulos`

### D1 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F0-T03` com API ● e Web/Mobile `—`.
- **Opções:** (a) entregar só a API e deixar o consumo para a F0-T04; (b) adiantar o cliente Angular.
- **Escolha:** (a).
- **Motivo:** é o que o roadmap e a ordem "API → clientes" determinam; a F0-T04 é a dona do seletor de módulo
  (ADR-0011). Adiantar criaria tela sem especificação própria.

### D2 — Dono do `GET /api/modulos` e formato do corpo
- **Contexto:** ARQUITETURA §2.2 proíbe o núcleo de importar `financas`; ADR-0011 manda os clientes lerem
  `GET /api/modulos` para saber se Finanças está habilitado.
- **Opções:**
  (a) controller dentro de `financas` (o endpoint "é do módulo");
  (b) controller no núcleo lendo a propriedade direto do `Environment`;
  (c) controller no núcleo + interface `ModuloHabilitado` no núcleo, implementada por `FeatureFlagFinancas`.
- **Escolha:** (c), com corpo plano `{"tarefas": true, "financas": <flag>}`.
- **Motivo:** `/api/modulos` é contrato de plataforma e vai crescer com outros módulos; a interface deixa o
  núcleo enumerar módulos sem importar o pacote deles (direção `financas → núcleo`). (a) mistura contrato de
  plataforma com o módulo; (b) duplicaria o nome da propriedade em dois lugares. Corpo plano é o mais simples para
  os clientes (`modulos.financas`), aditivo para novos módulos e não exige DTO novo.

### D3 — Autenticação e RBAC de `GET /api/modulos`
- **Contexto:** o `AutorizacaoFilter` protege todo `/api/**` exceto login/cadastro; a flag não é segredo, mas
  também não precisa ser pública.
- **Opções:** (a) exigir Bearer (comportamento padrão); (b) tornar pública como login; (c) exigir ADMIN.
- **Escolha:** (a), qualquer conta ativa (USER/ADMIN/SUPER_ADMIN), sem RBAC extra.
- **Motivo:** menor mudança (nenhum caminho público novo, nenhuma regra nova no filtro); o seletor de módulo é de
  qualquer usuário autenticado e os clientes só o mostram depois do login (ADR-0011). ADMIN bloquearia o caso de
  uso principal.

### D4 — Padrão da flag
- **Contexto:** ADR-0002 diz `false` em produção; não havia definição do padrão em local/teste.
- **Opções:** (a) `false` em todos os perfis; (b) `true` em `local`; (c) `true` no teste.
- **Escolha:** (a), sobrescrevível por `MODULOS_FINANCAS_HABILITADO` (env) ou `-Dapp.modulos.financas.habilitado`.
- **Motivo:** um só padrão mantém o comportamento atual em qualquer ambiente e evita que uma suíte herde a flag
  ligada sem querer. Os testes que precisam da flag ligada declaram a propriedade explicitamente; quem
  desenvolve Finanças liga por variável de ambiente.

### D5 — Como bloquear `/api/financas/**` com a flag desligada
- **Contexto:** ARQUITETURA §2 pede `FeatureFlagFinancas` (404 se desligado); ainda não existe rota financeira.
- **Opções:** (a) filtro servlet próprio antes do MVC; (b) `HandlerInterceptor` em `/api/financas/**`; (c) checagem
  dentro de cada controller futuro.
- **Escolha:** (b), com 404 Problem Details (`NAO_ENCONTRADO` + "Recurso não encontrado."), e uma rota de teste em
  `src/test` para provar os dois estados.
- **Motivo:** o interceptor roda depois do `AutorizacaoFilter` (401 antes do 404, sem disputa de ordem entre
  filtros servlet) e só em handlers mapeados — rota inexistente continua caindo no `ErrosApi`. 404 (e não 403)
  não revela que o módulo existe; usar o mesmo corpo do 404 de rota inexistente evita um `code` novo. (c)
  espalharia a checagem por todos os controllers futuros e é fácil esquecer.

### D6 — Teste de arquitetura sem ArchUnit
- **Contexto:** ARQUITETURA §2.2 pede teste de arquitetura; regra do projeto proíbe dependência nova sem
  aprovação (e não há humano no modo autônomo).
- **Opções:** (a) ArchUnit; (b) scan de fontes com `java.nio.file`; (c) checagem só no CI com `grep`.
- **Escolha:** (b), em JUnit, cobrindo (i) núcleo não importa `financas` e (ii) `financas.dominio` sem
  Spring/JPA/Jackson, com contagem mínima de arquivos para não passar vazio.
- **Motivo:** zero dependência nova, roda junto da suíte (`mvnw test`) e no gate; (c) dependeria de shell no CI,
  fora da suíte.

### D7 — Banco de dados
- **Contexto:** a tarefa mexe só em configuração e código.
- **Escolha:** nenhuma migration, entidade ou repositório; `ddl-auto=validate` continua válido sem mudança.
- **Motivo:** a flag é configuração e `/api/modulos` não persiste nada (MODELO-DE-DADOS não é tocado). O gate
  `--postgres` ainda é rodado por tocar `backend/`.

### D8 — Leitura da flag: vazio desliga, valor inválido falha o boot (correção da revisão)
- **Contexto:** a primeira versão lia a flag como `boolean` direto do `@Value`. Com
  `MODULOS_FINANCAS_HABILITADO=` (variável definida e vazia, comum em runbook/`EnvironmentFile`), a conversão
  falha e derruba o boot — indisponibilidade por configuração vazia. Valor como `yes` também não tem semântica
  definida.
- **Opções:** (a) vazio e inválido caem em `false`; (b) vazio cai em `false`, inválido falha o boot com mensagem
  clara.
- **Escolha:** (b). A flag é lida como `String` e normalizada com `strip()` + `isBlank()` (NBSP normalizado para
  espaço, porque `Character.isWhitespace` não cobre U+00A0): nulo/ausente/vazio/branco → `false`; `true`/`false`
  (case-insensitive) → valor; qualquer outro → `IllegalStateException` citando
  `app.modulos.financas.habilitado` e `MODULOS_FINANCAS_HABILITADO`.
- **Motivo:** erro de digitação num kill switch de release não pode ser silencioso (desligar/ligar o módulo sem
  ninguém perceber); o boot falha barulhento e o log aponta a variável. Vazio é um estado legítimo de ambiente
  não configurado e não deve causar indisponibilidade. Coberto por `FeatureFlagFinancasTests` (construtor +
  `ApplicationContextRunner`).

### D9 — Ids de módulo: normalizar e falhar na inicialização (correção da revisão)
- **Contexto:** `ModulosController` montava o mapa por `put`, então um módulo com id `tarefas` ou repetido
  sobrescrevia o valor sem aviso — id é contrato público (RC-04) e não pode mudar em silêncio. A primeira
  correção ainda era sensível a caixa (`TAREFAS` passava como módulo novo).
- **Opções:** (a) manter sobrescrita; (b) normalizar (`strip()` + `toLowerCase(Locale.ROOT)`), validar formato
  `^[a-z][a-z0-9-]*$` e falhar no startup para id inválido/reservado/duplicado; (c) ignorar duplicados com log.
- **Escolha:** (b), no construtor do controller: id nulo, fora do formato, `tarefas` (reservado pelo núcleo, em
  qualquer caixa/espaço) ou repetido após a normalização lançam `IllegalStateException`; a chave exposta é sempre a
  normalizada e o mapa é imutável.
- **Motivo:** erro de programação deve falhar cedo e barulhento, como no `ErroDominio`; (c) esconderia o problema
  e o cliente receberia um módulo a menos. Coberto por `ModulosControllerTests` (sem contexto HTTP), incluindo
  `Tarefas`, `TAREFAS`, `tarefas `, id com espaço/acento e id com maiúscula válida normalizada.

## Pendências registradas para F1-T01

- **Guard da flag × 405/415 (achado médio):** como o guard é `HandlerInterceptor`, uma rota financeira mapeada
  com a flag desligada ainda revela que o caminho existe ao responder 405/415 em vez de 404. Não há rota real
  hoje, então o risco é latente. **Gatilho:** antes da primeira rota `/api/financas/**` real (F1-T01), o guard
  precisa cobrir 405/415 — opções: `@ConditionalOnProperty` nos controllers financeiros (a rota nem é mapeada com
  a flag desligada) ou filtro depois do `AutorizacaoFilter` normalizando 404. Decisão do orquestrador: fica para
  a F1-T01.
  **Atualização F0-T05:** `GET /api/financas/espaco` é a primeira rota real do prefixo. Com a flag desligada o
  `GET` responde 404 idêntico ao de rota inexistente (testado em `EspacoFinanceiroFlagDesligadaTests`), mas um
  método diferente (ex.: `POST /api/financas/espaco`) ainda cai no 405 do `ErrosApi` e revela o caminho, porque o
  interceptor só roda quando há handler. O gatilho da correção continua sendo a F1-T01 (primeira rota de
  **negócio** e onde o padrão para os controllers futuros será definido); até lá o risco é o mesmo já registrado,
  agora observável. Não foi alterado nesta tarefa para não mudar unilateralmente o desenho do guard decidido na
  F0-T03.
- **CORS sem `Idempotency-Key`:** `CorsConfig` permite `Content-Type`, `Authorization` e `X-Correlation-Id`.
  O header de idempotência das criações financeiras (ADR-0008, RN-100) precisa entrar no preflight antes de a
  primeira escrita financeira existir — F1-T01 (primeira rota) ou F0-T07 (base de idempotência).

## F0-T04-web (2026-11-29) — seletor de módulo "Tarefas | Finanças"

### D10 — Escopo: web agora, mobile depois
- **Contexto:** o roadmap marca `F0-T04` com Web ● e Mobile ●; a spec cobre os dois e a ordem é API → Web → Mobile.
  A parte `-mobile` vive em outro repositório (`organiza-ai`) e não pode ser implementada aqui.
- **Opções:** (a) implementar só o web e deixar a spec registrando o que o app deve fazer; (b) tentar antecipar
  código do app neste repositório; (c) adiar toda a tarefa até o repositório mobile.
- **Escolha:** (a). A spec `docs/specs/F0-T04-seletor-de-modulo.md` cobre web e mobile; a parte mobile fica
  explícita como pendente e o roadmap marca a tarefa como 🟨 até a `F0-T04-mobile`.
- **Motivo:** separação por repositório já adotada nas sub-tarefas; mexer no app daqui seria fora de escopo e não
  testável. Adiar o web bloquearia a fase sem motivo.

### D11 — Leitura de `GET /api/modulos`: uma vez por sessão, falha fechada
- **Contexto:** ADR-0011 manda o seletor depender do endpoint; o shell é o único ponto autenticado comum ao web.
- **Opções:** (a) ler no `AppShellComponent` a cada navegação; (b) serviço com cache em memória e
  `shareReplay`, lido quando o shell monta; (c) ler em cada componente que precisa.
- **Escolha:** (b), em `services/modulos.service.ts`: uma requisição por carregamento da aplicação, estado em
  `signal`, `financas === true` como único critério e `catchError` devolvendo `financas=false`.
- **Motivo:** cumpre "uma vez após o login", evita requisição repetida no guard e no seletor e centraliza a
  falha fechada. (a) duplicaria chamadas; (c) espalharia a regra.

### D12 — Flag desligada em `/financas`: redirecionar para `/home`
- **Contexto:** com a flag desligada a rota não deve ser oferecida, mas digitar a URL não pode quebrar o app.
- **Opções:** (a) redirecionar para `/home`; (b) renderizar uma tela "módulo não disponível"; (c) `404` do
  Angular (`**`), que hoje manda para `/login`.
- **Escolha:** (a), via `financasGuard` (`CanActivateFn`) que devolve `router.createUrlTree(["/home"])` quando
  `financas` não está habilitado (inclusive em falha da chamada).
- **Motivo:** `/home` é a rota padrão existente, não cria tela nova e não revela que Finanças existe — coerente
  com o 404 indistinguível do backend (F0-T03). (b) contradiz "não revela módulo desligado"; (c) mandaria uma
  pessoa autenticada para o login, regressão de UX.

### D13 — Rota lazy em `financas/financas.routes.ts` dentro do `AppShellComponent`
- **Contexto:** ADR-0011 e a skill `organiza-financas-web` pedem rota lazy `financas` filha do shell.
- **Opções:** (a) componente direto em `app.routes.ts`; (b) `loadChildren` para `financas.routes.ts`.
- **Escolha:** (b), com `financas.routes.ts` exportando `FINANCAS_ROUTES` e a casca como componente da rota
  filha vazia.
- **Motivo:** Finanças cresce para várias telas; o `loadChildren` isola o chunk e já cria o ponto de extensão da
  Fase 1 sem tocar em Tarefas. Nenhuma rota existente muda.

### D14 — Seletor no topo da sidebar, oculto pela flag
- **Contexto:** ADR-0011 pede o seletor no topo da barra lateral do web.
- **Opções:** (a) item dentro do menu existente (`.admin-nav`); (b) componente próprio acima do menu; (c) no
  cabeçalho das páginas.
- **Escolha:** (b), componente `shell/modulo-seletor.component` acima de `.admin-nav`, renderizado somente com
  `financas=true`; o menu de Tarefas não ganha, perde ou reordena item.
- **Motivo:** manter o menu de Tarefas intacto (CA-tarefas) e deixar o seletor visualmente separado, como no
  conceito de módulos. (a) misturaria itens de módulos diferentes e quebraria a asserção existente do shell;
  (c) repetiria o seletor em cada tela.

### D15 — Preferência local do último módulo
- **Contexto:** ADR-0011 diz que "o último módulo usado é lembrado por aparelho".
- **Opções:** (a) só gravar a escolha e destacar o módulo atual; (b) gravar e retomar o último módulo ao cair em
  `/home`; (c) sincronizar a preferência no backend.
- **Escolha:** (b), com `localStorage["organiza-modulo-ativo"]` (`tarefas`/`financas`), padrão `tarefas`,
  tolerante a valor inválido ou `localStorage` indisponível, retomada no máximo uma vez por carregamento do shell
  e somente quando a rota de entrada é `/home`. (c) está fora do ADR (preferência por aparelho, não por conta).
- **Motivo:** a preferência só tem efeito prático se o próximo acesso abrir o módulo; restringir a `/home` evita
  sequestrar links diretos para telas de Tarefas e o "uma vez" evita loop ao clicar em Início depois.

### D16 — Casca de Finanças honesta
- **Contexto:** a tarefa pede Finanças "vazio", sem inventar telas.
- **Opções:** (a) página com cartões/métricas fictícias; (b) placeholder com texto explicando que as telas chegam
  na 4.0 e link de volta para Tarefas; (c) nenhuma rota (só o seletor).
- **Escolha:** (b), sem chamada a `/api/financas/**`, sem dado fictício e sem componente de dinheiro (F0-T08).
- **Motivo:** entrega a casca navegável sem mentir sobre funcionalidade e sem criar dívida de UI que seria
  jogada fora na Fase 1. (a) viola "sem placeholder silencioso"/mock em produção; (c) deixaria o seletor apontando
  para uma rota inexistente.

## Correções da revisão da F0-T04-web (2026-11-29)

### D17 — Limpeza do estado de módulos ao sair da área autenticada
- **Contexto:** o `ModulosService` é `providedIn: "root"` e mantinha o estado em memória depois do logout; uma
  nova sessão no mesmo carregamento poderia herdar `financas=true` sem reler o servidor.
- **Opções:** (a) chamar `limpar()` no `AppShellComponent.sair()`; (b) chamar no `ngOnDestroy` do shell; (c)
  observar a navegação para `/login` no serviço; (d) limpar no `authInterceptor`.
- **Escolha:** (b), `AppShellComponent.ngOnDestroy()` chama `modulos.limpar()`. A preferência local
  (`organiza-modulo-ativo`) **não** é apagada, porque é do aparelho, não da sessão.
- **Motivo:** o `ngOnDestroy` cobre o logout pelo botão, o 401 do `authInterceptor` (que navega para `/login` sem
  passar pelo `sair()`) e qualquer saída do shell, sem acoplar o interceptor ao estado de UI. (a) deixaria o 401 de
  fora; (c)/(d) criariam dependência circular entre `HttpInterceptor`, `Router` e serviço de módulos, justamente o
  risco levantado na revisão.

### D18 — Timeout na leitura de módulos
- **Contexto:** sem timeout, uma chamada presa deixaria o `financasGuard` pendurado em `/financas`.
- **Opções:** (a) timeout no guard; (b) timeout no `ModulosService.carregar()` antes do `catchError`.
- **Escolha:** (b), `timeout(5_000)` antes do `catchError`; o erro cai em `financas=false`.
- **Motivo:** vale para todos os consumidores (guard e seletor) de uma vez e mantém a falha fechada em um só
  lugar. O guard não precisa repetir a política. Coberto por `fakeAsync`/`tick`.

### D19 — Finanças na navegação inferior (web ≤980 px)
- **Contexto:** abaixo de 980 px a sidebar do shell de usuário fica off-canvas e sem botão de abertura; Tarefas
  tem a bottom nav, Finanças não teria caminho.
- **Opções:** (a) criar um botão para abrir a sidebar off-canvas; (b) acrescentar "Finanças" à bottom nav quando a
  flag estiver ligada; (c) deixar só a URL.
- **Escolha:** (b), item "Finanças" para `/financas` inserido antes de Perfil, com a bottom nav em 6 colunas
  apenas quando a flag está ligada. Com a flag desligada, os 5 itens e o grid de 5 colunas continuam idênticos.
- **Motivo:** é a menor mudança que dá acesso ao módulo no mobile web sem tocar no layout off-canvas nem no Admin
  (fora de escopo). (a) mexe num comportamento existente de Tarefas; (c) deixaria o módulo inalcançável no celular.

### D20 — Regressão visual, retorno e texto da casca
- **Contexto:** a revisão apontou que a margem do `:host` descia o menu de Tarefas mesmo com a flag desligada, que
  "Voltar para Tarefas" não gravava a preferência e que o texto dizia "nesta conta" (a flag é de servidor).
- **Escolha:** margem movida para `.modulo-seletor` (renderizado só com a flag ligada) e `:host(:empty)` com
  `display:none`; o link de volta grava `tarefas`; o texto passa a dizer "neste ambiente". A verificação de que o
  host vazio tem `display:none`, margem `0px` e altura `0` está no teste do componente.
- **Motivo:** elimina o deslocamento de 14 px em Tarefas, mantém a preferência coerente ao voltar e não promete
  algo por conta quando a flag é global.

## F0-T05-api (2026-11-29) — espaço financeiro: V006, criação automática e exclusão de conta

### D21 — Escopo: só a parte `-api`, sem RLS
- **Contexto:** o roadmap marca `F0-T05` com API ● e Web/Mobile `—`; a tarefa seguinte (F0-T06) é a dona da RLS e
  do `ContextoEspacoRls`.
- **Opções:** (a) entregar API, migration e também as políticas RLS das duas tabelas; (b) entregar API e
  migration sem RLS, deixando a F0-T06 cobrir `espacos`/`espaco_membros` junto das demais tabelas.
- **Escolha:** (b). A migration `V006__financas_base.sql` cria as tabelas, índices e constraints, **sem**
  `ENABLE ROW LEVEL SECURITY`/`CREATE POLICY`. As tabelas financeiras de negócio (Fase 1) e as políticas entram
  nos donos da respectiva tarefa.
- **Motivo:** a RLS precisa do usuário de banco sem `BYPASSRLS`, do `ContextoEspacoRls` transacional e de testes
  de isolamento que a F0-T06 entrega; espalhar metade da política agora deixaria o módulo com RLS inócuo (a
  aplicação ainda é dona das tabelas) e sem teste. Exceção consciente ao "política na mesma migration" da
  ARQUITETURA §3: a decisão do orquestrador separa a tarefa e a F0-T06 tem a migration própria para políticas.
  **Entrada para a F0-T06 (ajustada na revisão, ver D30):** `espacos` não tem `espaco_id` (é a raiz do
  isolamento) e precisa de política de **bootstrap** por `current_setting('app.usuario_id', true)::bigint`
  (dono) para criar/ler o próprio espaço; `espaco_membros` precisa de leitura pelo `usuario_id`. Sem
  `FORCE ROW LEVEL SECURITY` e sem usuário de banco não-dono, a RLS é inócua.

### D22 — Identificação do espaço pessoal: `dono_usuario_id` único
- **Contexto:** ADR-0005 diz que cada usuário recebe **um** espaço pessoal, criado de forma idempotente. O modelo
  (`MODELO-DE-DADOS.md`) lista `dono_usuario_id` sem marca de "pessoal"; a Fase 4 terá espaços compartilhados
  com outros membros.
- **Opções:**
  (a) `UNIQUE (dono_usuario_id)` — "meu espaço é o que eu possuo";
  (b) coluna `pessoal BOOLEAN` + índice único parcial `WHERE pessoal` (só PostgreSQL; o H2 do gate `--backend`
  não suporta índice parcial);
  (c) coluna `tipo` + `UNIQUE (dono_usuario_id, tipo)` (fora do modelo documentado e limita a Fase 4).
- **Escolha:** (a). A chave natural do espaço pessoal é o dono; a unicidade é o que torna a criação idempotente
  no banco (D25) e funciona em H2 e PostgreSQL.
- **Motivo:** é a menor estrutura que atende ao ADR-0005 e ao modelo atual, sem coluna que só a Fase 4 usaria e
  sem DDL que o H2 não entende. Quando existir espaço compartilhado, a migration da Fase 4 troca a unicidade por
  índice parcial (`WHERE pessoal`) — mudança prevista no ADR, sem perda de dados. Registro no
  `MODELO-DE-DADOS.md`.

### D23 — Gatilho da "criação automática": `GET /api/financas/espaco`
- **Contexto:** ADR-0005 manda criar no "primeiro acesso ao módulo"; não existe rota financeira e a "primeira
  rota real" está prevista para a F1-T01.
- **Opções:** (a) criar no cadastro/login (todo usuário, mesmo quem nunca usará Finanças); (b) criar em job;
  (c) `GET /api/financas/espaco` autenticado, sob o guard da flag, que devolve o espaço do usuário e cria no
  primeiro acesso; (d) não criar rota e deixar o serviço só para a F1-T01.
- **Escolha:** (c).
- **Motivo:** é o gatilho exato do ADR ("primeiro acesso ao módulo"), não pesa o login de quem não usa Finanças,
  não depende de job nem de ordem de deploy, nasce protegido pelo interceptor de flag da F0-T03 (404 desligado,
  401 sem sessão) e já dá à F1-T01 o resolutor do espaço ativo. (a) cria dado para quem nunca ligará o módulo
  (e um deploy da API exigiria a V006 antes, mesmo sem Finanças ligada); (d) deixaria a criação automática sem
  gatilho observável e sem teste HTTP. Contrato aditivo e sem consumo pelos clientes até a F1-T01.

### D24 — Idempotência e concorrência: restrição única + transação própria + releitura
- **Contexto:** duas requisições simultâneas do primeiro acesso não podem criar dois espaços.
- **Opções:** (a) `INSERT ... ON CONFLICT DO NOTHING` nativo (PostgreSQL; incerto no H2); (b) lock pessimista na
  linha de `usuarios` (serializa por usuário, mas exige mapear/locar a tabela do núcleo no módulo); (c) leitura,
  inserção em `REQUIRES_NEW` e, em `DataIntegrityViolationException`, releitura do espaço vencedor.
- **Escolha:** (c). `CriacaoEspacoPessoal.criar` é `@Transactional(propagation = REQUIRES_NEW)` e grava
  `espaco` + vínculo `DONO` atomicamente (`saveAndFlush` para o conflito aparecer no insert); a perdedora relê e
  devolve o mesmo espaço. `EspacoPessoalService` não é transacional, para a releitura não herdar a transação
  abortada.
- **Motivo:** a autoridade é do banco (constraint), o comportamento é idêntico em H2 e PostgreSQL 17, não há lock
  global e a corrida esperada não vira 500. Coberto por teste com 6 threads.

### D25 — Exclusão de conta: interface no núcleo e regra "único dono"
- **Contexto:** `ContaService` (núcleo) precisa remover dados financeiros, mas o núcleo não pode importar
  `financas` (teste de arquitetura da F0-T03).
- **Opções:** (a) chamar `financas` direto no `ContaService` (quebra a regra de dependência); (b) FK
  `ON DELETE CASCADE` em `espacos.dono_usuario_id`; (c) interface `ExclusaoContaModulo` no núcleo
  (`config`), implementada por `financas/service/ExclusaoContaFinancas` e injetada como lista no `ContaService`.
- **Escolha:** (c), executada na mesma transação antes de `usuarios.delete`. Regra: espaço cujo dono é o titular
  **e** sem outro vínculo `DONO` → excluído; espaço com outro `DONO` → posse transferida para o `DONO` mais
  antigo; vínculo do titular removido dos demais. `dono_usuario_id` **sem** `ON DELETE CASCADE`.
- **Motivo:** mantém o sentido único de dependência (padrão idêntico ao `ModuloHabilitado` da F0-T03), o contrato
  do endpoint (204/corpos/erros) fica intacto e o comportamento é testável por HTTP. (b) apagaria, na Fase 4, o
  espaço compartilhado de terceiros quando o dono saísse — perda de dado; sem cascade e com o hook explícito, um
  caminho novo que esqueça o tratamento falha alto (FK) em vez de apagar dado alheio.

### D26 — Dados padrão do espaço pessoal
- **Contexto:** o modelo define `nome`, `moeda_padrao`, `fuso` e `dia_inicio_mes`.
- **Opções:** (a) nomear com o nome do titular ("Finanças de Ana"); (b) nome fixo neutro; (c) nome nulo.
- **Escolha:** (b) `"Espaço pessoal"`, `moeda_padrao='BRL'`, `fuso='America/Sao_Paulo'`, `dia_inicio_mes=1`
  (limite 1–28 do modelo), sem UI de configuração nesta tarefa.
- **Motivo:** minimização de dados (LGPD) — não duplicar nome/e-mail em outra tabela; os valores são os padrões
  do `MODELO-DE-DADOS.md`/ADR-0009 e mudam na Fase 1/4, quando houver tela de configuração.

### D27 — Tipos no Java para o `ddl-auto=validate`
- **Contexto:** o gate `--postgres` sobe o Hibernate com `validate`; um `CHAR(3)` comparado a um `String`
  `VARCHAR` (ou `SMALLINT` × `Integer`) reprova a validação mesmo com o DDL correto.
- **Opções:** (a) trocar os tipos da migration (`VARCHAR(3)`/`INTEGER`); (b) `columnDefinition` no mapeamento
  (mesmo padrão de `TEXT` já usado em `Planejamento`/`Tarefa`); (c) `@JdbcTypeCode` do Hibernate.
- **Escolha:** (b) para `moeda_padrao` (`CHAR(3)`) e `dia_inicio_mes` (`SMALLINT`); `@IdClass` para a PK
  composta de `espaco_membros`; `Long` para as FKs (padrão de `Planejamento`, sem `@ManyToOne`).
- **Motivo:** preserva o modelo documentado (`CHAR(3)`/`SMALLINT`) sem segunda anotação não usada no projeto e
  mantém o DDL do H2 (`create`) próximo do PostgreSQL. Sem dependência nova.

## Correções da revisão da F0-T05-api (2026-11-29)

### D28 — Tipos JDBC fixados por `@JdbcTypeCode` + teste de mapeamento (substitui D27)
- **Contexto:** o `columnDefinition` **não** isola a coluna da validação de tipo: o Hibernate continua esperando
  o tipo JDBC do atributo (`VARCHAR`/`INTEGER`) e, contra PostgreSQL 17, compara com `bpchar`/`int2` e falha
  (`Schema-validation: wrong column type`) — a API não sobe. A revisão reprovou o ponto.
- **Opções:** (a) migrar o modelo para `VARCHAR(3)`/`INTEGER`; (b) fixar o tipo JDBC com
  `@JdbcTypeCode(SqlTypes.CHAR)` e `@JdbcTypeCode(SqlTypes.SMALLINT)` (com `Short`), removendo o
  `columnDefinition`; (c) `@JdbcType` customizado.
- **Escolha:** (b), mantendo `MODELO-DE-DADOS.md` (`CHAR(3)`/`SMALLINT`). `EspacoResponse.diaInicioMes`
  continua `int` (`Short#intValue()`). Novo `EspacoMapeamentoTests` (H2, `SessionFactory`/`EntityMappingType`)
  assere os tipos JDBC esperados de `espacos` (`CHAR`, `SMALLINT`, `TIMESTAMP_WITH_TIMEZONE`, `BIGINT`) **e** lê
  `database/migrations/V006__financas_base.sql` para exigir o mesmo DDL — mudança em um dos lados quebra a
  suíte. Verificado por mutação: sem o `@JdbcTypeCode`, o teste falha com `expected 1 but was 12`.
- **Motivo:** é a única opção que preserva o modelo e faz a expectativa do validador bater com `bpchar`/`int2`
  (`Types.CHAR`/`Types.SMALLINT`). O teste roda no `--backend` (sem Docker) e impede a regressão que o ambiente
  atual não consegue detectar.

### D29 — `catch` estreito por constraint/SQLState + retry curto na releitura
- **Contexto:** capturar qualquer `DataIntegrityViolationException` tratava como "corrida" falhas que não são
  (FK de usuário inexistente, CHECK, PK de `espaco_membros`), mascarando dados inconsistentes; e a releitura
  imediata podia não ver o commit da vencedora (H2 intermitente).
- **Opções:** (a) manter o `catch` amplo; (b) classificar por SQLState (23505) e nome da constraint
  (`uk_espacos_dono_usuario`), relançando o resto; (c) só nome da constraint.
- **Escolha:** (b), em `EspacoPessoalService.corridaDeCriacao` (pacote-visível, testado em
  `EspacoPessoalClassificacaoTests`): exige **evidência positiva** — SQLState 23505 **e** nome da constraint ou
  texto da violação de unicidade citando `uk_espacos_dono_usuario`/`dono_usuario_id`. 23505 de constraint
  desconhecida, FK (23503), CHECK (23514), NOT NULL (23502) e PK (`pk_espacos*`) são relançadas (fail closed). A
  releitura faz até 3 tentativas com 10 ms de `LockSupport.parkNanos` entre elas (≤ 20 ms no pior caso, sem
  depender de "H2 intermitente").
- **Motivo:** o fluxo só deve absorver a corrida prevista, com prova de que a violação é a nossa constraint; sem
  evidência, falhar alto é mais seguro do que inventar um "espaço criado". O backoff limitado dá tempo ao commit
  da vencedora sem bloquear a requisição. Testes: unidade da classificação (inclui 23505 desconhecido → `false`);
  conflito real determinístico via `@MockitoSpyBean` (transação `REQUIRES_NEW` grava a vencedora e a criação
  real falha na constraint → devolve o mesmo espaço); violação 23503 relançada sem criar nada; 6 threads.

### D30 — Documentação e índice
- **Contexto:** o README afirmava validação em PostgreSQL 17 que **não** aconteceu (11 testes ignorados por
  Ryuk/Colima) e pulava a V005 na ordem de aplicação; a V006 criava índice redundante em `dono_usuario_id`
  (a `UNIQUE` já indexa).
- **Escolha:** README passa a dizer "validada em H2; PostgreSQL 17 **pendente**, pré-requisito do release";
  ordem de aplicação inclui a V005 (passo 5) e a V006 (passo 6), renumerada; `idx_espacos_dono_usuario`
  removido da V006 (não aplicada em produção).
- **Motivo:** documentação não pode afirmar evidência inexistente; o runbook precisa ser executável na ordem;
  o índice duplicado só custa escrita/espaço.

## Pendências registradas para Fase 4 / F0-T06 (não implementadas na F0-T05)

- **Fase 4 — posse transferida × unicidade (LGPD):** `ExclusaoContaFinancas` transfere a posse para o `DONO`
  mais antigo quando não é o único; se esse novo `DONO` já tiver espaço pessoal, o `UPDATE` viola
  `uk_espacos_dono_usuario` e a exclusão de conta falha (`500`), bloqueando o direito de eliminação. A Fase 4,
  ao trocar a unicidade por índice parcial (`WHERE pessoal`), precisa de teste com os **dois** cenários
  (destinatário sem espaço e destinatário com espaço pessoal próprio) e de decisão para o segundo.
- **Fase 4 — dono inativo:** o `DONO` escolhido para receber a posse pode estar `INATIVO`/bloqueado; filtrar
  por `status = ATIVO` (e cair para o próximo `DONO`) quando a Fase 4 tiver mais de um espaço/membro.
- **F0-T06 — RLS de `espacos`/`espaco_membros`:** `espacos` não tem `espaco_id`, então precisa de política de
  **bootstrap** por `current_setting('app.usuario_id', true)::bigint` (dono) e leitura do próprio espaço; a
  política de leitura de `espaco_membros` usa `usuario_id`; além disso `FORCE ROW LEVEL SECURITY`, usuário de
  banco não-dono (sem `BYPASSRLS`) e teste de isolamento conectando **como o usuário da aplicação** (não como
  owner) — hoje o `SET LOCAL app.espaco_id` sozinho é inócuo se a aplicação for dona das tabelas.
  *(Implementado na F0-T06: ver D31–D38.)*

## F0-T06-api (2026-11-29) — RLS: políticas, `ContextoEspacoRls` e usuário de banco

### D31 — Escopo: V007 nova, V006 intocada
- **Contexto:** a V006 foi publicada como arquivo (ainda não aplicada em produção) e a F0-T05 a deixou sem
  política por decisão explícita (D21). A F0-T06 é a dona da RLS.
- **Opções:** (a) editar a V006 para incluir as políticas; (b) migration `V007__financas_rls.sql` aditiva; (c)
  colocar as políticas no `schema.sql`.
- **Escolha:** (b). A V006 permanece como está; a V007 aplica `ENABLE`/`FORCE`, políticas e `GRANT`s.
- **Motivo:** a V006 já pode ter sido aplicada em algum ambiente de ensaio e migration aplicada não é reescrita
  (`database/migrations/README.md`); uma migration própria mantém o histórico e permite reverter só a RLS, se
  necessário. (c) misturaria Tarefas e Finanças e quebraria o H2.

### D32 — Política de `espacos`: bootstrap por usuário + associação, nunca só pelo contexto
- **Contexto:** `espacos` é a raiz do isolamento e não tem `espaco_id`. A criação automática (D23) precisa
  inserir e ler a própria linha **sem** espaço em contexto; a exclusão de conta precisa alcançar a linha já
  pertencente a outro dono depois da transferência; e um `app.espaco_id` apontando para o espaço de outra pessoa
  **não** pode revelar a linha.
- **Opções:** (a) só `dono_usuario_id = app.usuario_id`; (b) dono **ou** `id = app.espaco_id`; (c) dono **ou**
  `EXISTS` de vínculo do usuário em `espaco_membros`.
- **Escolha:** (c) — `SELECT`/`UPDATE`/`DELETE` por `dono_usuario_id = app.usuario_id` **ou** existência de
  vínculo do usuário; `INSERT` com `WITH CHECK (dono_usuario_id = app.usuario_id)` (bootstrap: ninguém cria
  espaço em nome de outro — o `id` ainda não existe no `INSERT`).
- **Motivo:** (a) não lê o espaço compartilhado do qual a pessoa é membro (Fase 4); (b) deixaria um contexto
  apontando para o espaço de outra pessoa revelar nome/moeda/fuso dele — justamente o cenário que a revisão pediu
  para provar. A subconsulta em `espaco_membros` não cria recursão porque a política dessa tabela só usa
  `espaco_id`/`usuario_id` do contexto (D33).

### D33 — Política de `espaco_membros`: leitura por espaço ou usuário, escrita só no espaço em contexto
- **Contexto:** "meus espaços" (Fase 4) é resolvido por `usuario_id`; o fluxo de exclusão de conta precisa que o
  titular liste os membros do espaço ativo (outros `DONO`/`LEITOR`); a Fase 4 também vai inserir vínculos de
  outras pessoas no espaço compartilhado.
- **Opções:** (a) tudo por `espaco_id`; (b) leitura por `espaco_id` **ou** `usuario_id` e escrita por
  `espaco_id`; (c) leitura por `usuario_id` e escrita por `usuario_id`.
- **Escolha:** (b). `SELECT`/`DELETE` por `espaco_id = app.espaco_id` **ou** `usuario_id = app.usuario_id`;
  `INSERT`/`UPDATE` com `WITH CHECK (espaco_id = app.espaco_id)`.
- **Motivo:** (a) esconderia os vínculos do usuário em espaços de terceiros e o fluxo de exclusão de conta não
  os removeria, além de impedir o titular de ver os outros membros (a regra "único dono" deixaria de funcionar);
  (c) impediria o titular de listar os membros do próprio espaço. A escrita restrita ao espaço em contexto
  mantém a RLS como barreira de *tenant*; papel (`DONO`/`EDITOR`/`LEITOR`) é regra de aplicação. **Limite
  consciente:** o `app.espaco_id` é definido pelo servidor depois de conferir a associação (`EspacoAtual`,
  F1-T01); a RLS não revalida a associação em `espaco_membros` — ela protege contra filtro esquecido, não contra
  contexto forjado por um servidor comprometido (mesmo modelo da ADR-0006). Por isso `espacos` (que não depende
  do contexto para ler) é o que barra a leitura do espaço alheio.

### D34 — `ContextoEspacoRls`: `set_config` parametrizado, no-op no H2, fail closed sem transação
- **Contexto:** a ARQUITETURA pede `SET LOCAL app.espaco_id`. `SET LOCAL` não aceita parâmetro; concatenar o
  valor seria injeção de SQL. Também não há como aplicar RLS no H2 e o H2 é o banco do gate `--backend`.
- **Opções:** (a) `SET LOCAL` com literal concatenado; (b) `select set_config(nome, valor, true)` com bind;
  (c) `set_config` via `JdbcTemplate` (outra conexão, fora da transação — errado).
- **Escolha:** (b), com `DataSourceUtils.getConnection` (devolve a conexão da transação) e
  `TransactionSynchronizationManager.isActualTransactionActive()` antes de qualquer coisa; se
  `DataSourceUtils.isConnectionTransactional` disser que a conexão **não** é a da transação, falha fechado em vez de
  aplicar o `SET` em outra conexão do pool. Detecção do banco por `DatabaseMetaData.getDatabaseProductName()`
  cacheada; fora de PostgreSQL (H2) é no-op. `definirUsuario`/`definirEspaco` com id nulo ou sem transação lançam
  `IllegalStateException` (fail closed).
- **Motivo:** (a) é o único caminho para injeção e o valor nunca é literal; (c) aplicaria o `SET` numa conexão
  arbitrária do pool. O fail closed garante que esquecer o `@Transactional` aparece no teste, não em produção
  como leitura vazia silenciosa. Sem AOP/`spring-boot-starter-aop` (dependência nova proibida): os
  `service`s chamam o componente explicitamente e o teste verifica a chamada.

### D35 — Leitura do espaço pessoal em transação `readOnly`
- **Contexto:** `garantirPessoal` fazia a leitura fora de transação (D24 dizia "não é `@Transactional` de
  propósito"). Sem transação não há onde definir o contexto de RLS: em produção com role não-dono a leitura
  voltaria vazia e criaria um segundo espaço (violando a unicidade) em vez de devolver o existente.
- **Opções:** (a) manter sem transação e ler via `JdbcTemplate` com contexto; (b) `@Transactional(readOnly =
  true)` em `garantirPessoal`, com o `REQUIRES_NEW` da criação como antes; (c) mover a leitura para um
  componente novo.
- **Escolha:** (b). O contexto é definido no início da transação de leitura; a criação continua em
  `REQUIRES_NEW` (a transação que falha na unicidade é só a dela) e a releitura, em `READ COMMITTED`, enxerga o
  commit da vencedora. Javadoc explicando por que a asserção antiga mudou.
- **Motivo:** menor mudança possível e a mesma semântica de corrida provada pelos testes (6 threads e conflito
  determinístico). (c) criaria classe/indireção sem ganho; (a) duplicaria acesso a dados fora do repositório.

### D36 — Dois usuários de banco: `organiza_ai` (existente) como dono/migrador e `organiza_ai_app` como runtime
- **Contexto:** hoje a aplicação conecta como `organiza_ai`, dona das tabelas; dono com `FORCE` fica sujeito às
  políticas e sem `FORCE` as ignora. Criar dois roles novos e transferir a posse seria mais disruptivo.
- **Opções:** (a) criar `organiza_ai_migracoes` e `organiza_ai_app` e transferir a posse de todas as tabelas;
  (b) manter `organiza_ai` como dono/migrador e criar `organiza_ai_app` para a aplicação; (c) só documentar.
- **Escolha:** (b), com o runbook em `docs/DEPLOY-VM-POSTGRESQL.md`: `CREATE ROLE organiza_ai_app LOGIN ...
  NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE`, `GRANT USAGE ON SCHEMA public`, DML em todas as tabelas
  existentes, `USAGE, SELECT` nas sequences e `ALTER DEFAULT PRIVILEGES` para as futuras; `DB_USERNAME=organiza_ai_app`
  no backend. Validação com `SELECT rolname, rolsuper, rolbypassrls ... FROM pg_roles`, `pg_tables.tableowner`,
  `pg_class.relrowsecurity/relforcerowsecurity` e `pg_policies`. Senhas só como `<segredo>`.
- **Motivo:** (a) exigiria `ALTER TABLE ... OWNER TO` em 16 tabelas no meio do deploy, com risco de janela sem
  permissão; (b) é a menor mudança que separa os papéis e mantém o migrador atual, já dono dos objetos.
  (c) não resolveria nada: a RLS continuaria inócua.
- **Ordem de deploy (obrigatória):** roles/`GRANT`s → backend novo com `DB_USERNAME=organiza_ai_app` → V006 (se
  ainda não aplicada) → **V007**. Aplicar a V007 com o backend antigo (dono, sem contexto) faria
  `GET /api/financas/espaco` e a exclusão de conta falharem; a flag continua `false` até a Fase 1.

### D37 — Testes: role de aplicação no Testcontainers, guarda estática no H2
- **Contexto:** o teste existente conecta como o usuário do container, que é superusuário e ignora RLS. Sem
  Docker neste ambiente, é preciso ter também evidência que rode no gate `--backend`.
- **Opções:** (a) um único teste Testcontainers reutilizando `PostgresIntegrationTests`; (b) classe dedicada com
  papel de aplicação criado no `initdb`; (c) só teste estático.
- **Escolha:** (b) `PostgresRlsIsolationTests` (7 cenários: atributos do role, sem contexto, contexto próprio,
  contexto alheio, bootstrap, `INSERT` de espaço alheio e de vínculo alheio) como classe-base abstrata herdada
  por `PostgresIntegrationTests` — assim rodam no gate `--postgres`, que filtra por essa classe — + (c) `RlsMigrationTests` lendo a
  V007 (5 testes) + `ContextoEspacoRlsTests` no H2 (4 testes) + verificação de chamada nos serviços. A V007
  também entra no `initdb` de `PostgresIntegrationTests` (roda como superusuário, provando que a migration não
  quebra o runbook).
- **Motivo:** (a) misturaria dois data sources e a conexão do Spring é superusuária; (b) é o único jeito de
  provar a RLS de verdade. (c) sozinho não prova comportamento. Limitação registrada: sem Docker o
  `--postgres` não roda neste ambiente e os testes Testcontainers são ignorados.
- **Atualização F0-T09 (2026-11-29):** a classe tem hoje **13 `@Test`** (7 da entrega original + 4 das correções da
  F0-T06 + 2 da F0-T07), todos herdados por `PostgresIntegrationTests`, que executa **25 testes** no gate
  (`11` de fluxo + `13` de RLS + o Spring+JPA como `organiza_ai_app`). A contagem "7 cenários" acima é a da
  entrega original e foi corrigida nos documentos que citam o total.

### D38 — Efeito no comportamento atual (H2 e produção)
- **Contexto:** a tarefa mexe em isolamento e no usuário de banco; é preciso deixar explícito o que muda.
- **Escolha:** **H2:** nada muda funcionalmente — `ContextoEspacoRls` é no-op e a V007 não é aplicada (o H2 não
  tem RLS); as rotas e corpos são os mesmos. **Produção:** nenhuma rota, contrato ou status muda; o que muda é
  que a API passa a conectar com `organiza_ai_app` (não dono, sem `BYPASSRLS`) e as duas tabelas financeiras
  passam a ser filtradas por políticas, mas **só** depois de a V007 ser aplicada junto do backend novo.
  Tarefas/Admin não têm RLS: nenhum comportamento delas muda, apenas os `GRANT`s do novo role.
- **Motivo:** cumprir o "nenhum contrato alterado" e não deixar dúvida sobre a janela de deploy; qualquer leitura
  de `espacos`/`espaco_membros` fora do contexto passa a devolver vazio em produção (fail closed), o que é o
  objetivo — e é por isso que os únicos fluxos existentes foram adaptados.

## Pendências registradas para o release (F0-T06)

- **`--postgres` não validado no ambiente:** o Ryuk/Colima continua impedindo o Testcontainers; os testes de RLS
  (`PostgresRlsIsolationTests`, 7) e os de `PostgresIntegrationTests` (agora com a V007 no `initdb`) **não foram
  executados aqui**. É a única evidência de que as políticas e o `FORCE` funcionam em PostgreSQL 17 — rodar no
  CI/na máquina com Docker antes do PR da fase.
- **Janela de deploy:** a V007 exige o backend com `ContextoEspacoRls` e `DB_USERNAME=organiza_ai_app` no ar. Sem
  isso, `FORCE` + dono/sem contexto quebra `GET /api/financas/espaco` e a exclusão de conta (FK). Ordem no
  `docs/DEPLOY-VM-POSTGRESQL.md`; smoke test obrigatório antes de encerrar a janela.
- **`espacos`/`espaco_membros` sem política por papel:** a RLS é de *tenant*, não de RBAC. `EDITOR`/`LEITOR`
  (Fase 4) precisam de regra no serviço e, se necessário, política própria na tabela do recurso.
- **Tabelas financeiras da Fase 1:** cada uma precisa de `espaco_id`, índice, política por `app.espaco_id`,
  `ENABLE`/`FORCE` e `GRANT` na própria migration; `auditoria_financeira` só `INSERT`/`SELECT` (F0-T07).
- **Append-only por privilégio:** hoje o `GRANT` é DML uniforme nas tabelas; quando `auditoria_financeira` nascer,
  separar os privilégios (sem `UPDATE`/`DELETE`) e considerar `ALTER DEFAULT PRIVILEGES` por tabela.
- **`ALTER DEFAULT PRIVILEGES`:** o runbook cobre as tabelas futuras do owner/migrador; se a Fase 1 criar tabelas
  com outro owner, repetir o passo.

## Correções da auditoria de segurança e da revisão da F0-T06-api (2026-11-29)

### D39 — A2: vínculo amarrado ao usuário e associação conferida antes do contexto
- **Contexto:** o achado alto A2 apontou que `espaco_membros_insercao` só exigia `espaco_id = app.espaco_id`.
  Com um `app.espaco_id` errado (bug futuro), um `INSERT` de vínculo para si mesmo transformaria o usuário em
  `DONO` de espaço alheio — escalada persistente. O auditor pediu `usuario_id = app.usuario_id` no `WITH CHECK` e
  defesa em profundidade no `ContextoEspacoRls`.
- **Opções:** (a) só o `usuario_id` na política; (b) `usuario_id` + verificação de dono do espaço via subconsulta
  na política; (c) (b) + guard de associação no componente.
- **Escolha:** (b) e (c). `espaco_membros_insercao/alteracao` passam a exigir `espaco_id = app.espaco_id` **e**
  `usuario_id = app.usuario_id` **e** `EXISTS` de `espacos` com `dono_usuario_id = app.usuario_id`.
  `ContextoEspacoRls.definirEspaco` exige `definirUsuario` na mesma transação e confirma a associação com um
  `SELECT` na conexão da transação (dono ou membro); sem linha, falha fechado.
- **Motivo:** o guard sozinho não protege um caminho que esqueça o componente; a política sozinha não impede o
  contexto forjado. Juntos, o banco recusa o vínculo em espaço alheio **e** a aplicação nunca abre o contexto.
  Para a subconsulta não gerar recursão, `espacos` deixou de consultar `espaco_membros` (leitura só do dono). O
  teste exigido (`app.espaco_id` alheio + `INSERT` para si → `42501`) passa a ser verdadeiro no banco.
- **Efeito colateral aceito:** membro (não dono) de um espaço compartilhado ainda não consegue ler a linha de
  `espacos` nem abrir contexto de PG — Fase 4 (hoje só existe espaço pessoal; o guard funciona no H2 e é
  ampliado junto da política de compartilhamento).

### D40 — A1(a): `DB_USERNAME` obrigatório, sem default
- **Contexto:** o achado alto A1 começou pela configuração: com `${DB_USERNAME:postgres}`, esquecer a variável
  derrubava a aplicação no superusuário e a RLS virava decoração sem sinal.
- **Opções:** (a) manter o default; (b) `${DB_USERNAME}` sem default, falhando o startup; (c) validar só no
  startup.
- **Escolha:** (b). Perfil `local` (H2) sobrescreve `spring.datasource.username`; o perfil `postgres-it` recebe o
  DataSource do `@ServiceConnection` (container) e o Spring Boot tolera o placeholder não resolvido em
  `application.properties`. O teste estático (`ConfiguracaoRlsTests`) reprova se o default voltar.
- **Motivo:** erro de configuração num kill switch de isolamento precisa ser barulhento; (c) deixaria o valor
  errado passar até a primeira consulta.

### D41 — A1(b): verificação de startup do usuário restrito
- **Contexto:** mesmo com a variável certa, um deploy pode apontar para um usuário dono/superusuário.
- **Opções:** (a) só documentar; (b) `ApplicationRunner` com consulta ao catálogo; (c) job externo.
- **Escolha:** (b), `VerificacaoUsuarioRls`, controlado por `app.rls.exigir-usuario-restrito` (padrão `true`;
  `false` em `application-postgres-it.properties`, porque o container de teste é superusuário de propósito).
  Falha quando `current_user` é superusuário, tem `rolbypassrls` ou é dono de `espacos`/`espaco_membros`.
- **Motivo:** o erro aparece no deploy, não no primeiro vazamento; a mensagem cita o usuário e o guia, sem senha.
  Teste H2 garante que é no-op fora do PostgreSQL; o teste Spring+JPA (D45) prova que passa com
  `organiza_ai_app`.

### D42 — M1/M3: membro não apaga nem assume o espaço; transferência marcada
- **Contexto:** a revisão apontou que `espacos_exclusao`/`espacos_alteracao` incluíam "membro", então um membro
  poderia apagar o espaço ou tomar a posse. A transferência da exclusão de conta também dependia do vínculo do
  titular existir, o que podia bloquear o direito de eliminação.
- **Escolha:** `espacos_exclusao` só dono; `espacos_alteracao` `USING` só dono e `WITH CHECK` com
  `dono_usuario_id = app.usuario_id OR id = app.transferencia_posse`. `ContextoEspacoRls.definirTransferenciaDePosse`
  define a variável e é chamado **somente** pela `ExclusaoContaFinancas`, antes do `UPDATE`.
- **Motivo:** RBAC dentro do tenant passa a existir na camada de banco sem abrir mão do fluxo de exclusão de
  conta (que continua possível mesmo se o vínculo do titular tiver se perdido). Testes em PostgreSQL cobrem
  membro apagando/alterando (0 linhas) e a troca de dono com/sem a marca (`42501`).

### D43 — M2/M5: privilégios ainda menores
- **Contexto:** nenhum fluxo usava `UPDATE` em `espaco_membros`, e o default de `ALTER DEFAULT PRIVILEGES`
  concedia escrita ampla a tabelas futuras.
- **Escolha:** `espaco_membros` recebe só `SELECT, INSERT, DELETE`; `ALTER DEFAULT PRIVILEGES` passa a
  `SELECT, INSERT`; `UPDATE`/`DELETE` são explícitos na migration de cada tabela; `auditoria_financeira` (F0-T07)
  nascerá com `REVOKE UPDATE, DELETE` se preciso. Runbook e `RlsMigrationTests` cobrem.
- **Motivo:** princípio do menor privilégio e append-only por privilégio quando a tabela existir; a política de
  UPDATE fica pronta para a Fase 4, que concederá o privilégio junto da regra de papel.

### D44 — Backup e consultas manuais sob `FORCE`
- **Contexto:** o runbook de backup usava `DB_USERNAME` da aplicação; com `FORCE` e usuário sem `BYPASSRLS`, o
  `pg_dump` sairia filtrado (ou falharia), e consultas manuais como dono também são filtradas.
- **Escolha:** role dedicada `organiza_ai_backup` (`LOGIN BYPASSRLS`, só `SELECT`) ou `runuser -u postgres`;
  script lê `BACKUP_DB_USER/BACKUP_DB_PASSWORD`; nota no §5.2 do guia de deploy e no README de restauração
  (roles/`GRANT`s não vão no dump).
- **Motivo:** backup quebrado é perda de dado; a exceção de `BYPASSRLS` fica restrita a uma role de leitura.

### D45 — Prova Spring+JPA com a role de aplicação (no gate que roda no CI)
- **Contexto:** o requisito pede um `@SpringBootTest` conectado como `organiza_ai_app`, mas o gate `--postgres`
  executa **somente** `-Dtest=PostgresIntegrationTests`; uma classe separada nunca rodaria no CI.
- **Opções:** (a) classe nova (não roda no CI); (b) teste dentro de `PostgresIntegrationTests` subindo um segundo
  contexto Spring com as credenciais do role via argumentos de linha de comando.
- **Escolha:** (b). O método sobe `SpringApplicationBuilder(OrganizaAiBackendApplication.class)` com
  `spring.datasource.url/username/password` e `app.rls.exigir-usuario-restrito=true`, afirma
  `current_user = organiza_ai_app`, faz cadastro/login, `GET /api/financas/espaco` → 200 e
  `DELETE /api/usuarios/conta` → 204. O `initdb` de teste ganhou `08-privilegios-teste.sql` (mesmo conjunto do
  §2.1) e continua sem Docker neste ambiente — o teste é ignorado junto da classe no CI.
- **Motivo:** é a única forma de a evidência Spring+JPA+RLS rodar no gate existente sem alterar `scripts/`
  (proibido). Também prova a verificação de startup com um usuário restrito.

### D46 — Fase 4: índice parcial antes de habilitar `DONO` adicional
- **Contexto:** `uk_espacos_dono_usuario` (UNIQUE em `dono_usuario_id`) é o que identifica o espaço pessoal. Ao
  transferir a posse para um `DONO` que já tem espaço próprio (Fase 4), o `UPDATE` viola a unicidade e a exclusão
  de conta falha. O M1 (flush imediato da transferência) resolve a ordem da marca; a colisão de unicidade é outra.
- **Escolha:** registrar que a Fase 4 **troca a unicidade por índice parcial** (`WHERE pessoal`) na migration de
  compartilhamento, **antes** de permitir mais de um `DONO`/espaço por usuário, com teste dos dois cenários
  (destinatário sem espaço e com espaço pessoal).
- **Motivo:** sem o índice, habilitar `DONO` adicional cria uma falha de LGPD (direito de eliminação) já prevista
  na revisão da F0-T05. Nada a fazer na F0-T06: hoje o único espaço é o pessoal.

### D47 — Ajustes finais da re-revisão/re-auditoria (sem achado bloqueante/alto)
- **Contexto:** a re-revisão pediu sete ajustes pontuais, nenhum mudando o desenho.
- **Escolhas:**
  (a) **M1:** o `UPDATE` de transferência usa `saveAndFlush` (a marca `app.transferencia_posse` vale para um espaço
  só); o H2 prova o flush imediato e a ordem (`InOrder` + spy do repositório) e o PG prova que a marca de outro
  espaço é recusada — o cenário "dois espaços no laço" só existe na Fase 4 (`uk_espacos_dono_usuario`).
  (b) **B3:** `verify(definirTransferenciaDePosse)` no teste de espaço compartilhado.
  (c) **Backup:** `ALTER DEFAULT PRIVILEGES` de `SELECT` (tabelas e sequences) para `organiza_ai_backup` e smoke
  test do dump com `pg_restore -l | grep espacos`.
  (d) **Runbooks:** `DEPLOY-VM-INSTALLATION`, `PRODUCTION-DEPLOYMENT` e `ADMIN-DEPLOYMENT` usam
  `DB_USERNAME=organiza_ai_app`, com remissão ao guia; `ConfiguracaoRlsTests` passa a lê-los.
  (e) **Janela:** V006 **antes** do backend novo (com `ddl-auto=validate` ele não sobe sem as tabelas).
  (f) **B1:** a verificação de dono filtra `relnamespace = 'public'` e documenta que tabelas inexistentes não
  são cobertas.
  (g) **Comentários:** a política de UPDATE de `espaco_membros` será reescrita na Fase 4 (não está pronta), o
  javadoc de `definirEspaco` fala só em dono e migration/DML como dono sob `FORCE` afeta 0 linhas em silêncio.
- **Motivo:** fechar os pontos de operação/documentação sem ampliar o escopo da tarefa.

## F0-T07-api (2026-11-29) — base financeira: `Dinheiro`, auditoria e idempotência

### D48 — Escopo: domínio + infraestrutura; a trilha nasce sem escritor
- **Contexto:** o roadmap marca `F0-T07` com API ● e Web/Mobile `—` e cita `Dinheiro`, arredondamento,
  subclasses de `ErroDominio`, `auditoria_financeira`, `Idempotency-Key` e `@Version`. Não existe rota de
  criação financeira ainda (F1-T01).
- **Opções:** (a) entregar também um `AuditoriaFinanceiraService` e uma entidade de lançamento "de exemplo";
  (b) entregar só domínio, migration e idempotência, provando o comportamento com uma rota de teste.
- **Escolha:** (b). A `V008` cria `auditoria_financeira` e `chaves_idempotencia`; `IdempotenciaFinanceira` é
  entregue pronta para a F1-T01 e provada por `FinancasIdempotenciaTesteController` (só `src/test`); a escrita da
  trilha (`AuditoriaFinanceiraService.registrar`, ADR-0008) entra junto do primeiro serviço de lançamento
  (F1-T01), porque depende do formato do "antes/depois" de cada entidade.
- **Motivo:** criar entidade/tabela de lançamento agora seria especulativo (e violaria a instrução de não inventar
  entidade de negócio); a trilha só é útil junto de quem escreve nela, mas a tabela precisa nascer com RLS e
  privilégios na própria migration (ADR-0006). A rota de teste é o mesmo padrão já usado em `FinancasTesteController`
  (F0-T03).

### D49 — `Moeda` como enum e `Dinheiro` em centavos; `BigDecimal` só onde inevitável
- **Contexto:** ADR-0003 exige `long` de centavos + moeda e proíbe `double`/`float`; ADR-0009 exige um único
  ponto de arredondamento. Multi-moeda é da Fase 4.
- **Opções:** (a) `Moeda` como classe aberta validando qualquer código ISO; (b) enum só com `BRL`; (c) enum com
  `BRL` (padrão) e mais alguns códigos.
- **Escolha:** (c) `BRL`, `USD` e `EUR`; `Moeda.padrao()` = `BRL`. `Dinheiro` é `final`, imutável, com
  `somar`/`subtrair`/`multiplicar`/`dividirEmParcelas`/`ratear`/`arredondar`/`formatar`/`compareTo`/`equals`.
  `BigDecimal` aparece só em `arredondar` (HALF_UP num único ponto) e na formatação; no rateio, o produto
  intermediário usa `BigInteger` e o resultado é validado em `long`.
- **Motivo:** (a) aceitaria qualquer string como moeda e permitiria valor numa moeda que o produto não sabe
  formatar/arredondar; (b) impediria testar moeda incompatível (o erro existe justamente para isso) e trataria
  `valor sempre com moeda` como decorativo. (c) mantém `BRL` como padrão e deixa multi-moeda (cotação por
  lançamento) como decisão explícita da Fase 4. A formatação parte de `BigDecimal` (`BigDecimal.valueOf(centavos, 2)`),
  nunca de `double`, e normaliza o espaço não separável para a saída ser estável entre JDKs.

### D50 — Parcelamento e rateio sem arredondamento
- **Contexto:** ADR-0009 fixa sobra na 1ª parcela e rateio por maior resto; a ADR-0009 pede teste de propriedades
  de que a soma das partes == total.
- **Opções:** (a) calcular a parte com `BigDecimal` e arredondar cada uma; (b) divisão inteira + distribuição da
  sobra (parcelas) e produto em `BigInteger` com resto ordenado (rateio).
- **Escolha:** (b). Parcelas: `base = total / n`, `sobra = total % n`, 1ª = `base + sobra`. Rateio: para cada peso,
  `parte = floor(total * peso / somaPesos)` e o resto; distribui 1 centavo por vez aos maiores restos (empate pela
  ordem), até a soma fechar. Total negativo, quantidade zero e pesos inválidos falham com erro de domínio.
- **Motivo:** (a) introduziria um segundo ponto de arredondamento e poderia perder/sobrar centavos; (b) é exato,
  determinístico e preserva o total por construção. `BigInteger` evita estouro no produto intermediário sem
  recorrer a ponto flutuante; o resultado continua em `long` (com `longValueExact`). Não existe `dividir(long)`
  separado: a única divisão monetária legítima hoje é em parcelas/rateio, e uma divisão truncada seria perda
  silenciosa de centavos.

### D51 — Códigos e status das subclasses de `ErroDominio`
- **Contexto:** ADR-0007 e `ErroDominio` exigem código UPPER_SNAKE e status 4xx; RN-101 fixa 422 para a chave
  reutilizada.
- **Decisão:** `MOEDA_INVALIDA` 400, `MOEDA_INCOMPATIVEL` 422, `VALOR_INVALIDO` 400, `DIVISAO_POR_ZERO` 400,
  `ESTOURO_ARITMETICO` 422, `CHAVE_IDEMPOTENCIA_INVALIDA` 400, `CHAVE_IDEMPOTENCIA_REUTILIZADA` 422. Nenhuma
  alteração no `ErroDominio` existente.
- **Motivo:** 400 para entrada malformada (header, quantidade, moeda desconhecida) e 422 para valor bem formado
  mas impossível/regra de negócio (moedas diferentes, chave reutilizada, estouro). O handler do módulo já converte
  para Problem Details com `message`, `code` e `errors`; status 5xx por engano continua falhando fechado em 500.

### D52 — V008: JSONB, RLS `FORCE` e trilha append-only por privilégio
- **Contexto:** `MODELO-DE-DADOS.md` define as colunas; ADR-0008 exige trilha append-only; ADR-0006 exige RLS na
  mesma migration; a F0-T06 deixou pendente "sem UPDATE/DELETE em `auditoria_financeira`".
- **Decisão:** `auditoria_financeira` com `antes`/`depois JSONB`, `ator_usuario_id` FK `ON DELETE SET NULL`,
  `espaco_id` FK `ON DELETE CASCADE`, CHECK da `operacao` e dois índices por `espaco_id`; `chaves_idempotencia`
  com PK `(espaco_id, chave)`, `hash_requisicao CHAR(64)`, `resposta JSONB NOT NULL` e índice
  `(espaco_id, criado_em)`.
  `ENABLE`/`FORCE` nas duas e políticas por `app.espaco_id`; a inserção da trilha exige
  `ator_usuario_id = app.usuario_id` (operação de sistema/job da Fase 2 terá política própria). `GRANT` ao role da
  aplicação: trilha `SELECT, INSERT` + `REVOKE UPDATE, DELETE, TRUNCATE`;
  chaves `SELECT, INSERT, DELETE` (expurgo; sem UPDATE porque a linha nasce completa) + `REVOKE TRUNCATE`.
  `organiza_ai_backup` recebe `SELECT` explícito se existir.
- **Motivo:** append-only precisa ser garantido pelo banco, não por convenção; `TRUNCATE` **não passa pela RLS** e
  apagaria a trilha de todos os espaços (ou as chaves), por isso o `REVOKE` explícito. As chaves não precisam de
  UPDATE porque a resposta é gravada no mesmo `INSERT` (D53), e `NOT NULL` transforma "linha nasce com resposta"
  em invariante do schema. O `ON DELETE CASCADE` é coerente com a exclusão de conta (o espaço pessoal sai inteiro)
  e a FK do ator com `SET NULL` preserva a trilha em espaço compartilhado da Fase 4.

### D53 — Idempotência como serviço, em duas transações e sem filtro
- **Contexto:** ARQUITETURA desenha a idempotência dentro do `@Transactional` do service, mas no PostgreSQL uma
  violação de chave primária **aborta a transação**: a requisição perdedora não consegue reler a vencedora na
  mesma transação. Um filtro servlet precisaria bufferizar/re-serializar a resposta e não teria o `espaco_id`
  resolvido antes do controller.
- **Opções:** (a) filtro/aspecto em volta do controller; (b) serviço chamado pelo controller, `INSERT` primeiro e
  `SELECT ... FOR UPDATE`; (c) serviço chamado pelo controller: leitura em transação própria, efeito + `INSERT`
  da chave com a resposta em `REQUIRES_NEW`, e releitura em transação nova se a chave já existir.
- **Escolha:** (c). `IdempotenciaFinanceira.executar(usuarioId, espacoId, chave, requisicao, status, criacao)`:
  valida o header → hash canônico → `buscar` (somente leitura) → se existe, replay/conflito → senão
  `TransacoesIdempotencia.executar` (`REQUIRES_NEW`) roda o efeito e grava a linha com o envelope → se a chave
  primária colidir, `DuplicateKeyException` desfaz a transação perdedora (inclusive o efeito) e a releitura
  devolve a vencedora.
- **Motivo:** (a) mistura infraestrutura de resposta com o modelo e atrasa a resolução do espaço; (b) sem
  `ON CONFLICT` portátil (H2) e com o problema do aborto na releitura. (c) garante exatamente um efeito, não deixa
  linha "sem resposta", funciona igual em H2 e PostgreSQL e dá à F1-T01 um único ponto de chamada. Efeito
  colateral aceito: duas requisições simultâneas podem executar o efeito em paralelo e uma é desfeita — o rollback
  é o que garante o "uma vez" (testado com 6 threads).

### D54 — Hash canônico (operação + corpo) e envelope da resposta em `resposta JSONB`
- **Contexto:** RN-100/101 falam de "mesma chave + conteúdo diferente"; o modelo tem `resposta JSONB` e não tem
  coluna de status HTTP. Uma chave reutilizada em outra rota com o mesmo corpo não pode devolver a resposta da
  primeira (correção da revisão, D58).
- **Opções:** (a) hash do corpo cru; (b) hash de `operação + JSON canônico`; envelope `{status, corpo}` em
  `resposta`; (c) coluna nova de status.
- **Escolha:** (b). A operação (ex.: `lancamentos.criar`) vem primeiro, seguida do corpo convertido para
  `Map`/`List`/escalares e serializado com campos de objeto em ordem alfabética, sem espaços, arrays na ordem
  original, números sem escala supérflua e decimais em `BigDecimal` (`USE_BIG_DECIMAL_FOR_FLOATS`); SHA-256 em
  hexadecimal (64 caracteres, igual ao `CHAR(64)`). A resposta é gravada como
  `{"status":<int>,"corpo":<json|null>}`.
- **Motivo:** (a) faria o mesmo formulário falhar só porque o cliente mudou a ordem das chaves (o binding do
  Spring já perde a ordem) e permitiria replay silencioso entre rotas; (c) altera o modelo documentado sem
  necessidade. O envelope mantém o replay com o status original (200/201/204) sem coluna extra e não guarda dado
  pessoal além do corpo já devolvido ao cliente.

### D55 — H2: espelho de tabela e `DialetoBanco` só para o cast de JSON
- **Contexto:** o gate `--backend` roda em H2, que não tem `JSONB`, RLS nem `GRANT` de role. A V008 não pode ser
  aplicada no H2; o comportamento da idempotência precisa ser testado no gate rápido.
- **Opções:** (a) mapear as tabelas como entidades e deixar o Hibernate criá-las; (b) aplicar a V008 no H2 com
  condicionais; (c) espelho `src/test/resources/financas/v008-h2.sql` + guarda de paridade de colunas, com o cast
  `jsonb`/`json` escolhido por `DialetoBanco`.
- **Escolha:** (c). O espelho só existe em `src/test` (aplicado por `@Sql`), as colunas são conferidas contra a
  migration e `resposta` é textual no H2 — `CAST(texto AS JSON)` no H2 trata o conteúdo como *string* JSON e
  quebraria o envelope (foi o erro real da primeira rodada). `DialetoBanco` cacheia a detecção do banco e é usado
  só para esse cast.
- **Motivo:** (a) exigiria mapear `JSONB` sem um tipo/formatador confiável no Hibernate 7 e criaria entidade para
  tabela que a aplicação só acessa por JDBC; (b) `DO $$`/RLS/JSONB não têm equivalente no H2, e a migration
  deixaria de ser fiel ao PostgreSQL. O espelho é pequeno e a comparação de colunas impede divergência silenciosa;
  a migration real roda no `PostgresIntegrationTests`.

### D56 — `@Version` documentado, sem entidade especulativa
- **Contexto:** RN-103 pede `@Version` nas entidades editáveis; não há entidade financeira ainda, e a instrução da
  tarefa proíbe inventar tabela/entidade de teste em `src/main`.
- **Decisão:** registrar a regra em `ARQUITETURA.md` §3 e na spec — toda entidade financeira editável nasce com
  `versao INTEGER NOT NULL DEFAULT 0` e `@Version`; a segunda gravação concorrente recebe
  `CONFLITO_CONCORRENCIA` (409) e recarrega. Nenhuma entidade/tabela nova; a prova do mecanismo continua no núcleo
  (`planejamentos.versao`, V005, com teste de 409) até a primeira entidade financeira (F1-T01).
- **Motivo:** cumprir a regra sem criar a tabela de lançamento antes da hora; o `@Version` só tem efeito quando
  existe entidade, e a concorrência real precisa ser testada no serviço que a possui.

### D57 — `Idempotency-Key` no CORS
- **Contexto:** a F0-T03 registrou a pendência: `CorsConfig` permitia `Content-Type`, `Authorization` e
  `X-Correlation-Id`, mas não o header da criação financeira.
- **Opções:** (a) deixar para a F1-T01; (b) incluir agora.
- **Escolha:** (b) `Idempotency-Key` na lista de headers permitidos, com o teste de preflight estendido.
- **Motivo:** é a tarefa dona da idempotência e a mudança é uma linha no allowlist; deixar para a F1 aumentaria o
  risco de a primeira escrita falhar no navegador por preflight. Não abre header além do já previsto (RN-100).

### D58 — Correções da revisão da F0-T07 (sem achado bloqueante/alto)
- **Contexto:** a revisão aprovou com ressalvas; o ponto médio é o escopo do hash (mesma chave/corpo em rotas
  diferentes). Os demais são ajustes de robustez/schema.
- **Escolhas:**
  (a) **Operação no hash:** `IdempotenciaFinanceira.executar` passa a receber a operação (ex.:
  `"lancamentos.criar"`) e o hash é `SHA-256(operacao + "\n" + canonico(corpo))`; a rota de teste aceita
  `?operacao=` e `?falha=unique`. A mesma chave em outra operação com o mesmo corpo é **422**
  `CHAVE_IDEMPOTENCIA_REUTILIZADA` (não replay; a segunda operação não roda). Conclusão das duas exigiria a
  operação na PK de `chaves_idempotencia`, o que contraria a RN-100 ("chave única por espaço") e a restrição de
  não mudar o desenho da tabela; operações diferentes usam chaves diferentes e o teste cobre as duas execuções.
  (b) **Startup:** `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS` é a lista única (`espacos`, `espaco_membros`,
  `auditoria_financeira`, `chaves_idempotencia`), usada no SQL (schema `public`) e pelo teste de isolamento.
  (c) **Schema:** `resposta JSONB NOT NULL` (V008 e espelho H2), `REVOKE TRUNCATE` também em
  `chaves_idempotencia`; `INSERT`s de teste passam a informar a resposta.
  (d) **Corrida:** só o `INSERT` da chave traduz `DuplicateKeyException` em `CorridaIdempotenciaException`;
  `IdempotenciaFinanceira` captura apenas essa. Unicidade de outra entidade vinda do `Supplier` propaga (409 do
  `ErrosApi`), coberta por teste com violação de `uk_espacos_dono_usuario` dentro do efeito.
  (e) **Parcelamento:** capacidade inicial `Math.min(quantidade, 1024)`; o teto de parcelas continua regra de borda
  (F1) e o javadoc registra isso.
  (f) **Hash de decimais:** `USE_BIG_DECIMAL_FOR_FLOATS` no `JsonMapper` do `JsonFinanceiro`, com teste
  `12345678901234567.88 ≠ …89` (um `double` os igualaria).
  (g) **Propriedades:** a soma do helper usa `Math.addExact`, peso zero é afirmado como zero e há dois casos
  determinísticos perto de `Long.MAX_VALUE` (parcelamento 3x e rateio `[1,1,1]`/`[1,2]`), válidos pelas regras.
- **Motivo:** elimina o replay silencioso entre rotas, fecha a invariante "linha nasce com resposta" no schema,
  impede que uma unicidade de negócio seja confundida com corrida de chave e cobre os limites aritméticos sem
  criar regra de produto nova.

## Pendências registradas para a Fase 0/release (F0-T07)

- **`--postgres` não validado no ambiente:** Ryuk/Colima seguem bloqueando o Testcontainers; o gate executa
  **25 testes** de `PostgresIntegrationTests` (11 de fluxo + 13 de RLS herdados + o Spring+JPA como
  `organiza_ai_app`) e todos ficam `Skipped`. É a única evidência de RLS/`FORCE`/`23505`/`42501`/`jsonb` da V008;
  rodar no CI/na máquina com Docker antes do PR da fase.
- **Corrida da idempotência ponta a ponta em PostgreSQL:** o teste de 6 threads com a mesma chave roda no H2; o
  bloqueio na PK real e a releitura da vencedora depois do aborto da transação só são observáveis em PostgreSQL.
  Rodar junto do gate `--postgres` no CI (F1-T01 pode repetir com o primeiro endpoint real).
- **Escopo da chave por operação:** a chave continua única por espaço (RN-100) e a operação entra no hash; reusar
  a mesma chave em outra operação é 422. Se o produto quiser a mesma chave em operações diferentes, é preciso
  mudar a PK (`espaco_id, chave, operacao`) com ADR/RN — fora da F0-T07 (D58).
- **`auditoria_financeira` sem escritor:** `AuditoriaFinanceiraService.registrar(...)` e o histórico visível ao
  usuário entram na F1-T01, junto do primeiro serviço que cria/altera lançamento (ADR-0008). Retenção na F3-T07.
- **Expurgo das chaves (RN-100):** a linha de `chaves_idempotencia` é única por espaço e guardada por 24 h no
  mínimo; o `DELETE` por `(espaco_id, criado_em)` não foi agendado (F1/F2, junto da primeira criação real).
- **Moeda por espaço:** `espacos.moeda_padrao` continua só `BRL`; nenhum código valida ainda que a moeda do
  lançamento é a do espaço (F1-T01) e multi-moeda com cotação é da Fase 4.
- **Rateio de valores fracionários:** `ratear` cobre pesos inteiros (rateio por proporção, ADR-0009); juros/descontos
  proporcionais que precisem de `BigDecimal` devem usar `Dinheiro.arredondar` no resultado final (Fase 1/2).
- **Replay só de status + corpo:** o envelope guarda `{"status","corpo"}`; quando a primeira criação real
  devolver headers próprios (ex.: `Location`), eles precisam entrar no envelope para o replay ser idêntico
  (F1-T01).
- **Limite de parcelas:** o domínio não impõe teto arbitrário de parcelas (a ADR-0009 não define um); o número
  máximo é regra de produto validada na borda (DTO) na F1-T01, para não criar `ArrayList` gigante a partir de
  entrada do cliente.

## F0-T08-web (2026-11-29) — dinheiro, data e Problem Details nos clientes

### D59 — Escopo: só a parte `-web`, mobile fica pendente
- **Contexto:** o roadmap marca `F0-T08` com Web ● e Mobile ● e a tarefa é feita em sub-tarefas por repositório.
  O app vive em `organiza-ai` e não pode ser alterado daqui.
- **Opções:** (a) entregar só o web e registrar o comportamento esperado na spec; (b) adiar até o mobile;
  (c) tentar compartilhar código entre os repositórios.
- **Escolha:** (a). A spec cobre os dois clientes; a tarefa fica 🟨 até a `F0-T08-mobile`.
- **Motivo:** mesma regra da F0-T04; adiar bloquearia a Fase 1 sem ganho e compartilhar código entre repositórios
  introduziria infraestrutura nova (proibida no modo autônomo).

### D60 — Onde ficam as funções puras: `financas/dominio/` e `financas/components/`
- **Contexto:** a ARQUITETURA §4 lista `pages`, `components`, `services` e `models` no web. Dinheiro/data não são
  página, serviço HTTP nem tipo de DTO; o backend e o mobile usam `dominio`/`domain` para a lógica pura.
- **Opções:** (a) `services/` junto de `productivity.ts`; (b) `financas/models/`; (c) `financas/dominio/` novo,
  com os componentes em `financas/components/` (já previsto na ARQUITETURA).
- **Escolha:** (c), com `ARQUITETURA.md` §4 atualizado.
- **Motivo:** mantém a lógica no módulo Finanças e espelha o vocabulário do backend (`financas.dominio`) e do app
  (`src/domain/financas`), sem misturar com o núcleo de Tarefas. (a) colocaria regra financeira fora do módulo;
  (b) usaria `models` para comportamento, quando a própria ARQUITETURA reserva a pasta para tipos que espelham
  DTOs.

### D61 — Formatação exata: inteiros + `Intl` só para símbolo e agrupamento
- **Contexto:** `Intl.NumberFormat(..., {style:"currency"})` recebe um `number` em unidades maiores; usar
  `centavos / 100` perde precisão em valores grandes (e a ADR-0003 proíbe depender de ponto flutuante).
- **Opções:** (a) `Intl` sobre `centavos / 100`; (b) montar o texto com `Math.trunc`/`% 100` e usar `Intl` só no
  símbolo e no agrupamento do inteiro; (c) formatar tudo à mão (sem `Intl`).
- **Escolha:** (b). `formatarCentavos` exige inteiro **seguro** e moeda ISO de 3 letras; sinal aplicado ao texto;
  separador decimal obtido do próprio `Intl`; espaço ASCII entre símbolo e número (igual a `Dinheiro.formatar` do
  backend, que normaliza NBSP).
- **Motivo:** exatidão para todo o intervalo de `number` (testado perto de `MAX_SAFE_INTEGER`) mantendo o
  símbolo/agrupamento corretos por locale. (a) é exatamente o erro que a ADR proíbe; (c) teria que reimplementar
  tabela de moedas.

### D62 — Leitura aceita a RN-002 (ponto decimal) e rejeita negativos
- **Contexto:** a RN-002 diz que a entrada aceita `1234,56`, `1.234,56` e `1234.56`; a tarefa lista os três
  primeiros formatos. `1.234` é ambíguo (milhar pt-BR × decimal com 3 casas).
- **Opções:** (a) só vírgula decimal (ignorar a RN-002); (b) aceitar ponto decimal apenas quando não há vírgula e
  o ponto é único com 1–2 dígitos depois, tratando `1.234` como milhar; (c) aceitar ponto como decimal sempre.
- **Escolha:** (b). Sem vírgula: `^\d{1,3}(\.\d{3})+$` é milhar; `^\d+\.\d{1,2}$` é decimal; qualquer outra
  combinação de ponto é inválida. Com vírgula: décimos de 1–2 dígitos e milhar em grupos de 3. Sinal negativo é
  rejeitado no leitor (o campo é de valor `>= 0`, ADR-0003); a formatação aceita negativo para exibição.
- **Motivo:** cumpre a RN-002 sem que `1.234` vire 1,234 silenciosamente; (a) contradiz regra aprovada; (c) muda o
  significado do milhar pt-BR.

### D63 — `ControlValueAccessor` com centavos, `null` no vazio e 15 dígitos
- **Contexto:** o formulário precisa do inteiro de centavos (contrato JSON) e de um estado vazio distinguível de
  zero; o usuário digita da direita para a esquerda.
- **Opções:** (a) valor em reais (`number` decimal) e converter na borda; (b) valor em centavos `number | null`,
  máscara por dígitos, emitindo `null` no vazio; (c) string formatada como valor.
- **Escolha:** (b), com `onChange` a cada edição, `onTouched` no `blur`, `setDisabledState` e limite de 15 dígitos
  (R$ 9.999.999.999.999,99) — acima disso o campo mantém o valor anterior em vez de perder precisão.
- **Motivo:** (a) reintroduz decimal no cliente (ADR-0003) e exige conversão em cada tela; (c) obrigaria cada
  consumidor a reparsear. Erro/inválido/tocado são **dirigidos pelo formulário** (`erro`/`invalido` + `blur`
  interno), porque o componente não conhece `Validators`; isso mantém o campo reutilizável em template e
  reativo.

### D64 — Data sem `Date`: parse manual e máscara `dd/mm/aaaa`
- **Contexto:** `new Date("2026-01-01")` interpreta UTC e, em fuso negativo, exibe 31/12/2025; o backend envia
  `DATE` como `AAAA-MM-DD` sem fuso.
- **Opções:** (a) `new Date(ano, mes-1, dia)`; (b) parse por regex + validação de calendário manual (bissexto);
  (c) `type="date"` nativo.
- **Escolha:** (b), com `formatarDataApi`, `lerDataApi` e `mascararData` puros; o componente mantém a string da API
  como valor e mostra `dd/mm/aaaa`. Data impossível gera "Data inválida." no `blur` e emite `null`.
- **Motivo:** independe do fuso e do locale do navegador; (a) cria `Date` local e pode deslocar na comparação com
  a API, além de aceitar rollover silencioso (31/02 → 03/03); (c) tem apresentação controlada pelo navegador e
  quebra a exigência de `dd/mm/aaaa`.

### D65 — Problem Details: função pura, `message` só em 4xx
- **Contexto:** a API mantém `message` (ADR-0007) e os clientes atuais o usam; 5xx é genérico no backend, mas o
  cliente não pode depender disso. `detail` é cópia de `message` em 4xx e nunca deve ser a fonte de UI.
- **Opções:** (a) `Inject`able com `HttpClient`; (b) função pura `traduzirErroApi(HttpErrorResponse)`; (c)
  interceptor global.
- **Escolha:** (b). Mapa de `code` conhecidos (`DADOS_INVALIDOS`, `CONFLITO`, `CHAVE_IDEMPOTENCIA_REUTILIZADA`,
  `NAO_AUTENTICADO`) aplicado só com status < 500; senão `message` de 4xx; senão texto fixo por status (0/rede,
  401/403, 404, 409, 429, 5xx, genérico). `campos` só de `errors[]` bem formado de status < 500, ignorando
  `__proto__`/`constructor`/`prototype`; `detail` nunca é lido.
- **Motivo:** testável sem TestBed/HTTP e sem estado global; (a) cria serviço sem dependência real; (c) mudaria
  todo o tratamento de erro de Tarefas/Admin (regressão) e tiraria do formulário a decisão de exibir campos.
  `errors[]` em 5xx é descartado em profundidade — não se confia em corpo de erro interno.

### D66 — Documentação da entrega
- **Escolha:** `ARQUITETURA.md` §4 ganha `dominio/` (funções puras) e a linha dos dois campos; `PROGRESS.md` e
  `ROADMAP-4.0.md` registram a `-web` concluída e a tarefa 🟨 até a `-mobile`; a spec §10 recebe a saída real do
  gate.
- **Motivo:** a ARQUITETURA é a fonte do desenho do web e passaria a mentir sobre a estrutura; o roadmap já usa 🟨
  para tarefa com parte pendente (F0-T04), mantendo a leitura consistente.

## Correções da revisão da F0-T08-web (2026-11-29)

### D67 — Problem Details: só 4xx de verdade, com texto higienizado e limitado
- **Contexto:** `status > 0 && status < 500` tratava 1xx/2xx/3xx como erro da API e podia exibir `message` de uma
  resposta que não é erro; `campos` como objeto literal ainda herdava `toString`/`valueOf`, e texto do servidor
  podia vir com caracteres de controle/bidi ou ser arbitrariamente longo.
- **Opções:** (a) manter e confiar no backend; (b) exigir `400 <= status < 500` para qualquer texto do corpo,
  protótipo nulo em `campos`, remover controles/bidi e limitar 50 campos/300 caracteres; (c) bloquear todo
  `message` e usar só texto local.
- **Escolha:** (b). `code` conhecido continua com texto local; `message` de 4xx é exibida após `limparTexto` (bidi,
  C0/C1, separadores de linha removidos; espaços normalizados; 300 caracteres). `campos` usa `Object.create(null)`,
  ignora `__proto__`/`constructor`/`prototype`, corta em 50 e sanitiza cada mensagem.
- **Motivo:** o cliente não deve decidir que 200/302 é erro nem confiar em tamanho/caracteres do corpo; (a) mantém
  spoofing visual e colisão de protótipo; (c) perderia mensagens de validação úteis em 4xx, que o ADR-0007 manda
  manter. Coberto por testes de 200/302 (`message` e `SyntaxError`), bidi/controle, truncamento, 60 campos,
  `toString` e protótipo nulo.

### D68 — Moeda: normalização na borda e escala de 2 casas
- **Contexto:** `formatarCentavos` lançava para moeda vazia/minúscula/símbolo, e o `CampoDinheiro` chamava a função
  em `ngOnChanges`/`writeValue`/`desenhar` — uma configuração errada derrubava o formulário. Além disso, `JPY` era
  formatada com 2 casas (`R$ 0,01` conceitualmente errado).
- **Opções:** (a) confiar no chamador; (b) `normalizarMoeda` (ISO, uppercase, escala 2, fallback `BRL`) no campo e
  `formatarCentavos` recusando escala ≠ 2; (c) exibir vazio para qualquer moeda inválida.
- **Escolha:** (b). `normalizarMoeda`/`moedaValida` ficam em `dinheiro.ts`; o campo usa `moedaEfetiva` (getter) em
  exibição e colagem e `desenhar` tem fallback vazio. A escala é lida de um `Intl.NumberFormat` **sem** casas fixas
  (`resolvedOptions().maximumFractionDigits`), porque o formatador de exibição sempre responde 2.
- **Motivo:** o campo é borda de UI e não pode lançar; o fallback `BRL` mantém o valor visível e é o padrão do
  produto. (c) esconderia o valor por erro de configuração. `JPY`/`KWD` ficam para a Fase 4 (multi-moeda), quando a
  escala por moeda existir no modelo.

### D69 — Colagem coerente: símbolo da moeda, mesmo teto e dígitos puros documentados
- **Contexto:** `lerCentavos` só removia `R$`, então colar `US$ ...` num campo USD falhava; a colagem não aplicava
  o teto de 15 dígitos da digitação; e `1234` colado virava R$ 1.234,00 enquanto digitado virava R$ 12,34 — sem
  registro.
- **Opções:** (a) manter `R$` fixo; (b) `lerCentavos(texto, moeda?)` removendo o símbolo da moeda informada,
  aplicando o teto de centavos (15 dígitos) também na colagem e documentando a diferença digitar × colar; (c)
  proibir colar dígitos puros.
- **Escolha:** (b). O símbolo é obtido de `formatToParts` e a moeda passa por `normalizarMoeda`; o campo recusa a
  colagem inteira quando o valor tem mais de 15 dígitos de centavos; o símbolo de outra moeda não é removido e o
  texto cai como inválido. A semântica de `1234` = R$ 1.234,00 está em D69, RC-04 e teste de componente.
- **Motivo:** colar deve funcionar como digitar no que é comum (limite e moeda), sem aceitar valor 10× maior e
  depois "corrigir" em silêncio; (a) quebra campos USD; (c) surpreende quem cola um valor de planilha (reais
  inteiros).

### D70 — Comentário de formatação corrigido
- **Contexto:** o comentário dizia que a formatação "não usa `centavos / 100`", mas a divisão inteira é usada para
  separar reais e centavos.
- **Escolha:** o texto passa a dizer que a divisão é inteira (`Math.trunc`/`%`) e que o valor **não** é convertido
  para um `number` fracionário de reais. Sem mudança de comportamento.
- **Motivo:** documentação não pode negar o próprio algoritmo; a proibição real é ponto flutuante/`toFixed`.

### D71 — Campo de data: colagem e validação no Enter
- **Contexto:** colar uma data completa não passava pelo parsing e o `Enter` só marcava tocado, sem validar como o
  `blur`.
- **Opções:** (a) deixar o `input` mascarar a colagem; (b) tratar `paste` com `dataApiValida`/`lerDataApi`,
  `preventDefault` e extrair `validar()` compartilhado entre `blur` e `Enter`; (c) duplicar a validação no Enter.
- **Escolha:** (b). Colar aceita `AAAA-MM-DD`, `dd/mm/aaaa` e `d/m/aaaa`; colagem inválida não altera o valor;
  `validar()` é chamado por `aoSair` e `aoConfirmar`, sem lógica duplicada.
- **Motivo:** o formulário confirma com Enter e precisa do mesmo estado do `blur`; (c) criaria duas regras que
  divergem com o tempo.

### D72 — Divergência UI × `FormControl` e documentação
- **Contexto:** `writeValue` descarta valor fora do contrato, mas o `FormControl` continua com o valor original
  (o componente não pode alterar o modelo). No dinheiro o valor inválido era descartado em silêncio; na data já
  havia teste, mas sem registro.
- **Escolha:** o campo de dinheiro passa a mostrar "Valor inválido." quando o `writeValue` recebe valor fora do
  contrato (`erroInterno`), sem alterar o controle; a divergência fica na spec §5 como requisito da F1-T01
  (validador/consumidor deve limpar ou tratar `controle.invalid`). `PROGRESS.md` registra o requisito e que o
  snippet da skill protegida `organiza-financas-dominio` ainda mostra `valorCentavos / 100` e precisa ser
  atualizado **pelo dono** (`.opencode/` não é editado pelo agente). F0-T06 sai de "Próximas tarefas" (já concluída).
- **Motivo:** mostrar o erro é honesto e barato; alterar o controle a partir do `writeValue` quebraria o contrato do
  `ControlValueAccessor` e criaria loop com o formulário. O snippet da skill é documentação de terceiro protegido;
  corrigi-lo exigiria mudança em `.opencode/`, fora do permitido no modo autônomo.

## F0-T09-api + F0-T09-web (2026-11-29) — threat model do módulo Finanças

### D73 — Um documento para API e Web; a parte mobile fica pendente
- **Contexto:** o roadmap marca F0-T09 com API ●, Web ● e Mobile ●, mas a sub-tarefa é feita por repositório. O
  threat model, porém, descreve um sistema só: o mesmo fluxo API + banco + clientes. Separá-lo por camada
  produziria dois documentos repetidos e desatualizáveis.
- **Opções:** (a) um documento por parte (`-api`, `-web`, `-mobile`); (b) um documento único para API e Web agora,
  com a seção mobile marcada como pendente de revisão/assinatura no `organiza-ai`; (c) adiar tudo até o app ter
  Finanças.
- **Escolha:** (b). `F0-T09-api` e `F0-T09-web` entregam `docs/financas/THREAT-MODEL.md`; a seção 8 (Mobile) lista
  as ameaças do app com status `Planejado`/`Futuro` e diz explicitamente que será revisada e assinada na parte
  `F0-T09-mobile`. O roadmap fica 🟨 até lá.
- **Motivo:** o threat model é do módulo, não do arquivo de código; duplicar por camada criaria divergência (a
  ameaça de token em `localStorage`, por exemplo, atravessa API e Web). Adiar bloquearia a Fase 1 sem ganho, e o
  app ainda não tem Finanças para revisar controles que não existem.

### D74 — Local do documento: `docs/financas/THREAT-MODEL.md`
- **Contexto:** o template do `dev-standards` sugere `docs/security/threat-model-<feature>.md`; o projeto não tem
  `docs/security/` e a `SEGURANCA-LGPD.md` já aponta para `docs/financas/THREAT-MODEL.md` (F0-T09).
- **Opções:** (a) seguir o template ao pé da letra e criar `docs/security/`; (b) manter o caminho já referenciado
  em `docs/financas/`; (c) colocar em `docs/adr/`.
- **Escolha:** (b). O template é um modelo, não um contrato de caminho; a documentação do módulo (PRD, regras,
  modelo, arquitetura, segurança) vive em `docs/financas/`.
- **Motivo:** evita um link quebrado já publicado na `SEGURANCA-LGPD.md` e mantém o threat model ao lado dos
  documentos que ele cita. A escolha é registrada na spec (RC-01) para não parecer omissão.

### D75 — Vocabulário de status e regra "nenhuma ameaça órfã"
- **Contexto:** um threat model vira ficção quando diz "mitigado" sem prova ou lista ameaça sem dono.
- **Escolha:** cada linha da tabela STRIDE usa um destes status: `Mitigado` (provado no gate local), `Mitigado
  (PG/CI)` (implementado; prova depende de PostgreSQL/Testcontainers), `Parcial (fase)`, `Planejado (fase)`,
  `Futuro (fase)` e `Aceito (R#)`. Toda ameaça precisa de teste existente, fase dona ou risco aceito com
  "revisar em"; a seção 10 repete a regra.
- **Motivo:** `--postgres` não roda neste ambiente; chamar de "mitigado" o que só tem guarda estática seria
  mentira. A distinção também mostra ao revisor exatamente o que falta para o release (seção 9.2).

### D76 — Riscos aceitos e gatilhos de revisão
- **Contexto:** há decisões de desenho que não se corrigem nesta tarefa sem tocar o núcleo, a arquitetura ou a
  operação, e recusá-las bloquearia a Fase 1.
- **Escolha (R1–R15 na seção 5 do documento):** R1 token do web em `localStorage`; R2 retenção da trilha/PII; R3
  backup com `BYPASSRLS` sem criptografia em repouso definida; R4 sem auditoria de leitura; R5 `X-Forwarded-For`
  forjável; R6 sem rate limit nas escritas; R7 405/415 revelam a rota; R8 contexto de RLS confiado ao
  servidor/papel; R9 expurgo de chaves não agendado; R10 flag visível a conta autenticada; R11
  enumeração/lockout/cadastro; R12 IAE refletida/stack no log; R13 verificação de startup desligável por env; R14
  app sem pinning; R15 PostgreSQL sem TLS em loopback.
- **Motivo:** nomear o risco e o gatilho evita que ele desapareça. Cada linha tem motivo e "revisar em", e o
  release só pode fechar os itens cuja revisão é a própria janela de deploy ou o gate `--postgres`.

### D77 — Itens que dependem de decisão do dono
- **Contexto:** alguns riscos exigem mudar o núcleo inteiro (autenticação), a política de privacidade, a
  infraestrutura (TLS/backup) ou aceitar custo operacional; o modo autônomo não decide isso.
- **Escolha:** a seção 6 do documento lista: (1) token em `localStorage` × cookie `HttpOnly`/BFF; (2) retenção da
  trilha/PII e o que sobra na exclusão de conta; (3) rate limit das escritas (limites/429); (4) TLS app↔banco e
  criptografia do backup; (5) CSP da SPA; (6) IA/Open Finance (fornecedor/base legal/RIPD); (7) janela de deploy
  da 4.0; (8) escopo da `Idempotency-Key` (chave única por espaço × por operação).
- **Motivo:** manter a decisão explícita e datada, em vez de o agente escolher por conta própria uma mudança que
  afeta Tarefas/Admin, a LGPD ou a operação da VM.

### D78 — Sem ADR e sem código
- **Contexto:** o critério de escalonamento proíbe dependência/infra nova no modo autônomo, e a tarefa é
  documental.
- **Escolha:** nenhuma ADR nova, nenhuma dependência, nenhuma migration, nenhum código de produção ou teste novo.
  As ADRs 0002/0003/0005/0006/0007/0008/0009/0011 são citadas; a decisão de entregar um documento único fica aqui
  (D73) e na spec.
- **Motivo:** um threat model não muda arquitetura; criar ADR para "escrevi um documento" polui o histórico.

### D79 — Seção Mobile é requisito, não promessa
- **Contexto:** o app `organiza-ai` ainda não tem Finanças (F0-T04-mobile e F0-T08-mobile pendentes) e não pode ser
  alterado deste repositório.
- **Escolha:** a seção 8 descreve as ameaças específicas do cliente (armazenamento local, `SecureStore`, deep
  links, offline/retry, câmera/anexos, notificações, pinning, aparelho comprometido) com status `Planejado`/
  `Futuro`/`Aceito (R14)`, e um aviso no topo de que será revisada e assinada na `F0-T09-mobile`.
- **Motivo:** documentar a ameaça agora evita que a F1-mobile nasça sem requisito de segurança; marcar como
  pendente evita afirmar controle que não existe.

### D80 — Riscos pré-existentes do núcleo entram como aceitos, com revisão
- **Contexto:** `PROGRESS.md` já registra enumeração no login, lockout remoto, cadastro sem rate limit, IAE
  refletida, stack no log, `X-Forwarded-For` forjável, 401/403 sem auditoria e entidades com `Usuario`. Nenhum é
  do módulo Finanças, mas todos afetam a conta que acessa Finanças.
- **Escolha:** entram no documento como riscos aceitos (R5, R11, R12) ou como ameaça do núcleo, com "revisar em"
  apontando para a decisão do dono/tarefa de segurança do núcleo. Nenhuma correção nesta tarefa.
- **Motivo:** o threat model do módulo não pode fingir que a borda é perfeita; também não pode ampliar o escopo
  para reescrever autenticação. Registro honesto + gatilho é o meio-termo.

## Pendências registradas para F0-T09 / release

- **`F0-T09-mobile` pendente (outro repositório):** a seção 8 de `docs/financas/THREAT-MODEL.md` precisa ser
  revisada e assinada no `organiza-ai` (SecureStore, deep links, offline, anexos, notificações, pinning). A tarefa
  fica 🟨 no roadmap até lá.
- **Decisões do dono em aberto:** token em `localStorage` × cookie `HttpOnly`, retenção da trilha/PII (F3-T07),
  rate limit das escritas (F1-T01), TLS app↔banco e criptografia do backup, CSP da SPA, IA/Open Finance, janela de
  deploy e escopo da `Idempotency-Key` (seção 6 do documento).
- **`--postgres` continua pendente no ambiente:** os itens "Mitigado (PG/CI)" do documento dependem do gate no
  CI/Docker; sem ele não há evidência de RLS/`FORCE`/`42501`/`23505`/Spring+JPA em PostgreSQL 17.
- **Riscos com gatilho na F1-T01:** 405/415 do guard (R7), rate limit (R6), IP/UA da trilha (R5), expurgo de
  chaves (R9), guarda estática de log financeiro, teto de parcelas e replay com headers.

## Correções da auditoria de segurança da F0-T09 (2026-11-29)

### D81 — M1: `append-only` não alcança a cascata; T1 rebaixada e decisão registrada
- **Contexto:** a trilha é append-only por privilégio para a aplicação, mas `auditoria_financeira.espaco_id` tem
  `ON DELETE CASCADE`: apagar o espaço apaga a trilha. Hoje só existe o espaço pessoal; na Fase 4 a exclusão de
  conta apagaria a trilha de **todos** os membros do espaço compartilhado.
- **Escolha:** T1 passa a `Parcial (R2)`, com o limite explicado no texto; R2 registra a decisão necessária
  (`SET NULL`/pseudonimização do `espaco_id` para preservar a trilha anonimizada × `RESTRICT` + expurgo explícito
  na exclusão) e a seção 9.2 ganha o teste da cascata a criar na F1/F4.
- **Motivo:** chamar de "mitigado" o que a cascata contorna seria falso; a escolha mexe no modelo/LGPD e não pode
  ser tomada pelo agente sem teste do comportamento.

### D82 — M2: IP da trilha limitado a 45 no núcleo
- **Contexto:** `RequisicaoInfo` cortava o IP em 64, mas `auditoria_financeira.ip` é `VARCHAR(45)` — a primeira
  escrita da trilha falharia com IP longo (o núcleo usa 64 em `sessoes`/`tentativas`).
- **Escolha:** constante `LIMITE_IP = 45` em `RequisicaoInfo`, usada no XFF e no `remoteAddr`, sem mudar contrato
  de log; teste `RequisicaoInfoTests.ipComXForwardedForLongoEhLimitadoA45Caracteres` (80 caracteres → 45).
- **Motivo:** alinha o código ao modelo/documento e prova o limite no gate `--backend`; o caminho de log do núcleo
  não muda (continua recebendo o valor já recortado).

### D83 — M3/M4: severidade e "aberto no lançamento 4.0?" nos riscos aceitos
- **Contexto:** a tabela de riscos não dizia o que fica aberto no 4.0 nem a severidade, e R10–R13 não tinham
  tarefa/data de revisão.
- **Escolha:** novas colunas `Severidade` (herdando alto/médio/baixo do `PROGRESS`) e `Aberto no lançamento 4.0?`.
  R2/R3/R4 ficam **abertos** com um mínimo antecipado (retenção/expurgo e teste da cascata na F1-T01; criptografia
  do dump no checklist de release F1-T10); R9 tem o expurgo **antecipado** para a F1-T01; R10–R13 recebem tarefa
  ou data (F1-T10, tarefa de segurança do núcleo até 2026-12-15, janela de deploy 2026-12).
- **Motivo:** transparência para o release e gatilho verificável; sem isso "aceito" vira dívida sem dono.

### D84 — M5: guarda estática de RLS por tabela nas migrations
- **Contexto:** a cobertura de RLS era provada tabela a tabela; uma tabela nova com `espaco_id` podia nascer sem
  `FORCE`, sem política ou fora da lista de startup sem a suíte reprovar.
- **Escolha:** `RlsCoberturaMigracoesTests` varre `database/migrations/V*.sql`: toda `CREATE TABLE` com
  `espaco_id` precisa estar em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS`; toda tabela da lista precisa existir,
  ter `ENABLE` e `FORCE ROW LEVEL SECURITY` e ao menos uma `CREATE POLICY` em alguma migration. `espacos` (raiz,
  sem `espaco_id`) é coberto pela lista/política, não pela varredura de `espaco_id`. Testes sintéticos provam a
  mensagem com o nome da tabela.
- **Motivo:** rede de segurança da Fase 1 sem Docker. Pendente para a F1-T01: incluir a tabela nova na lista e o
  teste de isolamento do repositório (o guarda já falha se esquecer).

### D85 — B1–B12: precisão do threat model
- **Escolhas:** B1 atribuição corrigida (401 em `EspacoFinanceiroApiTests`; 404 da flag em
  `EspacoFinanceiroFlagDesligadaTests`); B2 "indistinguível" → mesmos campos de contrato, `instance` difere; B3
  contagem de `PostgresRlsIsolationTests` = 13 `@Test` (25 no gate) e nota em D37; B4 filtro por `espacoId` é
  regra da ADR (`Parcial (F1-T01)` para tabelas novas); B5 S5 → `Parcial (F1-T10)` com checklist; B6 status fora do
  vocabulário normalizados; B7 E7 → validação de DTO financeiro na F1; B8 CSP **não** conta como mitigação ativa
  até a política existir (registrado em §6); B9 seção de supply chain (lockfiles, auditoria de dependências,
  Actions, `supply-chain.md`); B10 ameaça de lost update (`@Version`/409, `Parcial (F1-T01)`); B12
  `ator_usuario_id` vira `NULL` quando a conta do ator sai do espaço compartilhado (`SET NULL`), perdendo a
  autoria — decisão na F4-T01. (B11 não foi emitido pela auditoria.)
- **Motivo:** cada achado era de precisão/coerência; corrigir o texto evita que o documento prometa mais do que o
  código faz e mantém a rastreabilidade dos testes.

## Pendências adicionadas pelas correções da F0-T09

- **F1-T01 — guarda de RLS automática:** incluir a tabela financeira nova em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS`
  e no teste de isolamento; `RlsCoberturaMigracoesTests` já reprova se faltar política/`FORCE`/lista.
- **F1/F4 — cascata da auditoria:** decidir `SET NULL`/pseudonimização × `RESTRICT` + expurgo e testar a exclusão de
  conta no espaço pessoal e no compartilhado (R2).
- **F1-T01/F1-T10 — mínimos de R2/R3/R4:** retenção/expurgo e teste da cascata; criptografia do dump no checklist de
  release; log de exclusão/exportação. R9 (expurgo de chaves) antecipado para a F1-T01.
- **R10–R13:** revisão amarrada a F1-T10, tarefa de segurança do núcleo (até 2026-12-15) ou janela de deploy
  (2026-12), conforme a tabela.

## Correção da F0-T06 (2026-11-29) — `espacos` legível durante a transferência de posse

### D86 — `espacos_leitura` aceita o espaço marcado em `app.transferencia_posse`
- **Contexto:** o teste PostgreSQL `transferenciaDePosseExigeMarca` falhou na terceira tentativa (com a marca do
  próprio espaço) com `42501` em `espacos`. No `UPDATE`, o PostgreSQL exige que a linha **nova** também passe na
  política de `SELECT`; como `espacos_leitura` liberava só o dono e, depois da troca, o dono é o destinatário, a
  linha sumia para o titular no meio da própria transação.
- **Opções:** (a) acrescentar à `USING` da leitura a mesma condição já usada no `WITH CHECK` da atualização
  (`id = app.transferencia_posse`); (b) liberar a leitura por `app.espaco_id`/vínculo; (c) separar a
  transferência em outra transação/ajustar o fluxo da exclusão de conta.
- **Escolha:** (a), corrigindo a própria V007 (ainda não aplicada em nenhum ambiente), sem alterar o teste.
- **Motivo:** a marca só é definida pela `ExclusaoContaFinancas`, para um espaço que acabou de ser listado como do
  titular, e vale apenas para aquela linha durante a transferência; a exceção não abre leitura ampla nem substitui
  o `USING` de dono. (b) permitiria ler espaço alheio com contexto forjado e desfaria a correção D39; (c)
  quebraria a exclusão de conta em uma transação só. `espaco_membros` **não** precisou da mesma exceção: nenhuma
  linha de vínculo é atualizada na transferência e a remoção do titular usa `usuario_id = app.usuario_id`; a marca
  não deve dar ao ex-titular leitura/escrita dos vínculos do espaço que passou a ser de outra pessoa. Regressão:
  `PostgresRlsIsolationTests.transferenciaDePosseExigeMarca` (RLS só existe no PostgreSQL; `RlsMigrationTests`
  continua guardando a forma das políticas no `--backend`).
