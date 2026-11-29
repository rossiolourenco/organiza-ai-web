# Decisões — Fase F1 (modo autônomo)

> Registro das decisões tomadas sem humano respondendo (seção "Modo autônomo" do `AGENTS.md`).
> Contexto, opções, escolha e motivo. Ordem cronológica por sub-tarefa.

## F1-T01-api (2026-11-29) — contas financeiras, auditoria e rate limit

### D1 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F1-T01` com API ●, Web ● e Mobile ●; a regra é sub-tarefas por repositório.
- **Opções:** (a) entregar só a API e deixar os clientes para `-web`/`-mobile`; (b) adiantar a tela Angular;
  (c) tentar compartilhar com o app.
- **Escolha:** (a). A spec cobre os três clientes; o roadmap fica 🟨 até as outras partes.
- **Motivo:** mesma regra das F0-T04/T08/T09; adiantar cliente sem a spec da parte `-web` criaria tela sem
  critério e ampliaria o diff; o app vive em outro repositório.

### D2 — `V009__financas_contas.sql` com RLS na mesma migration
- **Contexto:** `MODELO-DE-DADOS.md` já declara `contas_financeiras`; a ARQUITETURA §3 exige RLS na mesma
  migration da tabela (ADR-0006). A F0-T05 deixou a exceção explícita "a RLS das tabelas de negócio entra no
  dono da respectiva tarefa".
- **Opções:** (a) criar a tabela sem RLS e deixar para outra tarefa; (b) criar tabela + `ENABLE`/`FORCE` +
  políticas + `GRANT` na própria V009; (c) editar a V007/V008.
- **Escolha:** (b). A tabela nasce com quatro políticas por `app.espaco_id` (SELECT/INSERT/UPDATE/DELETE),
  `REVOKE TRUNCATE` (não passa pela RLS), `USAGE, SELECT` na sequence e `SELECT` para `organiza_ai_backup` se os
  roles existirem.
- **Motivo:** migrations aplicadas não voltam; a V009 é aditiva e idempotente. Criar a tabela sem política
  repetiria a dívida da F0-T05 e deixaria a Fase 1 com uma tabela "financeira" sem isolamento. Editar V007/V008
  reescreveria migration já publicada (proibido).

### D3 — Contrato das rotas: recurso `contas`, arquivamento como sub-recurso
- **Contexto:** RF-010 pede CRUD; RF-013 pede arquivar; o web de Finanças terá a tela `pages/contas` (ARQUITETURA
  §4). O padrão do projeto usa verbos HTTP e ações explícitas (`/restaurar`, `/definitivo`).
- **Opções:** (a) `PATCH` parcial com campos opcionais; (b) `PUT` de substituição completa + `POST /arquivar` e
  `/desarquivar`; (c) `DELETE` como arquivamento.
- **Escolha:** (b). `GET` (lista), `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}`,
  `POST /{id}/arquivar`, `POST /{id}/desarquivar`.
- **Motivo:** `PUT` completo é o mais simples de validar e de testar (sem ambiguidade de campo ausente × null) e
  o `versao` obrigatório dá o controle otimista real. `DELETE` como arquivamento esconderia a diferença entre
  "não uso mais" e "apagar" e impediria a trilha `EXCLUIR`; ações explícitas seguem o padrão de Tarefas
  (`/restaurar`) e são idempotentes.

### D4 — Dinheiro do saldo inicial: centavos + moeda do espaço
- **Contexto:** ADR-0003 exige centavos + moeda; RN-005 proíbe operar moedas diferentes; `espacos.moeda_padrao`
  é `BRL` e multi-moeda é F4-T03. O modelo de `contas_financeiras` tem `saldo_inicial_centavos BIGINT` (pode ser
  negativo) e `data_saldo_inicial DATE`.
- **Opções:** (a) aceitar qualquer moeda do enum; (b) aceitar `moeda` opcional e exigir igual ao espaço;
  (c) não aceitar `moeda` no request.
- **Escolha:** (b). A resposta sempre devolve `saldoInicialCentavos` + `moeda`; o request pode omitir (assume a do
  espaço) e, se enviar outra, recebe 422 `MOEDA_INCOMPATIVEL` (exceção já existente da F0-T07).
