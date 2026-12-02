# Arquitetura do módulo Finanças

> Monólito modular dentro da stack existente do Organiza Aí (ADR-0002). Aplica
> `dev-standards/05-architecture/architecture-guidelines.md` e `mobile-architecture.md`.

## 1. Visão geral

```
App Expo (organiza-ai)        Web Angular (organiza-ai-web/frontend)
  módulo Tarefas | Finanças      módulo Tarefas | Finanças
            \                         /
             \   HTTPS /api (Bearer)   /
              v                       v
        Backend Spring Boot (organiza-ai-web/backend)
        ├── núcleo: usuários, sessão, RBAC, auditoria admin, tarefas, hábitos, foco…
        └── financas/  ← módulo novo (depende do núcleo; o núcleo não depende dele)
                    │
                    v
              PostgreSQL 17 (mesmo banco; tabelas financeiras com espaco_id + RLS)
```

- Um login, uma sessão, uma API. O módulo é ligado pela feature flag `app.modulos.financas.habilitado` e anunciado aos clientes por `GET /api/modulos`.
- **Todo cálculo financeiro autoritativo acontece no backend.** Web e app exibem, coletam e validam formato; não recalculam saldos, faturas ou parcelas.

## 2. Backend — pacote `br.com.organizaai.backend.financas`

Mantém o vocabulário em camadas já usado no projeto (controller/service/repository/dto/model), com um pacote `dominio` para regras puras testáveis sem Spring:

```
financas/
├── dominio/            # regras puras: Dinheiro, Moeda, CalculadoraParcelas, CalculadoraFatura,
│                       # CalculadoraSaldo, Recorrencia, erros (ErroDominio e subclasses)
├── model/              # entidades JPA: Espaco, MembroEspaco, ContaFinanceira, CategoriaFinanceira,
│                       # Lancamento, CartaoCredito, Fatura, ... (auditoria_financeira e chaves_idempotencia
│                       # usam JDBC na V008: JSONB e append-only por privilégio, sem entidade especulativa)
├── repository/         # Spring Data; todo método recebe espacoId
├── service/            # casos de uso @Transactional (passam pelo ContextoEspacoRls); IdempotenciaFinanceira
├── dto/                # records de request/response (nunca entidades na borda)
├── controller/         # /api/financas/** — valida (jakarta.validation), resolve o espaço, chama o service
└── config/             # ContextoEspacoRls, DialetoBanco, FeatureFlagFinancas, ErrosFinancasApi,
                        # FinancasDesligado, ModuloFinancasErrosResolver, LimiteEscritasFinancas
```

### Regras de dependência
1. `financas.dominio` não importa Spring, JPA nem nada de fora de `java.*` e do próprio `dominio`.
2. `financas` pode usar do núcleo: `Usuario`, `UsuarioAtual`, `AuditoriaService` (eventos de segurança), `RequisicaoInfo` e o helper de erro `ProblemasApi`. O núcleo **nunca** importa `financas` (teste de arquitetura com ArchUnit ou verificação simples de imports na F0-T03 — dependência nova exige aprovação).
3. Controllers chamam services; services chamam repositórios e o domínio. Entidades JPA nunca saem pela API.

### Escrita financeira (fluxo)
```
POST /api/financas/... (Bearer, Idempotency-Key)
  → AutorizacaoFilter (existente: sessão, status da conta)
  → FeatureFlagFinancas (404 se desligado)
  → Controller: @Valid DTO → EspacoPessoalService.garantirPessoal(usuario)
  → Service @Transactional → ContextoEspacoRls (SET LOCAL app.espaco_id)
      → idempotência (chaves_idempotencia) → regras do domínio
      → lock quando necessário (fatura/cartão FOR UPDATE; @Version em lançamento)
      → repositórios → AuditoriaFinanceiraService.registrar(antes, depois)
  → DTO de resposta | ErroDominio → ErrosFinancasApi → ProblemasApi → Problem Details (ADR-0007)
```

### Jobs agendados
O primeiro job do módulo é o **expurgo de PII da trilha** (F1-T03, DD-03/ADR-0012): `@Scheduled` na própria
aplicação, ligado com a feature flag, roda 1 h após o start e a cada 24 h; percorre usuários → espaços no contexto
de RLS e anula somente `ip`/`user_agent` de linhas com mais de 6 meses (grant de coluna + política de update na
V011). É idempotente e duas instâncias podem rodar juntas. Recorrências, fechamento de faturas e lembretes (F2)
seguem o mesmo padrão (idempotentes por chave única); se houver mais de uma instância com jobs que não sejam
idempotentes, ADR para trava distribuída (ex.: ShedLock) antes da F2-T05.

