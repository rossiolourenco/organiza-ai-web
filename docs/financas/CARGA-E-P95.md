# Carga de 10 mil lançamentos e medição de p95 (F1-T12 / P4 / DD-06)

> Runbook da ferramenta que prova o **RNF-02** (`< 300 ms p95` com 10 mil lançamentos) no **ensaio**, antes de
> ligar a flag `app.modulos.financas.habilitado` em produção. Decisão do dono: **DD-06**
> (`docs/financas/DECISOES-DONO.md`); dívida **P4** do `CHECKLIST-RELEASE-4.0.md` §7. Spec:
> `docs/specs/F1-T12-carga-e-p95.md`. **Nada aqui roda contra produção** e **nenhuma migration é aplicada**
> (a carga é DML no banco do ensaio).

## 1. O que é entregue

| Arquivo | Papel |
|---|---|
| `scripts/carga-financas.sql` | Insere 10 mil lançamentos sintéticos por SQL direto (a API tem rate limit de 60 escritas/min) numa conta e em 6 categorias `CARGA4.0 *`, numa transação única e sob o contexto de RLS da API |
| `scripts/carga-financas-limpar.sql` | Remove **só** o que a carga criou (marcador `CARGA4.0`), no espaço informado |
| `scripts/medir-p95-financas.mjs` | Faz um login e mede p50/p95/p99 das 6 rotas principais de leitura, com aquecimento e N repetições |
| `PostgresIntegrationTests.cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` | Exercita os dois scripts no CI (carga → rotas → recusa da repetição → limpeza → isolamento) |

O agente **não roda** a carga nem a medição: elas são do dono no ensaio (DD-06). O teste no CI roda o mesmo
arquivo SQL no container, mas com um volume de container — não substitui a medição de latência no ensaio.

## 2. Pré-requisitos

- Banco do **ensaio** (PostgreSQL 17) com as migrations `V006`–`V013` aplicadas e a role `organiza_ai_app`
  criada (`docs/DEPLOY-VM-POSTGRESQL.md`);
- API do ensaio no ar, com a flag de Finanças **ligada** e HTTPS;
- uma conta de demonstração no ensaio (`algo@demo.invalid`), criada por você — ela não precisa ter dados;
- `psql` (cliente 17) na máquina de onde você roda o SQL e Node ≥ 18 para a medição;
- o `espaco_id` e o `usuario_id` da conta:
  - `usuario_id`: campo `id` da resposta de `POST /api/usuarios/login`;
  - `espaco_id`: campo `id` de `GET /api/financas/espaco` (o primeiro acesso cria o espaço pessoal e as 36
    categorias padrão).

## 3. Carregar 10 mil lançamentos (banco do ensaio)

Prefira o role da aplicação (`organiza_ai_app`): as políticas de RLS de `FORCE` são a autoridade e o script
confere o dono do espaço de qualquer forma. A senha é pedida pelo `psql` — **nunca** a coloque em arquivo, em
variável de ambiente versionada ou no histórico do shell (`psql` sem senha na linha de comando).

```bash
psql "host=<host-do-ensaio> dbname=<banco> user=organiza_ai_app" \
  -v ON_ERROR_STOP=1 \
  -c "SET carga.ambiente = 'ENSAIO'" \
  -v espaco_id=123 -v usuario_id=45 -v quantidade=10000 \
  -f scripts/carga-financas.sql
```

> **Guarda de ambiente (obrigatória).** Os dois scripts exigem `carga.ambiente = 'ENSAIO'` na sessão e falham
> **antes de qualquer escrita/remoção** sem ela ("Ambiente nao autorizado…"). O `-c` roda antes do `-f` na mesma
> sessão. Isso é uma trava de **operação**, não de segurança: quem tem a credencial do role ainda pode definir a
> variável e apontar o script para o lugar errado (**S11** — risco residual registrado; o controle real é o acesso
> ao banco de ensaio e a revisão do comando).

Saída esperada (o primeiro `SET` é a guarda de ambiente; os três números são a evidência de que a carga entrou
inteira):

```
SET
BEGIN
SET
SET
SET
DO
INSERT 0 1
INSERT 0 6
 lancamentos_inseridos
-----------------------
                 10000
(1 row)

 lancamentos_de_carga | contas_de_carga | categorias_de_carga
----------------------+-----------------+---------------------
                10000 |               1 |                   6
(1 row)

COMMIT
```

O que a carga cria (sempre no espaço informado):

- conta **`CARGA4.0 Conta`** (`CORRENTE`, saldo inicial 0, saldo inicial em **01/01/2000** para todos os
  lançamentos entrarem nos saldos — RN-014);