- **Motivo:** o cliente do F0-T08 coleta e exibe dinheiro com moeda; recusar o campo obrigaria o web/app a
  conhecer `espacos.moeda_padrao` antes de montar o formulário. Exigir igualdade mantém uma moeda por espaço até
  a F4 e impede um valor "USD" gravado num espaço BRL (cálculo de saldo quebraria na F1-T05). O saldo inicial
  aceita negativo porque o modelo e a RN-010 permitem (conta no cheque especial).

### D5 — Tipos, limites e unicidade da conta
- **Contexto:** o `MODELO-DE-DADOS.md` fixa `nome VARCHAR(80)`, `tipo` com cinco valores e "cor, icone" sem
  tamanho; não define unicidade de nome.
- **Escolha:** `tipo` como enum `TipoConta` (`CORRENTE`, `POUPANCA`, `CARTEIRA`, `INVESTIMENTO`, `OUTRA`);
  `cor VARCHAR(7)` no formato `#RRGGBB` (o mesmo das categorias de Tarefas), `icone VARCHAR(40)`; **sem** unique
  de nome.
- **Motivo:** enum mantém o `CHECK` do banco e o DTO alinhados e evita string livre no domínio; 7 caracteres é o
  formato que o web já usa para cor. Um unique `(espaco_id, nome)` não está no modelo e impediria duas contas
  legitimamente homônimas (ex.: "Conta corrente" em bancos diferentes sem apelido); o cliente desempata pelo id.
  Se o produto quiser unicidade, é migration aditiva com regra explícita.

### D6 — Concorrência: `versao` obrigatória no `PUT` e 409
- **Contexto:** RN-103 exige `@Version` em entidade editável e 409 `CONFLITO_CONCORRENCIA` na segunda gravação;
  a ARQUITETURA §3 registrou que a F1 adota o mecanismo e o testa na tarefa que cria a entidade.
- **Opções:** (a) confiar só no `@Version` do JPA (o `PUT` lê e grava na mesma transação — duas requisições
  sequenciais não conflitam); (b) exigir a `versao` no corpo e comparar, além de manter o `@Version` para a
  corrida real; (c) `ETag`/`If-Match`.
- **Escolha:** (b): `versao` obrigatório no `PUT`; divergência → 409 antes de gravar; a corrida entre duas
  transações é pega pelo `OptimisticLockingFailureException` do `@Version` no `saveAndFlush` e traduzida para o
  mesmo 409. Arquivar/desarquivar não pedem versão, mas também usam `saveAndFlush` (edição concorrente vira 409
  em vez de "desarquivar" silencioso).
- **Motivo:** (a) não protege o caso comum de duas abas (as duas leem a versão atual e a última sobrescreve);
  (c) muda o contrato de erro do projeto e complica os clientes. A versão no corpo é explícita, testável e
  obriga o cliente a recarregar antes de editar, que é o comportamento de Tarefas/`.planejamento.versao`.

### D7 — Conta arquivada: sem edição, com leitura/desarquivamento/exclusão
- **Contexto:** RF-013 "arquivar conta (some das listas, mantém histórico)"; nada no modelo diz que a conta
  arquivada é somente leitura.
- **Opções:** (a) permitir editar arquivada; (b) bloquear edição com 409 `CONTA_ARQUIVADA` até desarquivar;
  (c) bloquear qualquer operação.
- **Escolha:** (b). `GET`, arquivar/desarquivar e `DELETE` continuam permitidos; `PUT` responde 409
  `CONTA_ARQUIVADA`.
- **Motivo:** "mantém histórico" implica que o registro não deve mudar por engano; desarquivar é um passo
  explícito e barato. (a) transformaria o arquivamento em mero filtro, sem semântica; (c) impediria corrigir um
  erro de arquivamento. A trilha registra o arquivamento como `ALTERAR`.

### D8 — Auditoria: escritor único via JDBC, snapshots JSON
- **Contexto:** a F0-T07 entregou a tabela append-only e registrou que `AuditoriaFinanceiraService.registrar`
  entra na F1-T01, junto do primeiro serviço que cria/altera registro (ADR-0008).
- **Opções:** (a) entidade JPA para a trilha; (b) `JdbcTemplate` com JSON serializado e cast por dialeto;
  (c) trigger no banco.