## 3. Banco de dados

- Migrations SQL numeradas no padrão existente (`database/migrations/V006__...`), aditivas, com `IF NOT EXISTS`, aplicadas manualmente conforme `database/migrations/README.md`, `ddl-auto=validate`. Destrutivas: expand/contract com aprovação.
- IDs `BIGSERIAL` (padrão do projeto). Dinheiro `BIGINT` em centavos + `CHAR(3)` (ADR-0003). Datas de negócio `DATE`; instantes `TIMESTAMPTZ`.
- RLS em todas as tabelas financeiras (ADR-0006); políticas criadas na mesma migration da tabela.
- **Controle otimista:** toda entidade financeira **editável** nasce com `@Version`
  (`versao INTEGER NOT NULL DEFAULT 0`); a segunda gravação concorrente recebe `CONFLITO_CONCORRENCIA` (409) e
  recarrega (RN-103). O mecanismo já está no núcleo (`planejamentos.versao`, V005, com teste de 409); as entidades
  da Fase 1 adotam desde a criação e a concorrência é testada na tarefa que as cria — nenhuma entidade
  especulativa foi criada na F0-T07.
- **Idempotência:** `chaves_idempotencia` (V008) guarda uma linha por `(espaco_id, chave)`, com o hash SHA-256 do
  corpo canônico e o envelope `{"status":..,"corpo":..,"headers":..}` da resposta; `IdempotenciaFinanceira` valida o
  header, reaproveita a resposta no replay (inclusive `Location`) e recusa conteúdo diferente (RN-100/101). As
  chaves com mais de 24 h do espaço são apagadas na mesma transação de cada nova chave (F1-T01, R9).
  `auditoria_financeira` (V008) é append-only por privilégio e é escrita por `AuditoriaFinanceiraService`.
- `espacos`/`espaco_membros` têm RLS desde a `V007__financas_rls.sql` (bootstrap por `app.usuario_id`, `espacos`
  lido/alterado **só pelo dono**, `espaco_membros` por usuário/dono do espaço e escrita no próprio usuário,
  `FORCE ROW LEVEL SECURITY`); `contas_financeiras` (V009), `categorias_financeiras` (V010) e `lancamentos` (V011)
  seguem o mesmo padrão com políticas por `app.espaco_id`;
  o contexto é aplicado por `ContextoEspacoRls` na transação corrente e as variáveis
  são no-op no H2. A aplicação usa role não-dono e sem `BYPASSRLS`; o backup, role dedicada com `BYPASSRLS`
  (`docs/DEPLOY-VM-POSTGRESQL.md`). A inicialização falha se o usuário ignorar a RLS
  (`app.rls.exigir-usuario-restrito`).
- **Trilha/PII:** `auditoria_financeira` é append-only por privilégio; a V011 abre a única exceção — `UPDATE
  (ip, user_agent)` + política `auditoria_financeira_expurgo_pii` por `app.espaco_id`/6 meses — para o job de
  expurgo (DD-03/ADR-0012). A retenção da trilha em si é F3-T07.
- Detalhes em `MODELO-DE-DADOS.md`.

## 4. Web — `frontend/src/app/financas/`

```
financas/
├── financas.routes.ts      # rotas lazy sob /financas (dentro do AppShellComponent, com authGuard)
├── pages/                  # contas (F1-T01), lançamentos (F1-T03), categorias (F1-T02); resumo, lancamento-form, cartoes, fatura, orcamentos, metas, relatorios (próximas tarefas)
├── components/             # campo-dinheiro, campo-data, lista-lancamentos, seletor-conta, gráfico...
├── dominio/                # funções puras: dinheiro (centavos), data (sem fuso), idempotência e leitura de Problem Details
├── services/               # conta-financeira.service.ts, categoria-financeira.service.ts, lancamento-financeiro.service.ts e demais financas-*.service.ts (HttpClient)
└── models/                 # tipos TS espelhando os DTOs (valorCentavos + moeda)
```
- Seletor de módulo no topo do `AppShellComponent`; o menu muda conforme o módulo (ADR-0011).
- `/financas` redireciona para `/financas/contas` (F1-T01), a primeira tela real do módulo; a lista pede
  `incluirArquivadas=true` e separa **Ativas** × **Arquivadas** (arquivada não é editável, mas desarquiva/exclui).