- 6 categorias raiz **`CARGA4.0 Moradia`/`Alimentacao`/`Transporte`/`Saude`** (despesa) e
  **`CARGA4.0 Salario`/`Reembolso`** (receita);
- **10.000 lançamentos** `CARGA4.0 #1`…`#10000`: 80% despesa / 20% receita (as receitas em `CARGA4.0
  Salario`/`Reembolso`, de natureza receita — RN-071), 80% pagos / 20% pendentes, valores de R$ 1,00 a R$ 500,99
  em centavos, datas nos últimos dois anos;
- `criado_por`/`atualizado_por` **nulos** e **nenhuma linha de trilha** — é dado de volume, não mutação de
  usuário (a trilha é do serviço, ADR-0008).

Cuidados:

- **produção é proibida**; o script só deve ser apontado para o ensaio;
- o prefixo **`CARGA4.0 `** é **reservado** para a carga: não crie lançamento, conta ou categoria real com ele no
  ensaio (é o marcador que a limpeza usa);
- uma **segunda** execução no mesmo espaço é **recusada** ("Ja existe carga no espaco …") e não grava nada — para
  refazer a carga, limpe antes (§5);
- `quantidade` aceita 1..20000; a medição usa 10.000 (DD-06);
- se o `usuario_id` não for o dono do espaço, o script falha e não grava nada (fail closed).

## 4. Medir o p95 das rotas principais

```bash
# Senha fora do histórico do shell e do arquivo de script:
read -r -s -p 'Senha da conta demo: ' FINANCAS_SENHA; echo
export FINANCAS_SENHA
FINANCAS_API_URL=https://<host-do-ensaio> \
FINANCAS_EMAIL=<conta>@demo.invalid \
node scripts/medir-p95-financas.mjs
unset FINANCAS_SENHA
```

O script faz **um login** e, para cada rota, `FINANCAS_AQUECIMENTO` requisições descartadas (padrão 3) e
`FINANCAS_REPETICOES` medições (padrão 30), **sequenciais** (a latência é de resposta; não é teste de
throughput). Ele **não cria/edita dado financeiro**. O que ele grava no banco é o efeito do próprio login (uma
sessão, com IP/user-agent do operador) — por isso o roteiro encerra a sessão com `POST /api/usuarios/logout`
**best-effort** em `finally` (uma falha no logout não derruba a medição; o logout também deixa um evento de
auditoria do núcleo). Nenhum valor financeiro é escrito.

Rotas medidas: `GET /api/financas/contas`, `/categorias`, `/lancamentos/consulta` (1ª página, `limite=50`),
`/lancamentos/consulta?texto=CARGA4.0` (pior caso da busca textual, R19), `/saldos` e `/resumo` (R22). A rota
legada `GET /api/financas/lancamentos` (array, teto de 1.000, depreciada — P1/DD-04) fica fora porque será
removida.

Saída esperada (números são exemplos; o veredito é o que importa):

```
Alvo: https://ensaio.exemplo · 30 medições por rota (aquecimento 3) · limiar p95 300 ms
rota                         p50     p95     p99     max     min    bytes  veredito
contas                      12.4    31.0    44.9    51.2     9.8     2841  OK
categorias                  14.1    38.7    52.0    61.7    11.2    18244  OK
consulta (1a pagina)        21.8    64.3    99.1   120.4    18.0   132011  OK
consulta com texto          35.6   118.2   190.4   230.9    30.1   132118  OK
saldos                      18.2    52.9    88.3   101.0    15.4     9338  OK
resumo                      25.9    79.6   121.8   150.0    22.7     6201  OK
OK: p95 <= 300 ms em todas as rotas (RNF-02).
```

- **código 0** = todas as rotas com p95 ≤ limiar; **código 1** = alguma passou (registre os números e avalie a
  otimização antes de ligar a flag); **código 2** = falha de configuração/login/rede/HTTP/limite/prazo.
- p95 é o **posto mais próximo** (nearest-rank) das amostras ordenadas; rota sem amostra nunca aparece como `OK`.
- Opcionais: `FINANCAS_REPETICOES`, `FINANCAS_AQUECIMENTO`, `FINANCAS_LIMIAR_MS`, `FINANCAS_TIMEOUT_MS`,
  `FINANCAS_DEADLINE_MS` (prazo total, padrão 10 min), `FINANCAS_LIMITE_RESPOSTA_KB` (teto do corpo por resposta,
  padrão 2 MiB), `FINANCAS_DATA=AAAA-MM-DD` (data de `/saldos`; omitida = "hoje" do servidor, RN-080),
  `FINANCAS_TEXTO` (padrão `CARGA4.0`, até 100) e `FINANCAS_RELATORIO=<arquivo.json>` (evidência sem token,
  e-mail ou corpo).