- **Escolha:** (b). `AuditoriaFinanceiraService.registrar(usuarioId, espacoId, entidade, entidadeId, operacao,
  antes, depois)` grava `espaco_id`, `ator_usuario_id`, `entidade`, `entidade_id`, `operacao`, `antes`/`depois`
  (snapshot `Map`), IP e user-agent via `RequisicaoInfo` (já limitados a 45/255). No PostgreSQL
  `cast(? as jsonb)`; no H2 o espelho da V008 é textual. `entidade` = `CONTA_FINANCEIRA`, operação `CRIAR`,
  `ALTERAR` (edição e arquivamento) ou `EXCLUIR`.
- **Motivo:** a trilha é append-only por privilégio e a aplicação não tem UPDATE/DELETE; mapear entidade
  convidaria a `save`/`delete` e quebraria a invariante. O padrão JDBC + `DialetoBanco` já existe na idempotência.
  Trigger no banco exigiria função/PLpgSQL na migration e não teria como distinguir antes/depois no H2.

### D9 — Replay com headers: `Location` no envelope da idempotência
- **Contexto:** a F0-T07 registrou que "quando a primeira criação real devolver headers próprios (ex.: Location),
  eles precisam entrar no envelope para o replay ser idêntico (F1-T01)". O `POST` desta tarefa devolve 201 +
  `Location`.
- **Opções:** (a) não devolver `Location` e manter o envelope como está; (b) acrescentar `headers` opcional ao
  envelope (`{"status","corpo","headers"}`), com leitura retrocompatível; (c) coluna nova no banco.
- **Escolha:** (b). O `Location` é calculado a partir do recurso criado; o envelope grava
  `{"Location":"/api/financas/contas/42"}`. Linhas antigas (sem `headers`) continuam legíveis com mapa vazio.
  Só nomes de header `[A-Za-z0-9-]+` e valores sem CR/LF são aceitos, com teto de 1024 caracteres. O
  `CorsConfig` passa a expor `Location` e `Retry-After` (`Access-Control-Expose-Headers`) para o JS do web ler os
  dois headers do contrato; é aditivo e não muda nenhuma rota existente.
- **Motivo:** (a) piora o contrato REST e a F0-T07 já tinha previsto o ponto; (c) altera o modelo documentado sem
  necessidade (a coluna `resposta JSONB` já comporta). A validação do nome/valor evita injeção de header caso um
  serviço futuro passe um valor derivado de entrada.

### D10 — Expurgo de `chaves_idempotencia` (24 h) no contexto do espaço, sem job
- **Contexto:** R9 do threat model ("expurgo após 24 h, **no contexto do espaço**, com teste") e RN-100 (a chave
  é guardada por 24 h no mínimo). A RLS de `chaves_idempotencia` só permite DELETE com `app.espaco_id`; um job
  global precisaria de um contexto privilegiado novo (usuário falso ou `set_config` sem guard).
- **Opções:** (a) `@Scheduled` varrendo espaços com contexto privilegiado; (b) `DELETE` oportunista na mesma
  transação em que uma chave nova do espaço é gravada; (c) expurgo manual no runbook.
- **Escolha:** (b), em `TransacoesIdempotencia.executar` após o `INSERT`: `DELETE ... WHERE espaco_id = ? AND
  criado_em < ?` (corte de 24 h, `OffsetDateTime` UTC). O corte é feito no relógio do servidor.
- **Motivo:** (a) exigiria enfraquecer o `ContextoEspacoRls` (que não aceita espaço sem dono/associação) e um
  job com privilégio para todas as tabelas — decisão de segurança grande para uma tarefa de CRUD; (c) deixa dado
  financeiro indefinidamente. (b) é exatamente "no contexto do espaço", não cria caminho privilegiado e roda no
  gate rápido. Efeito colateral aceito e documentado: um espaço sem novas escritas mantém as chaves antigas até a
  próxima escrita (dado do próprio usuário, inacessível a outros; a retenção da trilha é F3-T07).

### D11 — Rate limit em memória: 60 escritas/min por conta
- **Contexto:** DD-02 (decisão do dono): 60 escritas por minuto por conta, contador em memória, sem dependência,
  429 Problem Details `MUITAS_REQUISICOES` com `Retry-After`, leituras fora do limite.
- **Opções:** (a) filtro servlet; (b) `HandlerInterceptor` em `/api/financas/**` registrado depois do guard da
  flag; (c) dentro de cada controller.
