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