- O relatório JSON é gravado com permissão `0600` e contém só host, data/hora, parâmetros e a tabela.
- **`FINANCAS_TEXTO` vai para o `access.log` do servidor:** use sempre um termo **sintético** (o padrão
  `CARGA4.0`), nunca nome, e-mail ou descrição real (R21/S8).

### Segurança embutida

- o script **recusa** o host `organizaai.evox.net.br` (e subdomínios), **recusa** `http://` fora de
  `localhost`, **recusa** URL com caminho/credenciais e **não imprime** token, e-mail, senha ou corpo de
  resposta (só status/caminho em erro e bytes na tabela);
- login e GETs usam **`redirect: 'error'`**: um 3xx derruba a requisição em vez de reenviar a senha/token a outro
  host (S3);
- o corpo de cada resposta tem **teto de bytes** (`Content-Length` e leitura interrompida acima do limite) e a
  execução tem **prazo total** (`FINANCAS_DEADLINE_MS`), para um servidor defeituoso não consumir memória/tempo
  sem fim (S4);
- `?texto=CARGA4.0` é sintético, então o access log do ensaio não recebe dado pessoal (R21);
- a medição não usa `Idempotency-Key` nem escreve nada financeiro — GETs não entram no rate limit (DD-02).

### Autoteste offline

Sem rede e sem credenciais, para conferir a lógica (percentil, veredito geral e por rota, data, validação de alvo
— inclusive produção com ponto final —, redirect, limite de resposta, prazo e rotas):

```bash
node scripts/medir-p95-financas.mjs --autoteste
# autoteste OK (37 asserções).
```

## 5. Limpar a carga

```bash
psql "host=<host-do-ensaio> dbname=<banco> user=organiza_ai_app" \
  -v ON_ERROR_STOP=1 \
  -c "SET carga.ambiente = 'ENSAIO'" \
  -v espaco_id=123 -v usuario_id=45 \
  -f scripts/carga-financas-limpar.sql
```

Remove, **no espaço informado**, os lançamentos `CARGA4.0 %`, as 6 categorias `CARGA4.0 *` e a conta
`CARGA4.0 Conta` (nessa ordem; as FKs `RESTRICT` e o `NOT EXISTS` impedem apagar conta/categoria que ainda tenha
lançamento). **Raiz `CARGA4.0` que tenha subcategoria não é apagada** (o `NOT EXISTS` de filhas evita que a FK
do pai aborte a limpeza inteira — S10): a raiz e a filha ficam, e o restante da carga sai normalmente. Lançamentos
reais do mesmo espaço e a carga de outro espaço **não** são tocados; rodar duas vezes remove 0 e não falha. A
saída traz `lancamentos_removidos`, `categorias_removidas`, `contas_removidas` e a conferência final em 0.
A guarda de ambiente é a mesma da carga (sem `carga.ambiente = 'ENSAIO'`, nada é removido).

Se você apagar a conta de demonstração pela API (`DELETE /api/usuarios/conta`), o espaço e a carga saem em
cascata — a limpeza só é necessária para manter o ensaio com dados de teste controlados.

## 6. Registrar a evidência (checklist §7 / P4)

No `CHECKLIST-RELEASE-4.0.md` §7/P4, registre: commit, data, host do ensaio, `quantidade=10000`,
repetições/aquecimento/limiar e a tabela p50/p95/p99. Decisão da DD-06:

- **p95 ≤ 300 ms em todas as rotas** → P4 atendido para a flag; nada a otimizar;
- **alguma rota acima** → registre o número, abra a tarefa de otimização (índice de busca/`pg_trgm`/`unaccent`,
  consulta única, rever `REPEATABLE READ`) e **não** ligue a flag até a nova medição;
- **`--postgres`/CI**: o job `web-postgres` roda o cenário de carga no PostgreSQL 17; ele prova a ferramenta e
  o consumo das rotas, **não** a latência do ensaio (hardware diferente). Esse cenário **ainda não rodou em
  ambiente algum** (nem local nem no CI): o `--postgres` local aborta em `skipped="0"` porque o Docker/Colima não
  está disponível, então a **primeira execução será no CI** — condição de merge.

## 7. O que esta ferramenta não faz

- Não mede escrita, throughput nem concorrência (o RNF-02 é de latência de leitura com volume).
- Não segue redirect: um 3xx é erro de propósito (a senha/token não pode ir para outro host).
- Não cria índice, migration ou mudança de código: a otimização é tarefa própria, só se a medição pedir
  (DD-06).
- Não roda no `verify-premium.sh` (seria mudança de gate); o teste PG entra no job `web-postgres` existente.
- Não cobre a rota legada depreciada (P1/DD-04) nem as telas do web/app (a latência é da API).