- **Escolha:** (b). `LimiteEscritasFinancas` mantém `ConcurrentHashMap<usuarioId, Janela(inicio, contagem)>` com
  janela fixa de 60 s; métodos diferentes de GET/HEAD/OPTIONS contam. Sem usuário autenticado não conta (o
  `AutorizacaoFilter` já respondeu 401 antes do MVC). Limite configurável por
  `app.financas.limite-escritas-por-minuto` (padrão 60, falha o boot se ≤ 0) para o ensaio/teste.
  Limpeza oportunista de janelas expiradas a cada 256 verificações para o mapa não crescer sem limite.
- **Motivo:** (a) precisaria de ordem garantida depois do `AutorizacaoFilter` e de um path check; o interceptor
  roda depois da autenticação e depois do guard da flag (registro na ordem), então 404 (flag) e 401 (sessão)
  vencem o 429. (c) espalharia a regra por todos os controllers. Janela fixa é o algoritmo mais simples que
  atende DD-02; janela deslizante exigiria guardar cada requisição e memória/CPU maiores.

### D12 — 405/415 com a flag desligada: resolver do módulo, sem tocar no núcleo
- **Contexto:** o guard é `HandlerInterceptor` e só roda quando há handler; `POST /api/financas/espaco` (rota só
  GET) e mídia inválida são decididos no `RequestMappingHandlerMapping`, antes do interceptor — vazam 405/415
  (R7). As opções registradas na F0 eram `@ConditionalOnProperty` nos controllers ou filtro depois do
  `AutorizacaoFilter`.
- **Opções:** (a) `@ConditionalOnProperty` nos controllers; (b) filtro servlet com ordem explícita; (c) um
  `HandlerExceptionResolver` do módulo, adicionado ao início da lista por
  `WebMvcConfigurer.extendHandlerExceptionResolvers`, que só responde quando a flag está desligada e a URI é
  financeira, devolvendo `null` nos demais casos.
- **Escolha:** (c). O resolver intercepta apenas `HttpRequestMethodNotSupportedException` e
  `HttpMediaTypeNotSupportedException`; com a flag ligada devolve `null` e o `ErrosApi` responde 405/415 com os
  headers `Allow`/`Accept` como hoje. O guard (`ModuloFinancasInterceptor`) continua como defesa para handlers
  mapeados. O 404 é escrito pelo mesmo helper (`FinancasDesligado`), garantindo corpo/`Content-Type` idênticos.
- **Motivo:** (a) não funciona no cenário real: sem handler, o `ResourceHttpRequestHandler` responde 405 a POST
  em qualquer path não mapeado (inclusive `/api/financas/**`), então o vazamento continuaria; (b) depende de
  ordem entre filtros beans (o `AutorizacaoFilter` não tem `@Order`), e um erro de ordem faria o guard rodar antes
  do 401, mudando o contrato de autenticação. (c) preserva 401 → 404/405/415, não altera controllers nem o
  núcleo e é testável nos dois estados.

### D13 — Testes sem Docker: schema do Hibernate no H2, cascade de conta no PostgreSQL
- **Contexto:** `ddl-auto=create` no perfil local cria as tabelas das entidades; a V009 tem `DO $$`/RLS/`GRANT`
  que o H2 não roda. O mapeamento do projeto usa `Long` para FKs (sem `@ManyToOne`), então o H2 não cria a FK
  `ON DELETE CASCADE` de `contas_financeiras`.
- **Opções:** (a) espelho H2 da V009 + `@Sql`, como a V008; (b) usar o schema do Hibernate para
  `contas_financeiras` + espelho só da V008 (trilha/chaves); (c) `@ManyToOne` só para gerar a FK no H2.
- **Escolha:** (b) + guardas estáticas. `ContasFinanceirasMapeamentoTests` assere os tipos JDBC esperados
  (`CHAR`, `VARCHAR`, `DATE`, `TIMESTAMP_WITH_TIMEZONE`, `BIGINT`, `INTEGER`) e o DDL da V009;
  `ContasBaseTests` confere colunas, índice, RLS/políticas, `GRANT`s, lista de startup, initdb e ausência de
  DDL destrutivo. O cascade da conta financeira na exclusão de conta é testado no `PostgresIntegrationTests`
  (FK real) e o da trilha (espelho H2 tem FK) no teste rápido.
- **Motivo:** (a) duplicaria o DDL de uma tabela que o Hibernate já cria e poderia divergir em silêncio (sem o
  teste de colunas de `IdempotenciaBaseTests`); (c) quebra o padrão de mapeamento do projeto (Long, sem
  `@ManyToOne`, D27) só para o teste. O H2 sem FK é um artefato conhecido do banco de teste; a paridade real é
  validada no gate `--postgres`/CI, como nas F0-T05/T06/T07.