- A tela de contas usa `app-campo-dinheiro` em **centavos** e um controle de sinal explícito ("Saldo inicial
  negativo") com prévia assinada, porque o campo da F0-T08 coleta apenas magnitude (RC-03); o `PUT` envia a `versao`
  lida e a criação usa `Idempotency-Key` por envio, reusada só na retentativa do mesmo payload.
- `/financas/lancamentos` (F1-T03) carrega lançamentos + contas + categorias em uma carga (`incluirArquivadas=true`),
  lista na ordem do servidor e cria/edita receita/despesa com `Idempotency-Key`/`versao`, **pago/pendente por
  `pagoEm`**, categoria filtrada pela natureza, aviso de RN-014 e conta/categoria arquivada só no histórico que já a
  usa. O valor é positivo e o sinal `+`/`-` da lista é só exibição do tipo; a tela não soma nem calcula saldo.
- Cálculo de saldo (realizado/previsto) não acontece no web: a tela formata o inteiro de centavos recebido (F1-T05).

- Formatação de dinheiro e datas centralizada em `dominio/` (F0-T08): `formatarCentavos`/`lerCentavos` montam o
  texto a partir do inteiro de centavos (divisão inteira, sem `parseFloat`/`toFixed`, sem arredondar) e as datas
  `AAAA-MM-DD` ↔ `dd/mm/aaaa` são convertidas por parsing manual, sem `Date`/fuso. A moeda é ISO 4217 com escala de
  2 casas, normalizada na borda com fallback `BRL`; moedas de outra escala (JPY) ficam para a Fase 4.
- Campos de formulário: `app-campo-dinheiro` (valor inteiro de centavos ou `null`, máscara da direita para a
  esquerda, colagem com o símbolo da moeda e o mesmo teto da digitação) e `app-campo-data` (valor `AAAA-MM-DD`,
  colagem `AAAA-MM-DD`/`dd/mm/aaaa` e validação no `blur`/`Enter`), ambos `ControlValueAccessor` e acessíveis.
- Erros: `traduzirErroApi(HttpErrorResponse)` em `dominio/problema-api.ts` lê `code`/`errors[]` do Problem Details
  e devolve `{ mensagem, campos }`; `message` só em 4xx e nada de 5xx/`detail` na tela.

## 5. Mobile — `organiza-ai`

```
app/(main)/financas/              # grupo de rotas do módulo, com _layout de abas próprio
  _layout.tsx                     # Resumo | Lançamentos | + | Planejar | Perfil
  resumo.tsx, lancamentos.tsx, novoLancamento.tsx, contas.tsx, cartoes.tsx, ...
src/features/financas/            # telas e componentes do módulo
src/domain/financas/              # formatação de dinheiro, conversão de entrada → centavos (sem cálculo autoritativo)
src/services/financas.ts          # chamadas à API (mesma api.ts/config.ts)
src/state/ModuloProvider.tsx      # módulo ativo + GET /api/modulos; último módulo em AsyncStorage
```
- As 5 abas de Tarefas continuam idênticas (ADR-0011).
- Sessão e API como hoje (SecureStore, `src/services/config.ts`).
- Criação de lançamento envia `Idempotency-Key` gerada por envio de formulário.

## 6. Segurança na borda
Reaproveita o `AutorizacaoFilter`, CORS e headers existentes. Acrescenta: feature flag (404 inclusive para
405/415), resolução de espaço, idempotência (replay com headers), rate limit de 60 escritas/min por conta nas rotas
de escrita financeira (429 + `Retry-After`, DD-02) e trilha append-only. Detalhes em `SEGURANCA-LGPD.md`.

## 7. Testes
- Domínio: JUnit 5 puro (+ testes baseados em propriedades).
- Serviços/API: Spring Boot Test (`@SpringBootTest` + `HttpClient`) no H2 para o fluxo; **isolamento, RLS, idempotência e concorrência com Testcontainers/PostgreSQL 17**.
- Web: Karma/Jasmine (padrão atual). Mobile: Jest + Testing Library (padrão atual).
- Contrato: testes garantindo `message`, `code`, `valorCentavos`, `moeda` nas respostas.