### D14 — Erros e códigos públicos
- **Contexto:** ADR-0007 (Problem Details com `message`/`code`); a idempotência e as moedas já têm códigos.
- **Escolha:** 404 `NAO_ENCONTRADO` ("Conta não encontrada." — indistinguível de inexistente/outro espaço);
  409 `CONTA_ARQUIVADA`; 409 `CONFLITO_CONCORRENCIA`; 422 `MOEDA_INCOMPATIVEL` (reuso); 400 `DADOS_INVALIDOS`
  (Bean Validation), `REQUISICAO_INVALIDA` (JSON malformado/query), `CHAVE_IDEMPOTENCIA_INVALIDA`;
  429 `MUITAS_REQUISICOES`. Nenhum status/erro existente muda.
- **Motivo:** os três códigos novos são específicos e não colidem com os do núcleo; 404 sem detalhe impede
  enumeração de contas de outros espaços; 409 (e não 422) para versão vencida segue RN-103/Tarefas.

### D15 — Exclusão versus arquivamento e o futuro da FK de lançamentos
- **Contexto:** RF-010 pede CRUD (inclui excluir) e RF-013 pede arquivar, mas `lancamentos.conta_id` (F1-T03)
  vai referenciar a conta; excluir uma conta com lançamentos quebraria saldo/histórico.
- **Escolha:** nesta tarefa `DELETE` exclui de fato (não há lançamentos). A F1-T03 nasce com
  `lancamentos.conta_id` FK `ON DELETE RESTRICT` e a exclusão passa a responder 409 quando houver lançamento,
  com o arquivamento como caminho; pendência registrada no fim deste arquivo e na spec (RC-05).
- **Motivo:** bloquear a exclusão agora inventaria uma regra sem dado que a justifique; deixar a FK em
  `CASCADE` na F1-T03 apagaria histórico financeiro (violação da ADR-0008). `RESTRICT` + arquivamento é o
  caminho que o modelo já sugere (`arquivado_em` "não é exclusão").

### D16 — Confirmação da tarefa anterior ao ler o estado
- **Contexto:** a Fase 0 registrou pendências que esta tarefa fecha (R9, R7, replay com headers, moeda do
  espaço, lista de startup e teste de isolamento da tabela nova).
- **Escolha:** todas estão implementadas nesta entrega; o que não é desta tarefa continua registrado (R2/R3/R4,
  expurgo de PII da trilha em DD-03/F1-T03, retenção F3-T07, rate limit distribuído).
- **Motivo:** não deixar dívida sem dono; o threat model é atualizado com o novo status e a fase das pendências.

### D17 — Sem fórmula financeira nova: teste de propriedades não se aplica
- **Contexto:** a salvaguarda do modo autônomo pede teste baseado em propriedades em cálculo financeiro. A F1-T01
  guarda o saldo inicial em centavos e valida a moeda do espaço, mas **não soma, divide, parcela ou rateia** nada
  (saldo realizado/previsto é F1-T05; parcelamento é F2-T04).
- **Escolha:** nenhum laço de propriedades novo; os limites de representação (negativo, zero, `BIGINT`) e a
  igualdade de moeda são cobertos por testes de contrato/HTTP (`saldoInicialAceitaNegativoEZero`,
  `moedaDivergenteFalha`), e os tipos do mapeamento por `ContasFinanceirasMapeamentoTests`.
- **Motivo:** um teste de propriedades sobre "não há cálculo" testaria o próprio `long`; a regra de dinheiro desta
  tarefa é armazenamento/contrato. O teste de propriedades existente (`DinheiroTests`, 3.000 casos) continua sendo
  a prova do cálculo financeiro do módulo e roda no mesmo gate.

## Correções da revisão/auditoria da F1-T01-api (rodada 1)

### D18 — Centavos estritamente inteiros na borda (sem coerção do Jackson)
- **Contexto:** o campo `saldoInicialCentavos` era `Long`; o Jackson convertia `1234.56` em `1234` (truncando) e
  aceitava `"1234"` como string. O hash de idempotência era calculado depois dessa coerção: a mesma chave enviada
  com `1234.56` e depois com `1234` podia virar replay do valor truncado (RN-100).
- **Opções:** (a) desligar `ACCEPT_FLOAT_AS_INT`/coerção de escalares no `JsonMapper` global; (b) ler o campo como
  `JsonNode` e validar com uma constraint específica antes do hash; (c) deserializador customizado por campo.
- **Escolha:** (b). `ContaFinanceiraCriacaoRequest`/`ContaFinanceiraAtualizacaoRequest` usam `JsonNode` +
  `@CentavosInteiros` (validador que exige `isIntegralNumber()` e `canConvertToLong()`); o serviço tem o mesmo
  guard (`ValorInvalidoException`) para chamadas internas. `1234.56`, `1234.0`, `"1234"`, `null` explícito e
  inteiro fora do `long` são 400 `DADOS_INVALIDOS`; `Long.MAX_VALUE`/`MIN_VALUE` passam.
- **Motivo:** é dirigido ao campo monetário, não muda a coerção dos demais inteiros da API (Tarefas/Admin) e o hash
  só é calculado quando o valor já é válido; o 400 com `errors[].campo` é melhor que o 400 genérico de binding.
  Coberto por `saldoNaoInteiroEh400`/`saldoLongMaxMinPreservados`.

### D19 — `nome` sem controle/HTML e `icone` como slug
- **Contexto:** `nome` era texto livre (até 80) e `icone` qualquer texto até 40; um `<`/controle no nome ou um
  ícone arbitrário não são necessários para o produto e ampliam a superfície de spoofing/HTML no cliente.
- **Opções:** (a) manter texto livre; (b) `nome` sem caracteres de controle nem `<`/`>` (acentos preservados) e
  `icone` slug `[a-z0-9-]` (1–40); (c) proibir todo caractere não alfanumérico no nome.
- **Escolha:** (b), no DTO e no serviço (defesa em profundidade); `icone` vazio/nulo continua aceito e vira nulo.
  **Reforçado em D24** (invisíveis `Cf`/`Cs`/`Co`, ao menos uma letra/número e NFC).
- **Motivo:** mantém nomes reais em pt-BR (acentos, espaços, `&`, apóstrofo) e remove só o que não tem uso legítimo;
  o slug é o formato que os clientes usarão para escolher o ícone. Contrato registrado na spec (RC-03/§8.2) e
  coberto por `nomeComCaractereInvalidoEh400`/`iconeInvalidoEh400`.

### D20 — `PUT` aceita `moeda` igual e rejeita divergente (422)
- **Contexto:** a spec publicada promete 422 `MOEDA_INCOMPATIVEL` no `PUT`, mas o DTO de atualização não tinha
  `moeda`; a moeda da conta é a do espaço e é imutável até a F4-T03.
- **Opções:** (a) remover a promessa da spec e documentar o campo como ignorado; (b) aceitar `moeda` opcional,
  igual à da conta, e recusar divergente com 422.
- **Escolha:** (b). O DTO ganhou `moeda` opcional (`[A-Z]{3}`) e o serviço compara com `conta.getMoeda()` antes do
  `@Version`; igual segue, divergente é `MoedaIncompativelException` (422).
- **Motivo:** é a opção que menos muda o contrato já publicado (a spec já tinha o 422), é retrocompatível (campo
  opcional) e dá ao cliente uma resposta clara em vez de ignorar o valor em silêncio. Coberto por
  `putMoedaIgualAceitaEDivergenteRejeita`/`moedaForaDoFormatoEh400`.

### D21 — `DELETE` concorrente vira 409, não 500
- **Contexto:** `excluir` fazia `delete` + `flush`; se outra transação alterasse/excluísse a conta entre o
  carregamento e o flush, o `@Version` lançava `OptimisticLockingFailureException` e o `ErrosApi` devolvia 500.
- **Opções:** (a) capturar e devolver 409 `CONFLITO_CONCORRENCIA`; (b) reler e devolver 404.
- **Escolha:** (a), igual ao `gravar` de PUT/arquivamento. Testes: caso determinístico (repositório lança no
  `delete`) e duas transações reais com barreira (uma 204, a outra 409, sem 500).
- **Motivo:** consistência de contrato com as demais escritas; 404 esconderia que a conta existia para a outra
  transação e dificultaria o cliente decidir entre recarregar e considerar excluída. A conta só sai uma vez e a
  trilha `EXCLUIR` é da vencedora.

### D22 — Documentação honesta: ordem de deploy, CAs PG e escopo do payload
- **Contexto:** a revisão apontou (i) a janela de deploy invertida (backend antes da V009 com `ddl-auto=validate`);
  (ii) o threat model marcando "limite de payload/parcelas" como feito; (iii) CA11/CA12 marcados `[x]` sem
  `--postgres`; (iv) referências D1–D15/D16/D17 divergentes.
- **Escolha:** V006/V008/V009 **antes** do jar 4.0 e só a V007 depois do backend novo (runbooks §3.1 e README);
  T1 atualizado (cascata testada, decisão do espaço compartilhado na F4); o item de 429 fica separado do limite de
  payload/teto de parcelas, que são **F1-T03**; CA11/CA12 marcados como **pendentes de CI/Docker**
  (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`); D1–D22 unificado em spec/roadmap/PROGRESS.
- **Motivo:** documentação não pode afirmar evidência que não existe nem inverter a ordem que o `validate` exige;
  a F1-T03 é a dona do lançamento e do seu limite de entrada.

## Correções da revisão/auditoria da F1-T01-api (rodada 2)

### D23 — `dataSaldoInicial` restrita ao ano 0001–9999
- **Contexto:** o campo é `LocalDate` e o Jackson aceita o formato estendido (`+999999999-12-31` →
  `LocalDate.MAX`). O PostgreSQL recusa com `22008` e o `ErrosApi` genérico traduz a violação de integridade em
  409 "duplicado", um erro enganoso para uma entrada inválida; os clientes só produzem `AAAA-MM-DD`.
- **Opções:** (a) deixar o banco recusar e mapear `22008` para 400; (b) validar a faixa na borda com constraint
  própria; (c) trocar o campo por `String` e parsear manualmente.
- **Escolha:** (b). `@DataCalendarioIso` (novo, no pacote `financas.dto`) exige ano entre 1 e 9999 no POST e no
  PUT; `0001-01-01` e `9999-12-31` são aceitos e `+999999999-12-31` é 400 `DADOS_INVALIDOS` com
  `errors[].campo = dataSaldoInicial`, antes de qualquer efeito.
- **Motivo:** o contrato publicado é `AAAA-MM-DD` (DATE civil); validar na borda mantém o erro de entrada como
  400 com campo, sem depender do código SQL do banco e sem mudar o tipo do DTO. (a) exigiria um handler novo no
  núcleo para um caso que a validação declarativa já cobre; (c) perderia o parsing ISO do Jackson e duplicaria a
  regra no serviço. Coberto por `dataSaldoInicialForaDaFaixaEh400`/`dataSaldoInicialNosLimitesIsoEhAceita`.

### D24 — `nome` sem invisíveis, com conteúdo real e normalizado em NFC
- **Contexto:** a negativa de D19 (`[^\p{Cntrl}<>]*`) deixava passar `\p{Cf}` (zero-width/bidi, como U+202E),
  `\p{Cs}` (par substituto solto) e `\p{Co}`; um nome só de NBSP (U+00A0) é visualmente vazio e passava por
  `@NotBlank`/`strip()`. O cliente pode enviar a mesma palavra em NFD e o banco guardaria duas formas.
- **Opções:** (a) manter e confiar no cliente; (b) acrescentar as categorias invisíveis à negativa, exigir ao
  menos uma letra/número e normalizar NFC no serviço; (c) restringir o nome a `[A-Za-z0-9 ]`.
- **Escolha:** (b). Negativa `[^\p{Cntrl}\p{Cf}\p{Cs}\p{Co}<>]`, lookahead `(?=.*[\p{L}\p{N}])` no DTO e a mesma
  checagem no serviço (defesa em profundidade), com `Normalizer.normalize(nome, NFC)` antes do `strip()`. As
  mensagens continuam estáticas (não ecoam a entrada). Testes: U+202E e NBSP puro → 400; acento e NFD → 201 com
  o nome em NFC.
- **Motivo:** mantém nomes reais em pt-BR (acentos, espaços, `&`, apóstrofo, emoji fora de uso privado) e remove
  o que permite spoofing visual ou nome vazio. (c) quebraria nomes legítimos; (a) deixa a decisão de segurança no
  cliente. A normalização no serviço garante uma única forma no banco independentemente do teclado do cliente.

### D25 — Defesa em profundidade do serviço com `ValorInvalidoException`/`ErroCampo`
- **Contexto:** as validações de `nome`/`tipo`/`icone` (e o guard de centavos) no serviço lançavam
  `IllegalArgumentException`; o `ErrosApi` do núcleo devolvia 400 `REQUISICAO_INVALIDA` sem `errors[]`, diferente
  do contrato de borda (400 `DADOS_INVALIDOS` com campo). Chamada interna (F1-T03/importação) veria um formato
  de erro diferente do HTTP.
- **Opções:** (a) manter a exceção do núcleo; (b) `ValorInvalidoException` com lista de `ErroCampo`, já
  serializada pelo `ErrosFinancasApi`; (c) um handler novo só para o serviço.
- **Escolha:** (b). `ValorInvalidoException` ganhou o construtor `(mensagem, List<ErroCampo>)` (o de uma mensagem
  continua igual) e o serviço usa um helper `valorInvalido(campo, mensagem)` em `nome`, `tipo`, `icone`, data e
  centavos; a faixa de `dataSaldoInicial` também é revalidada (defesa em profundidade de D23).
- **Motivo:** mantém um único contrato de erro do módulo (ADR-0007) sem tocar no núcleo nem nos erros de Tarefas,
  e o campo aparece no `errors[]` também para chamadas internas. Coberto por `ErrosFinancasDominioTests`.

## Pendências registradas para a Fase 1/release (F1-T01)

- **Exclusão de conta com lançamentos (F1-T03):** hoje `DELETE /api/financas/contas/{id}` apaga qualquer conta
  (inclusive arquivada). Quando `lancamentos.conta_id` existir, a FK deve ser `ON DELETE RESTRICT` e a exclusão com
  histórico deve responder 409, com arquivamento como caminho (RC-05/D15).
- **Cascade de contas no H2:** o mapeamento usa `Long` (padrão do projeto), então o H2 de teste não cria a FK
  `ON DELETE CASCADE` de `contas_financeiras`; o cascade é provado no `PostgresIntegrationTests` (PG) e a trilha no
  teste rápido. Se o produto quiser a FK no H2, é migrar o mapeamento para `@ManyToOne` em tarefa própria.
- **Rate limit de uma instância:** contador em memória (DD-02); com mais de uma instância o limite é por instância.
  Contador distribuído/lock é decisão futura (antes da F2-T05 ou no ADR de multi-instância).
- **`--postgres` pendente no CI:** o gate executa **27 testes** de `PostgresIntegrationTests` (fluxo de contas com
  `Location`/replay/409/arquivamento/cascade e o cenário de RLS `contasFinanceirasPorEspaco`) e todos ficam
  ignorados neste ambiente (Ryuk/Colima). Rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker (job
  `web-postgres`) antes do PR da fase: é a única evidência de `ddl-auto=validate` da V009, das políticas/`FORCE` e
  do cascade em PostgreSQL 17.
- **Limite de payload (F1-T03):** a F1-T01 limita as escritas por conta (DD-02) e valida os inteiros de dinheiro,
  mas não impõe tamanho máximo de corpo/descrição; o limite de payload e o teto de parcelas entram com o lançamento
  (F1-T03), quando a descrição/parcela existir.
- **Ordem da janela de deploy (D22):** V006/V008/V009 antes do jar 4.0 e somente a V007 depois do backend novo; se
  o deploy for feito na ordem antiga, o `ddl-auto=validate` impede a subida do jar com `ContaFinanceira`.
- **R5 — `X-Forwarded-For` (F1-T10):** a trilha passou a gravar IP/UA via `RequisicaoInfo`; o hardening do Nginx
  (`real_ip`/`X-Real-IP`) segue no checklist de release.
- **R2/DD-03 — PII da trilha (F1-T03):** expurgo de IP/UA após 6 meses, com `@Scheduled` e teste; a cascata já tem
  teste e a decisão do espaço compartilhado é F4-T01.
- **Guarda estática de log financeiro (F1-T03):** quando a trilha passar a gravar descrição de lançamento, criar a
  guarda que reprove log de valor/descrição/e-mail.
- **Teto de parcelas (F1-T03):** regra de borda do lançamento parcelado; o domínio não impõe teto (ADR-0009).
- **Web/Mobile:** `F1-T01-web` e `F1-T01-mobile` precisam consumir o contrato (lista ativas/arquivadas, formulário com
  campo de dinheiro em centavos, `versao` obrigatória no `PUT`, `Idempotency-Key` por envio, `Location` e 429 com
  `Retry-After`).
