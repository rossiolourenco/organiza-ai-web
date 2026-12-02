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

## F1-T01-web (2026-11-29) — tela de contas, idempotência por envio e sinal do saldo

### D26 — Escopo: só a parte `-web`
- **Contexto:** a `-api` foi entregue em 2026-11-29 e a spec cobre Web/Mobile; a tarefa do roadmap fica 🟨 até todas as
  partes.
- **Opções:** (a) entregar só o Angular; (b) adiantar o app; (c) mudar o contrato para simplificar a tela.
- **Escolha:** (a). `-mobile` continua pendente e nenhuma rota/DTO da API mudou.
- **Motivo:** a regra é uma sub-tarefa por repositório (D1); o app vive no `organiza-ai` e a spec
  `docs/specs/F1-T01-contas-financeiras.md` §8 é a fonte do contrato para os dois clientes.

### D27 — `/financas` passa a abrir a tela de contas
- **Contexto:** a F0-T04 deixou `/financas` com a casca honesta "as telas de negócio chegam na Fase 1"; a F1-T01 é a
  primeira tela real. O seletor de módulo e a bottom nav navegam para `/financas`.
- **Opções:** (a) manter a casca em `/financas` e expor `/financas/contas` por link; (b) `/financas` redirecionar para
  `contas`; (c) mudar o seletor para apontar direto a `/financas/contas`.
- **Escolha:** (b): `{ path: "", pathMatch: "full", redirectTo: "contas" }` e `{ path: "contas", component:
  ContasComponent }`. A casca `financas-placeholder` fica **sem rota** (remoção do arquivo bloqueada no shell do modo
  autônomo — pendência de limpeza para o dono) e o `financas.routes.spec.ts` passou a provar o redirecionamento e a
  tela com a flag ligada, mantendo o cenário da flag desligada → `/home`.
- **Motivo:** é a opção que menos muda o shell (o seletor e a bottom nav continuam apontando para o módulo) e não
  deixa o usuário numa página que diz que não há telas quando há. (c) quebraria o "módulo = `/financas`" e o
  `moduloAtivo` do seletor; (a) exige um clique extra e mantém uma tela morta.

### D28 — Lista única com `incluirArquivadas=true` e grupos no cliente
- **Contexto:** RF-03 lista ativas por padrão e `incluirArquivadas=true` inclui as arquivadas; RF-08 diz que a
  arquivada some da lista padrão, mantém histórico e não é editável. A tela precisa mostrar as duas.
- **Opções:** (a) duas requisições (padrão + arquivadas); (b) uma requisição com `incluirArquivadas=true` e grupos
  "Ativas"/"Arquivadas"; (c) só ativas com um filtro que recarrega.
- **Escolha:** (b). A ordem do servidor (nome) é preservada em cada grupo; recarregar a lista depois de cada escrita
  mantém o servidor como fonte da verdade (ordenação e campos derivados).
- **Motivo:** uma chamada a menos, sem estado de filtro; o grupo de arquivadas é o "histórico" com ações de
  desarquivar/excluir e sem editar (D7 da API). A recarga pós-escrita evita divergência de ordenação/`versao`.

### D29 — `Idempotency-Key` por envio, com retentativa segura
- **Contexto:** RN-100 exige a chave na criação e o replay devolve o mesmo 201/corpo/`Location`; a mesma chave com
  conteúdo diferente é 422. Um duplo clique não pode duplicar a conta, mas um erro de rede pode ter criado a conta no
  servidor.
- **Opções:** (a) chave nova a cada clique; (b) chave por envio do formulário, reaproveitada em retentativa;
  (c) chave fixa pela vida do formulário.
- **Escolha:** (b). `chaveIdempotencia()` (`crypto.randomUUID()` com fallback para `Date` + aleatório) é gerada na
  primeira submissão, guardada com uma impressão do payload e **reusada** enquanto o payload não muda; é descartada
  após sucesso. O botão fica desabilitado durante o envio.
- **Motivo:** (a) transforma uma resposta perdida em conta duplicada; (c) devolve 422 quando o usuário corrige um
  campo depois de um erro. A impressão do payload garante que dado alterado use chave nova (nunca replay de conteúdo
  velho).

### D30 — `PUT` sem `moeda` e com a `versao` lida
- **Contexto:** RC-04 trata o `PUT` como substituição completa + `versao`; `moeda` é opcional e só pode ser igual à da
  conta (D20 da API). A moeda é a do espaço e não há seletor de moeda até a Fase 4.
- **Escolha:** o corpo envia nome, tipo, saldo, data, cor, ícone e `versao`; **não** envia `moeda`. A exibição do
  campo usa `contaEditando.moeda` (ou a primeira conta/BRL na criação) via `normalizarMoeda`.
- **Motivo:** omitir é permitido pelo contrato, elimina a chance de 422 `MOEDA_INCOMPATIVEL` por divergência de
  configuração e mantém uma moeda por espaço. Enviar o valor igual não acrescentaria garantia.

### D31 — Saldo inicial negativo: controle de sinal explícito na tela
- **Contexto:** a API aceita `saldoInicialCentavos` negativo (RN-010, conta com cheque especial), mas o
  `app-campo-dinheiro` da F0-T08 coleta **somente valor não negativo** (RC-03) e o `lerCentavos` rejeita sinal.
  Alterar o componente da F0-T08 arriscaria 16 testes e o contrato já aprovado.
- **Opções:** (a) ensinar o campo a aceitar `-`; (b) checkbox "Saldo inicial negativo" + magnitude no campo e prévia
  assinada; (c) não permitir negativo no web.
- **Escolha:** (b). A tela trabalha com `Math.abs(conta.saldoInicialCentavos)` no campo, o checkbox guarda o sinal e
  uma prévia (`Saldo informado: -R$ 50,00`) mostra o valor que será enviado; no salvar, `magnitude > 0 && negativo`
  vira `-magnitude`. O campo da F0-T08 não mudou.
- **Motivo:** (a) mexe num componente compartilhado e na UX de digitação (ambiguidade entre `-` e o valor em centavos)
  por um caso de uso; (c) violaria RF-011/RN-010 e impediria editar uma conta negativa criada pelo app/API — pior,
  uma edição pelo web converteria o saldo em positivo em silêncio. A prévia deixa o sinal explícito e acessível (não
  depende só de cor).

### D32 — Conflito (409), conta arquivada e conta excluída: recarregar e sair da edição
- **Contexto:** versão vencida (`CONFLITO_CONCORRENCIA`) e `PUT` em conta arquivada (`CONTA_ARQUIVADA`) são 409; uma
  conta excluída em outra aba/sessão responde 404. Em todos os casos a `versao` (ou o próprio registro) no formulário
  já não existe no servidor e uma nova tentativa falharia.
- **Escolha:** mostrar a mensagem do servidor, recarregar a lista e **encerrar a edição** (formulário volta ao padrão)
  em 409 **e em 404**. Em arquivar/desarquivar/excluir, o mesmo tratamento só ocorre para a conta afetada.
- **Motivo:** manter o formulário com a versão velha só repetiria o erro; recarregar dá ao usuário o estado atual e
  ele reabre a conta com a versão nova. A mensagem recomendada pelo servidor ("Recarregue e tente novamente") é
  exatamente o que a tela faz. No 404, o formulário de uma conta que não existe mais não pode continuar oferecendo
  "Salvar alterações".

### D33 — Validação de UX espelhando a borda e erros por campo do Problem Details
- **Contexto:** o contrato valida nome (80, sem controle/invisíveis/`<`/`>`, ao menos uma letra/número), tipo, centavos
  inteiros, data `AAAA-MM-DD` no ano 0001–9999, cor `#RRGGBB` e ícone slug; a F0-T08 deixou registrado que a F1-T01
  deve tratar `controle.invalid` antes de enviar.
- **Escolha:** validadores locais (required, maxLength 80, `NOME_VALIDO`, `centavosInteiros`, `dataCalendario`) +
  bloqueio de envio com `form.invalid` (`markAllAsTouched` e mensagem) + exibição dos `errors[]` do servidor nos
  campos `nome`, `tipo`, `saldoInicialCentavos`, `dataSaldoInicial`, `cor` e `icone`. Erros do servidor são limpos
  quando o usuário edita o formulário.
- **Motivo:** evitar ida ao servidor para erro previsível, mas manter a autoridade no backend; a validação local é a
  mesma regra documentada (RC-03), não uma regra nova. O `FormControl` inválido nunca é enviado (fecha a pendência da
  F0-T08 §5).

### D34 — Cor e ícone opcionais na tela, preservando o valor atual
- **Contexto:** `PUT` é substituição completa; enviar `cor`/`icone` nulos apagaria os valores de uma conta criada por
  outro cliente. O ícone é slug livre na API, mas a tela precisa de uma lista finita.
- **Escolha:** checkbox "Destacar com cor" (desmarcado → `cor: null`) com `input type="color"`; select de ícones
  conhecidos (`bank`, `wallet`, `piggy-bank`, `chart`, `cash`, `card`) que **acrescenta uma opção "Ícone atual"**
  quando o valor da conta não está na lista. `sem cor`/`sem ícone` viram `null`.
- **Motivo:** evita apagar dado em silêncio na substituição completa e não inventa um campo de texto técnico para
  slug; a opção extra preserva slugs definidos pelo app/API.

### D35 — Data padrão do saldo inicial = hoje, sem `Date` a partir de string
- **Contexto:** o campo exige data e a maioria dos cadastros usa hoje; o projeto proíbe `new Date("AAAA-MM-DD")` por
  causa de fuso (F0-T08).
- **Escolha:** `dataHojeApi(agora = new Date())` em `dominio/data.ts` monta `AAAA-MM-DD` com `getFullYear/getMonth/
  getDate` locais; o formulário e o reset usam essa função (com testes passando uma data fixa).
- **Motivo:** `Date` só é usado para ler o calendário do aparelho, nunca para converter uma data de negócio; a função
  é pura e testável.

### D36 — Sem dependência, sem backend e sem regressão de Tarefas/Admin
- **Contexto:** a tarefa é de UI sobre um contrato já entregue.
- **Escolha:** nenhuma dependência nova, nenhuma rota da API, nenhum arquivo de backend/banco; nenhum arquivo de
  Tarefas/Admin/shell modificado. O gate da camada (`--frontend`) roda tsc, build e Karma; `--postgres` não se aplica.
- **Motivo:** o contrato da spec §8 cobre tudo o que a tela precisa (lista, forma, `versao`, idempotência,
  arquivamento, Problem Details e 429).

## Correções da revisão/auditoria da F1-T01-web (rodada 1)

### D37 — Fallback da `Idempotency-Key` com `crypto.getRandomValues`, sem `Math.random`
- **Contexto:** a auditoria apontou (baixo) que o fallback da chave (quando `crypto.randomUUID` não existe, típico de
  HTTP em IP de rede local) usava `Math.random()`. A chave não é segredo nem autentica nada — a API a vincula ao
  usuário/espaço e ao hash do payload — mas a fonte de aleatoriedade fraca era o único ponto do fluxo de escrita
  com entropia previsível.
- **Opções:** (a) manter `Math.random`; (b) usar `crypto.getRandomValues(new Uint8Array(16))` em hex e manter a
  fonte injetável; (c) exigir contexto seguro e recusar a criação fora dele.
- **Escolha:** (b). A `FonteAleatoria` ganhou `getRandomValues`; sem `randomUUID` a chave é `16 bytes → 32 hex`
  (D37). Só um ambiente sem Web Crypto nenhuma (inexistente nos navegadores suportados) cai em tempo + contador
  local, documentado como último recurso. (c) quebraria o uso em rede local, que é justamente o cenário do fallback.
- **Motivo:** `getRandomValues` existe em contexto não seguro, tem a mesma interface nos testes (fonte injetável
  determinística) e não introduz dependência. A prova por mutação local (remover `chavePendente = null` do sucesso)
  fez o novo teste de renovação falhar; com o código restaurado, o teste passa — não é falso verde.

### D38 — Foco/aria, bloqueio de ações e preservação do formulário nas correções da tela
- **Contexto:** a revisão e a auditoria apontaram lacunas de UX/acessibilidade e um falso verde: erro local da data
  sobrevivendo ao `reset`, falta de foco no primeiro inválido e no "Confirmar", `cor`/`icone` sem associação de erro,
  ações habilitadas durante operação em voo, 404/409 do `POST` limpando o formulário e testes de erro de ação.
- **Escolha:**
  - `app-campo-data.writeValue` limpa `erroInterno` para valor válido/`null` (reset/cancelar); os dois CVAs ganharam
    `idCampo` (para `<label for>`) e `focar()`.
  - `dadosDoFormulario` foca o primeiro inválido em ordem visual: nome → saldo → data. O "Confirmar" da exclusão é
    focado pelo setter do `ViewChild` quando entra no DOM, com `aria-label` "Confirmar exclusão de <nome>".
  - `cor`/`icone` têm `id` na mensagem, `aria-invalid`/`aria-describedby` no controle e teste do `errors[]`.
  - `bloqueado = salvando || ocupado` desabilita Editar/Excluir/Atualizar/submit (e arquivar/desarquivar/confirmar)
    enquanto há operação em voo.
  - `tratarErroDeEscrita` só reseta/recarrega no caminho de edição (`PUT`); no `POST` o preenchimento e a chave
    pendente são preservados para a retentativa, com a mensagem exibida.
- **Motivo:** segue `dev-standards/01-code-standards/frontend.md` §4 (erro ao lado do campo com `aria-describedby` e
  foco no primeiro inválido) e WCAG 2.4.3; o reset só deve apagar o que o servidor invalidou — o que o usuário
  digitou no `POST` é dele. O teste do `POST` comprova a diferença de comportamento em relação ao `PUT` (D32) sem
  alterar o contrato da API.

## Correções da revisão/auditoria da F1-T01-web (rodada 2)

### D39 — `campo-data.writeValue` limpa o erro local em todos os ramos
- **Contexto:** a revisão apontou que o ramo de descarte (valor fora do contrato `AAAA-MM-DD`) deixava `erroInterno`
  antigo; o campo ficava vazio, vermelho e com `aria-invalid` depois de um `reset`/`writeValue` inválido.
- **Escolha:** unificar os três ramos em uma expressão: o valor só é exibido quando é `string` e `dataApiValida`;
  qualquer outro valor vira `null` e o `erroInterno` é sempre limpo antes de desenhar. O descarte do valor fora do
  contrato continua (nada de formato ambíguo).
- **Motivo:** o erro local pertence à digitação atual, não ao valor anterior; a escrita do formulário é a fonte da
  verdade. Coberto por novo teste que reproduz "Data inválida." e depois escreve `2026-13-01`.

### D40 — Foco devolvido ao "Excluir" e ao título da lista; `Escape` cancela
- **Contexto:** ao cancelar a confirmação de exclusão, o "Confirmar" focado era destruído e o foco caía no `body`;
  depois de excluir a linha, o mesmo acontecia. Não havia atalho de teclado para cancelar.
- **Escolha:** `@ViewChildren("excluirConta")` com `id` por conta (`conta-excluir-<id>`); ao cancelar
  (`cancelarExclusao`) a tela guarda a conta e o setter da query devolve o foco ao "Excluir" quando ele volta ao DOM.
  `Escape` nos botões "Confirmar"/"Cancelar" chama o mesmo cancelamento. Depois de excluir, o foco vai para o título
  da lista (`#titulo-lista-contas`, `tabindex="-1"`); em erro de ação de exclusão, o foco volta ao "Excluir" da conta.
- **Motivo:** WCAG 2.4.3 — o foco não pode se perder quando o elemento focado é removido. O padrão do setter é o
  mesmo já usado no foco do "Confirmar" (D38) e não depende de `setTimeout`/`afterNextRender` em teste.

### D41 — 401 limpa o formulário e a chave pendente no componente
- **Contexto:** a auditoria/revisão apontou que o 401 dependia só da navegação do `authInterceptor` para tirar o
  formulário da tela; se a navegação falhasse ou demorasse, o dado financeiro digitado e a `Idempotency-Key` seguiam
  em memória.
- **Escolha:** em `tratarErroDeEscrita`, para `401`, encerrar a edição (`contaEditando = null`), descartar
  `chavePendente` e `resetarFormulario()`, mantendo a mensagem segura de sessão expirada. O interceptor continua
  sendo o responsável por remover token/usuário e navegar.
- **Motivo:** defesa em profundidade e W4 (nada de dado financeiro residual). O teste prova o formulário limpo e que
  a retentativa do mesmo payload usa uma chave nova.

### D42 — Ações bloqueadas durante a recarga e mensagem de escrita preservada
- **Contexto:** `ocupado` era desligado antes de `carregar()` terminar; uma ação feita na janela da recarga podia
  editar com a `versao` velha (409 espúrio). Além disso, um erro da recarga que segue um 409/404 podia sobrescrever a
  mensagem da escrita que a motivou.
- **Escolha:** novo `acoesBloqueadas = bloqueado || carregando`, usado nos `disabled` (Editar, Arquivar, Excluir,
  Confirmar, Cancelar, Desarquivar, Atualizar e envio) e nos guardas de `salvar`/`editar`/`pedirExclusao`/
  `executarAcao`. `carregar(preservarErro = true)` é usado depois de 409/404 e não apaga a mensagem da escrita; a
  mensagem é gravada **depois** do reset/recarga (o reset emite `valueChanges`, que limpa `erro`).
- **Motivo:** o servidor continua sendo a fonte da verdade; a tela não oferece uma edição que já nasce condenada, e o
  usuário vê a causa real (conflito) mesmo se a lista também falhar ao recarregar. Coberto por dois testes com
  `Subject` (recarga pendente e recarga que falha).

### D43 — Evidência W4 limitada ao que o teste prova
- **Contexto:** a revisão apontou que o teste W4 clicava em "Excluir" e "Cancelar", sem confirmar a exclusão, e que a
  metade "descarta o estado no destroy" só repetia a espionagem de `setItem`.
- **Escolha:** o primeiro teste agora confirma a exclusão (`excluir` → `of(undefined)`) e assere que não houve
  `setItem`; os dois testes conferem `localStorage.length === 0` e `sessionStorage.length === 0` (pega escrita por
  propriedade, além de `setItem`). O segundo teste foi renomeado para "não persiste o formulário no 401 e nada vai ao
  storage ao destruir", pois é isso que ele prova. `THREAT-MODEL.md` (W4/§9.2) e a spec §12.5/§12.6 foram alinhados.
- **Motivo:** evidência não pode afirmar mais do que o teste exercita; a cobertura de storage fica mais forte sem
  inventar um comportamento de persistência que o componente não tem.

### D44 — Moeda padrão em espaço vazio: fallback `BRL` explícito até a F4-T03
- **Contexto:** com a lista vazia, `get moeda()` cai em `BRL` em vez de consultar `espacos.moeda_padrao`.
- **Escolha:** manter o fallback e documentá-lo no código; **não** chamar `GET /api/financas/espaco` só para exibir a
  moeda. Registrar a pendência com o gatilho "primeira moeda diferente de BRL / F4-T03" aqui e no `PROGRESS.md`.
- **Motivo:** `espacos.moeda_padrao` só aceita `BRL` até a F4-T03 e uma chamada extra no formulário ampliaria o
  contrato e a superfície por um valor que não pode variar hoje. Na F4-T03 a tela passa a ler a moeda do espaço.

## Pendências registradas na F1-T01-web

- **Casca `financas-placeholder` sem rota (limpeza do dono):** o componente e o spec da F0-T04 continuam no
  repositório, sem rota, porque a remoção de arquivos é bloqueada no shell do executor autônomo (`rm`/`git rm`
  negados). Remover os quatro arquivos no wrap-up da fase (o teste de rota equivalente já está em
  `financas.routes.spec.ts`).
- **Validação manual no navegador (dono):** conferir a digitação/cola do saldo, a máscara de data, o checkbox de
  saldo negativo, a cor/ícone e o anúncio de erro com leitor de tela. Os testes cobrem o comportamento, não o visual.
- **Saldo fora do intervalo seguro (baixo):** a API aceita `long` até 9,2e18, mas o JSON no navegador só representa
  com precisão até 2^53−1; a tela formata até 15 dígitos (teto da F0-T08) e mostra `—` para valor não seguro. Só é
  alcançável por chamada direta à API; a edição bloqueia com `centavos inteiros`.
- **Lista sem paginação (baixo):** a API devolve todas as contas do espaço; a tela não pagina porque o volume típico é
  pequeno. Paginação/ordenação configurável é decisão de produto se o volume crescer.
- **429 sem contagem regressiva (baixo):** a mensagem do servidor (`Retry-After`) é exibida como texto; não há timer
  na tela. Reenvio manual é possível depois do aviso.
- **Moeda do espaço vazio (baixo, D44):** o campo de saldo mostra `BRL` quando o espaço ainda não tem conta e não
  consulta `espacos.moeda_padrao`. Gatilho para revisitar: **primeira moeda diferente de BRL / F4-T03** (multimoeda);
  até lá o fallback é explícito no código e não há chamada extra a `GET /api/financas/espaco`.
- **Limite de escritas por instância (DD-02):** o 429 é por instância; a tela só reage ao status (pendência de
  infraestrutura já registrada na API).

## F1-T02-api (2026-11-29) — categorias financeiras, conjunto padrão e auditoria

### D45 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F1-T02` com API ●, Web ● e Mobile ●; a regra é sub-tarefas por repositório.
- **Opções:** (a) entregar só a API; (b) adiantar a tela Angular; (c) compartilhar com o app.
- **Escolha:** (a). O roadmap fica 🟨 até `-web`/`-mobile`; o contrato da spec §8 é a fonte para os clientes.
- **Motivo:** mesma regra das F1-T01; adiantar cliente sem spec da parte criaria tela sem critério e ampliaria o
  diff; o app vive em outro repositório.

### D46 — `V010__financas_categorias.sql` com `versao`, timestamps e FK do pai `RESTRICT`
- **Contexto:** o `MODELO-DE-DADOS.md` declara a tabela com `arquivado_em` mas omite `versao`/timestamps; a
  ARQUITETURA §3 exige `@Version` em toda entidade financeira editável (RN-103). A FK autorreferente precisa de
  uma política de exclusão compatível com a exclusão de conta (LGPD).
- **Opções:** (a) seguir a linha do modelo ao pé da letra, sem `versao`; (b) acrescentar `versao` e
  `criado_em`/`atualizado_em` como nas contas; (c) `ON DELETE CASCADE` na FK do pai; (d) `RESTRICT` com exclusão
  explícita das filhas.
- **Escolha:** (b) + (d). A tabela nasce com `versao INTEGER NOT NULL DEFAULT 0`, timestamps e FK
  `categoria_pai_id → categorias_financeiras(id) ON DELETE RESTRICT`; índices único
  `(espaco_id, categoria_pai_id, nome, natureza)` e único parcial
  `(espaco_id, nome, natureza) WHERE categoria_pai_id IS NULL`; índice de listagem
  `(espaco_id, natureza, categoria_pai_id, nome)`; RLS `FORCE` com quatro políticas por `app.espaco_id` e
  `GRANT` mínimo (mesmo padrão da V009). `ExclusaoContaFinancas` passou a remover filhas e raízes do espaço antes
  de apagar o espaço.
- **Motivo:** `@Version` sem coluna não protege edição concorrente, e a ARQUITETURA prevalece sobre a omissão do
  modelo (que foi atualizado). `RESTRICT` impede apagar uma raiz com filhas em SQL manual/erro de código; o
  `CASCADE` só seria aceitável para a exclusão do espaço, mas apagaria filhas em silêncio numa exclusão de raiz.
  A exclusão explícita cobre o H2 (sem FK) e o PostgreSQL, com ordem filhas → raízes.
- **Efeito colateral aceito:** quem apagar um espaço direto no banco precisa remover as categorias antes (o
  runbook documenta; o fluxo da API faz). No PostgreSQL o índice parcial é a prova de unicidade das raízes; no H2
  o Hibernate não cria índice parcial, então a unicidade de raiz é pré-checada no serviço e a corrida de raiz é
  coberta pelo índice parcial no gate `--postgres`.

### D47 — Rotas e lista plana ordenada por natureza/raiz/nome
- **Contexto:** RF-020 pede CRUD com subcategorias; RF-021 "editável"; o padrão da F1-T01 é `PUT` de substituição
  + `/arquivar`/`/desarquivar` e `incluirArquivadas`.
- **Opções:** (a) árvore aninhada na resposta; (b) lista plana com `categoriaPaiId`; (c) rotas separadas por
  nível.
- **Escolha:** (b) + `GET /api/financas/categorias?incluirArquivadas=`, `GET /{id}`, `POST`, `PUT /{id}`,
  `DELETE /{id}`, `POST /{id}/arquivar|desarquivar`. A ordem é despesas antes de receitas, raízes por nome
  (collator pt-BR) e cada filha logo depois da raiz, por nome. A resposta não expõe espaço/dono.
- **Motivo:** a lista plana é a mesma forma dos DTOs e do `PUT`; o cliente agrupa com o `categoriaPaiId`. A árvore
  aninhada complicaria o `PUT` e a ordenação; rotas por nível inventariam um contrato que o modelo não pede. A
  ordem fixa evita que o cliente reordene e mantém a lista determinística nos testes.

### D48 — Conjunto padrão na criação do espaço, sem trilha, uma única vez
- **Contexto:** RF-021 "conjunto padrão criado no cadastro". O espaço pessoal é criado no primeiro acesso ao
  módulo (F0-T05), não no `POST /usuarios`. A 4.0 ainda não foi publicada, então não há espaço de produção.
- **Opções:** (a) semear no `POST /usuarios` (fora do módulo); (b) semear na criação do espaço; (c) semear no
  primeiro `GET` de categorias enquanto a lista estiver vazia; (d) migration com linhas por espaço.
- **Escolha:** (b), na mesma transação de `CriacaoEspacoPessoal`, via `CategoriasPadraoService`; catálogo fixo de
  **36 categorias** (8 raízes de despesa com 22 filhas e 5 raízes de receita com 1 filha), sem linha em
  `auditoria_financeira`. A guarda `countByEspacoId == 0` evita duplicar se o método for chamado num espaço já
  populado; excluir as padrão depois não as recria. (c) recriaria o conjunto quando o usuário excluísse todas as
  categorias — violaria "editável"; (a) acoplaria o núcleo ao módulo (proibido pela ARQUITETURA §2); (d) exigiria
  expandir espaços em SQL, sem autor do espaço e sem o catálogo no código.
- **Motivo:** o primeiro acesso já cria o espaço; semear ali é atômico com o espaço (falha desfaz os dois) e não
  cria caminho privilegiado. Sem trilha porque é inicialização de sistema, não edição do usuário — a trilha
  registra o que ele faz depois; isso também mantém as contagens de auditoria dos testes existentes.
- **Limite registrado:** espaços criados antes desta migration (somente ambientes de desenvolvimento, pois a 4.0
  não foi publicada) não recebem o conjunto automaticamente; o usuário pode cadastrar/editar manualmente. Se a
  4.0 já estiver em produção quando a F1-T02 for aplicada, é preciso decidir um backfill/“restaurar padrão”.

### D49 — `Idempotency-Key` na criação de categoria
- **Contexto:** RN-100 cita lançamento/transferência/parcelamento/pagamento; a F1-T01 estendeu o mecanismo à
  criação de conta. Duplo clique no cadastro de categoria também duplicaria a lista e a unicidade só barraria
  depois de ir ao banco.
- **Opções:** (a) não usar idempotência; (b) exigir `Idempotency-Key` como nas contas; (c) chave opcional.
- **Escolha:** (b), reutilizando `IdempotenciaFinanceira` com a operação `categorias.criar` e `Location` no
  envelope de replay.
- **Motivo:** é o padrão do módulo para criação financeira, não muda o comportamento do cliente que já envia a
  chave e evita duplicata por retentativa de rede. (c) deixaria o mecanismo pela metade e dois caminhos de
  contrato na mesma API.

### D50 — Hierarquia e natureza imutáveis; pai arquivado bloqueia filha
- **Contexto:** RN-070 limita a dois níveis; RN-071 exige natureza compatível; mover categoria entre raízes não
  está na PRD e poderia criar três níveis ou nomes duplicados no destino.
- **Opções:** (a) permitir mover no `PUT`; (b) pai e natureza fixos na criação; (c) criar rota de “mover”.
- **Escolha:** (b). No `PUT`, `natureza` e `categoriaPaiId` são opcionais e, se enviados, precisam ser iguais aos
  atuais (`422 NATUREZA_INCOMPATIVEL`/`400 VALOR_INVALIDO` no campo). Filha de filha → `422
  NIVEL_CATEGORIA_INVALIDO`; pai inexistente/outro espaço → `404 NAO_ENCONTRADO`; pai arquivado → `409
  CATEGORIA_ARQUIVADA`.
- **Motivo:** (a)/(c) ampliam o contrato e as regras de consistência sem uso no MVP; manter imutável é a menor
  mudança e impede órfãos/níveis inconsistentes. Enviar o mesmo valor continua aceito (cliente que reenvia o
  formulário inteiro não quebra).

### D51 — Arquivar e excluir respeitam subcategorias
- **Contexto:** o modelo tem `arquivado_em`; RF-022 fala em excluir categoria em uso, mas ainda não há
  lançamentos. A raiz pode ter filhas ativas/arquivadas.
- **Opções:** (a) cascata de arquivamento/exclusão; (b) bloquear com 409; (c) arquivar a raiz e deixar filhas
  ativas.
- **Escolha:** (b). Arquivar raiz com filha **ativa** → `409 CATEGORIA_COM_SUBCATEGORIAS` (mensagem de arquivar
  primeiro); excluir raiz com qualquer filha (ativa ou arquivada) → o mesmo 409; desarquivar filha sob raiz
  arquivada → `409 CATEGORIA_ARQUIVADA`. Arquivar/excluir filha é livre. A exclusão definitiva vale até a F1-T03,
  que introduz `lancamentos.categoria_id` `RESTRICT` e o 409 de categoria em uso (mesma decisão da conta,
  RC-05/D15 da F1-T01).
- **Motivo:** cascata silenciosa apagaria histórico e escolhas do usuário; deixar filha ativa órfã quebraria a
  lista. O 409 é acionável e o usuário decide a ordem. A mensagem do arquivamento não sugere excluir (só
  arquivar); a da exclusão aceita arquivar como caminho.

### D52 — Códigos de erro novos
- **Contexto:** ADR-0007 mantém `message`/`code`; os erros da F1-T01 são a referência.
- **Escolha:** `CategoriaNaoEncontradaException` (`404 NAO_ENCONTRADO`, "Categoria não encontrada."),
  `CategoriaDuplicadaException` (`409 CATEGORIA_DUPLICADA`, campo `nome`), `CategoriaComSubcategoriasException`
  (`409 CATEGORIA_COM_SUBCATEGORIAS`), `CategoriaArquivadaException` (`409 CATEGORIA_ARQUIVADA`),
  `NaturezaIncompativelException` (`422 NATUREZA_INCOMPATIVEL`, campo `natureza`) e
  `NivelCategoriaInvalidoException` (`422 NIVEL_CATEGORIA_INVALIDO`, campo `categoriaPaiId`). Erros de borda
  continuam 400 `DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`/`CHAVE_IDEMPOTENCIA_INVALIDA`; 429 segue o interceptor.
- **Motivo:** códigos específicos e sem colisão com Tarefas/Admin; 404 indistinguível impede enumeração; 409 para
  conflitos de estado e 422 para regra semântica de estrutura/natureza. Nenhum status/código existente muda.

### D53 — Concorrência: `versao` no `PUT` e unicidade por pré-checagem + índice
- **Contexto:** RN-103 e a ARQUITETURA §3 pedem `@Version`; a unicidade de nome tem um caso especial (raiz com
  `categoria_pai_id` nulo). O H2 não cria índice parcial pelo Hibernate.
- **Opções:** (a) lock pessimista no espaço para serializar todas as escritas de categoria; (b) só o `@Version` +
  pré-checagem + índice; (c) `SELECT ... FOR UPDATE` na categoria.
- **Escolha:** (b). O `PUT` exige `versao` e o `saveAndFlush` traduz `OptimisticLockingFailureException` em 409;
  a duplicidade é pré-checada (sequencial e sem ida ao banco no caso comum) e o índice único decide a corrida,
  com `DataIntegrityViolationException` cujo nome de restrição contém `uk_categorias_financeiras` traduzida para
  `409 CATEGORIA_DUPLICADA`; violação de FK vira 404 e outras integridades são relançadas (nunca "duplicada" por
  engano). Arquivar/desarquivar são idempotentes (repetir o mesmo estado não gera trilha). O teste de corrida usa
  uma **filha** (o H2 tem a unicidade não-parcial); a corrida de raiz fica provada pelo índice parcial no
  PostgreSQL.
- **Motivo:** (a) serializaria um recurso pequeno por um lock que não existe hoje e poderia virar 500 na corrida
  com a exclusão de conta; (c) não cobre a criação concorrente de duas filhas (linhas diferentes). (b) é o
  mínimo que usa o banco como autoridade e mantém o comportamento previsível nos dois bancos.

### D54 — Sem cálculo financeiro: teste de propriedades não se aplica
- **Contexto:** a salvaguarda do modo autônomo pede teste baseado em propriedades em cálculo financeiro.
- **Escolha:** nenhum teste de propriedades novo. Categoria não tem valor, moeda, soma, divisão ou arredondamento;
  o dinheiro do módulo continua coberto por `DinheiroTests` (3.000 casos) no mesmo gate. Os limites desta tarefa
  (nome de 60, pai no `long`, duas naturezas, dois níveis) são de contrato/estrutura e têm testes de borda.
- **Motivo:** um laço sobre "não há cálculo" testaria o próprio `long`; a regra de negócio desta tarefa é
  hierarquia/unicidade/isolamento, coberta por HTTP, guardas e PostgreSQL.

### D55 — Sem dependência nova, sem regressão de Tarefas/Admin
- **Contexto:** a tarefa é de API/banco sobre a fundação da Fase 0.
- **Escolha:** nenhuma dependência nova; nenhuma rota ou DTO de Tarefas/Admin alterado; o núcleo não passa a
  importar `financas` (a chamada é na direção `financas → núcleo`, como já era). A criação do espaço passou a
  semear categorias dentro da transação existente, e a exclusão de conta passou a remover categorias via o
  repositório do módulo (`ExclusaoContaFinancas` já era a interface usada pelo núcleo).
- **Motivo:** a feature flag e o módulo já isolam a dependência; nenhum comportamento de Tarefas foi alterado e a
  suíte inteira segue verde.

### D56 — V010 endurecida: FK composta por espaço, `CHECK` de auto-referência e índice de apoio
- **Contexto:** a revisão mostrou que a FK simples `categoria_pai_id → categorias_financeiras(id)` aceita um pai
  de **outro espaço** por SQL (a RLS não participa do `INSERT`), aceita auto-referência e não tem índice de apoio
  para a busca de filhas/`RESTRICT`. A V010 ainda não foi aplicada em nenhum ambiente.
- **Opções:** (a) validar só no serviço; (b) FK composta + `UNIQUE (espaco_id, id)` + `CHECK` de auto-referência +
  índice; (c) trigger/`WITH CHECK` com subconsulta.
- **Escolha:** (b). A FK composta é a camada que exige o mesmo espaço; a FK simples é mantida como defesa em
  profundidade **redundante** à composta (a composta já exige o mesmo id e espaço, e não é verificada com
  `categoria_pai_id` nulo — `MATCH SIMPLE`), pelo nome explícito do erro (`fk_categorias_financeiras_pai_fkey`)
  e para o SQL manual continuar legível. Nomes de constraint terminam em `_fkey` para a detecção por SQLState; o
  `CHECK` também é espelhado no mapeamento (`@Check`) para o H2. O índice de apoio é `(categoria_pai_id)` — o
  trigger da FK simples filtra só o id do pai, então `(espaco_id, categoria_pai_id)` (que é prefixo da unicidade
  de nome) não apoia esse `RESTRICT`. O H2 continua sem a FK composta (o Hibernate não mapeia associação só de
  coluna); o serviço e a guarda estática cobrem o caminho rápido e o PostgreSQL prova a constraint no gate
  `--postgres`.
- **Motivo:** o banco vira a autoridade do isolamento também no caminho de SQL manual, sem trigger, sem
  subconsulta em política e sem mudar o contrato. O índice evita varredura global no `DELETE` de uma raiz.

### D57 — Detecção de violação por SQLState + nome exato da restrição
- **Contexto:** a tradução anterior aceitava qualquer mensagem contendo `fk_`, `categoria_pai_id` ou
  `uk_categorias_financeiras`, podendo transformar um erro parecido em 404/409.
- **Escolha:** `duplicadaPorNome` exige `23505` **e** `uk_categorias_financeiras_nome`/`_raiz`;
  `chaveEstrangeira` exige `23503` **e** nome terminando em `_fkey` (nomes explícitos na V010). O parser lê o
  nome do `ConstraintViolationException`/aspas da mensagem e normaliza o sufixo `_INDEX_<n>` do H2.
- **Motivo:** fecha a falsa classificação sem depender de substring; uma unicidade diferente
  (`uk_categorias_financeiras_espaco_id`) ou um erro sem nome sobe como erro real. Testes próprios cobrem
  `23503`/`23505`, H2 e PostgreSQL.

### D58 — Chave validada antes do espaço e `null` explícito no `PUT`
- **Contexto:** o `POST` sem `Idempotency-Key` resolvia o espaço (criando espaço + 36 categorias) antes de
  responder 400; e o DTO de atualização não distinguia campo ausente de `null` explícito.
- **Escolha:** `IdempotenciaFinanceira.validarChave` é chamado no controller **antes** de `EspacoPessoalService`;
  o DTO de atualização passa a ser classe com `setCategoriaPaiId` marcando presença. `null` explícito numa filha
  → 400 `VALOR_INVALIDO`; na raiz continua válido; campo ausente não muda nada.
- **Motivo:** efeito colateral nenhum numa requisição inválida (e o primeiro acesso continua sendo explícito via
  `GET /financas/espaco`); e a RC-04 passa a ser cumprida também para `null`, sem quebrar o cliente que reenvia o
  formulário completo.

### D59 — Semeadura com um único flush explícito e falha fechada
- **Contexto:** 13 `saveAndFlush` (um por raiz) faziam 14 flushes na criação do espaço; o `flush` não é o que
  reduz idas ao banco com `IDENTITY` (cada `save` já executa o INSERT para obter o id).
- **Escolha:** todas as raízes/filhas usam `save` (o `IDENTITY` já devolve o id da raiz) e um único `flush`
  explícito fecha o lote no fim. A guarda por `count` é a proteção de idempotência; `CriacaoEspacoPessoal` é o
  único chamador. Se um chamador futuro vencer a guarda, **qualquer** violação de integridade (inclusive a
  unicidade de nome do catálogo) propaga e a transação do chamador é desfeita por inteiro (espaço e categorias):
  duplicidade é erro de programação e falha fechado. Teste unitário com repositório mockado (lançando no
  `save`, o caminho real com `IDENTITY`) cobre guarda, lote e propagação.
- **Motivo:** um checkpoint explícito no fim do lote, sem mascarar erro; no PostgreSQL uma violação já aborta a
  transação e um `catch` de "no-op" só trocaria a causa por `TransactionSystemException` no commit.

### D60 — Evidência PostgreSQL ampliada e pendências de produto
- **Contexto:** a revisão pediu prova de corrida de raiz em PostgreSQL e o auditor A3 registrou teto/paginação;
  o `-web` ainda precisa decidir como mostrar nome de categoria arquivada (o nome continua reservado).
- **Escolha:** `PostgresIntegrationTests` ganha duas criações concorrentes da mesma raiz via API (201/409), FK
  composta/`CHECK` e o fluxo já existente; CA12/CA13 seguem **pendentes de CI** (Ryuk/Colima neste ambiente) e
  são condição de merge. Teto/paginação de categorias fica como decisão de produto com gatilho em F1-T06/Fase 4;
  o nome arquivado reservado visível no `-web` fica para a F1-T02-web.
- **Motivo:** o gate rápido não substitui a evidência real; e as duas pendências são de produto/UX, não de
  contrato da API — resolvê-las agora ampliaria o escopo sem critério aprovado.

### D61 — Trava pessimista fecha a corrida arquivar raiz × criar filha
- **Contexto (reviewer B2):** o arquivamento de uma raiz conferia as filhas ativas sem trava e a criação de uma
  filha conferia o pai ativo sem trava. Intercaladas, as duas transações podiam commitar com uma filha ativa sob
  raiz arquivada (filha visível, sem perda de dado, mas violando a invariante da RC-05).
- **Opções:** (a) aceitar a corrida e documentar; (b) travas pessimistas nos dois caminhos; (c) `SERIALIZABLE`
  ou constraint/trigger no banco.
- **Escolha:** (b). `definirArquivamento` carrega a própria linha com `PESSIMISTIC_WRITE` (`SELECT ... FOR
  UPDATE`) antes de conferir as filhas; `paiDaCriacao` carrega o pai com `PESSIMISTIC_READ` (`FOR SHARE` no
  PostgreSQL; o dialeto do H2 usa `FOR UPDATE`) antes de conferir arquivamento. O desarquivamento de filha
  também trava o pai com `PESSIMISTIC_READ`, fechando a variante simétrica. A criação trava o pai antes de
  inserir; o arquivamento trava a própria linha; o desarquivamento trava a filha e depois o pai — não há caminho
  que trave o pai e depois espere pela filha, então não há ciclo de travas. O teste de
  concorrência segura a transação de arquivamento aberta enquanto a criação tenta o pai e prova o 409
  `CATEGORIA_ARQUIVADA`, com zero filhas e a raiz arquivada.
- **Motivo:** é a menor mudança que restaura a invariante no caminho concorrente, sem `SERIALIZABLE` (novo modo
  de falha para toda escrita) e sem trigger. A pré-checagem continua existindo para o caminho comum; a trava é
  a decisão da corrida e o `RESTRICT`/FK composta seguem como redes do SQL manual.
- **Risco residual:** duas criações de filhas diferentes sob o mesmo pai serializam no H2 (trava de leitura
  vira `FOR UPDATE`); no PostgreSQL elas compartilham `FOR SHARE` e seguem concorrentes. A duplicidade de nome
  continua decidida pelo índice (409), coberta por teste.

## Pendências registradas para a Fase 1/release (F1-T02)

- **`--postgres` pendente no CI (condição de merge):** o gate executa **30 testes** de `PostgresIntegrationTests`
  (V010, cenário de categorias, índice parcial, FK composta/`CHECK`, corrida de raiz via API, FORCE/políticas e
  cascade) e todos ficam ignorados neste ambiente (Ryuk/Colima). Rodar `bash scripts/verify-premium.sh
  --postgres` no CI/Docker (job `web-postgres`) antes do PR da fase; é a evidência de `ddl-auto=validate` da V010
  e da RLS real. CA12/CA13 continuam **pendentes de CI**.
- **Backfill do conjunto padrão:** espaços criados antes da V010 (somente desenvolvimento — a 4.0 não foi
  publicada) não recebem as 36 categorias. Se houver ambiente com dados, decidir backfill ou “restaurar padrão”.
- **Exclusão de categoria em uso (F1-T03):** `lancamentos.categoria_id` nasce `RESTRICT` e a exclusão com
  lançamentos deve responder 409, com arquivamento como caminho (mesma RC-05 da conta). Orçamentos (F2-T07) e
  relatórios (F3-T01) também passam a referenciar categoria.
- **Categoria em espaço compartilhado (F4-T01):** a política de escrita de categorias continua por
  `app.espaco_id`; papéis DONO/EDITOR/LEITOR e a transferência de posse precisam revisar quem pode editar
  categorias (hoje o espaço pessoal tem um único dono).
- **Web/Mobile:** `F1-T02-web`/`F1-T02-mobile` precisam consumir o contrato (lista plana ordenada, `versao` no
  `PUT`, `Idempotency-Key`, 409/422, arquivamento e o conjunto padrão já existente).
- **Teto/paginação de categorias (auditor A3, baixo — decisão de produto):** a lista devolve todas as categorias
  do espaço (36 padrão + criação do usuário); não há `LIMIT`/paginação. Decidir teto ou paginação na F1-T06
  (histórico/relatórios, quando a lista crescer) ou no início da Fase 4; não implementar sem critério de produto.
- **Nome arquivado reservado no `-web` (reviewer #9, baixo):** a categoria arquivada continua ocupando o nome
  (a unicidade não libera o nome) e a lista padrão a esconde; a tela `F1-T02-web` deve deixar claro que o nome
  não está disponível (ex.: mostrar arquivadas na edição) para o usuário não receber 409 sem explicação.
- **Evidência PostgreSQL (CA12/CA13) é condição de merge:** os critérios dependem de `bash
  scripts/verify-premium.sh --postgres` no CI/Docker; continuam **pendentes de CI**, não concluídos.
- **Semeadura/robustez (auditor A4):** a guarda por `count` é a proteção e `CriacaoEspacoPessoal` é o único
  chamador; uma duplicidade só ocorreria por erro de programação e agora **propaga** (fail closed), desfazendo a
  transação inteira — não há no-op de "já semeado". O `flush` único é um checkpoint do lote, não uma redução de
  idas ao banco com `IDENTITY`, e o teste mockado lança no `save` (caminho real).

## Entrega da parte `-web` (F1-T02-web)

### D62 — Escopo: só a parte `-web`, com a árvore montada no cliente
- **Contexto:** a `-api` já entrega a lista **plana** ordenada por natureza → raiz → nome, e a tela precisa mostrar
  os dois níveis; a spec §8 é a fonte do contrato para Web e Mobile.
- **Opções:** (a) entregar só o Angular e agrupar no cliente; (b) pedir uma rota nova em árvore à API; (c) mudar o
  contrato da lista para vir aninhada.
- **Escolha:** (a). `CategoriaFinanceiraService.listar(true)` faz uma chamada e o componente monta seções por
  natureza (despesa → receita) com raízes e filhas na ordem do servidor. Nenhuma rota/DTO da API muda; a `-mobile`
  continua pendente.
- **Motivo:** é uma sub-tarefa por repositório (D1) e o contrato já prevê que "o cliente agrupa"
  (`CategoriaFinanceiraResponse`). (b)/(c) ampliariam o contrato para resolver algo que uma chamada + agrupamento
  local resolve, e mudariam a API já revisada.

### D63 — `PUT` sem `natureza` e sem `categoriaPaiId`
- **Contexto:** o RC-04 trata o `PUT` como substituição de nome/cor/ícone e aceita `natureza`/`categoriaPaiId` como
  **opcionais**, exigindo o mesmo valor atual quando presentes; `categoriaPaiId: null` explícito numa filha é 400.
  A tela não permite mover categoria de nível (a relação é imutável após a criação).
- **Escolha:** o corpo do `PUT` leva só `nome`, `cor`, `icone` e `versao`; a natureza e o pai aparecem como texto
  fixo ("subcategoria de X" / "categoria principal") com a explicação de que não mudam.
- **Motivo:** omitir é explicitamente permitido e elimina a classe inteira de 400 por divergência — inclusive o
  `null` explícito que a API recusa na filha —, sem alterar nada. Enviar os valores iguais não acrescentaria
  garantia e ainda acoplaria a tela à natureza do pai lido no momento da edição.

### D64 — 409 `CATEGORIA_DUPLICADA` explicado com a lista carregada
- **Contexto:** a unicidade não libera o nome ao arquivar (pendência do reviewer #9/D60): a lista padrão escondia a
  arquivada e o usuário recebia "Já existe uma categoria com esse nome neste nível" sem saber que o nome estava
  reservado por uma categoria arquivada que ele mesmo arquivou.
- **Opções:** (a) só exibir a mensagem do servidor; (b) mostrar arquivadas por padrão e, no 409 de duplicidade,
  acrescentar a explicação quando existir arquivada equivalente; (c) desarquivar automaticamente.
- **Escolha:** (b). A tela carrega com `incluirArquivadas=true`, o filtro "Mostrar arquivadas" vem **ligado** e o 409
  de duplicidade ganha o sufixo "O nome está reservado por uma categoria arquivada neste nível: desarquive-a ou use
  outro nome" **somente** quando há correspondência na lista. A comparação espelha a da API: NFC + `strip`,
  sensível a caixa — a mesma da unicidade.
- **Motivo:** (a) mantém o impasse; (c) faria a tela mudar o estado de um registro sem o usuário pedir. A
  comparação é usada **apenas** para o texto: quem decide unicidade continua sendo o servidor, e a ausência de
  correspondência não bloqueia nada (o 409 do servidor é exibido normalmente).

### D65 — `Idempotency-Key`, bloqueio de ações e foco: o que a F1-T01-web provou, reusado
- **Contexto:** as regras de envio financeiro (RN-100/101) e a UX de rascunho (D29/D38/D41/D42) já estavam
  resolvidas e provadas na tela de contas; repetir a lógica de um jeito diferente seria uma segunda convenção.
- **Escolha:** mesma mecânica: chave por envio com impressão do payload, reuso na retentativa e renovação quando os
  dados mudam; descarte no sucesso e no 401; `acoesBloqueadas = salvando || ocupado || carregando`; mensagem da
  escrita gravada **depois** do reset/recarga `carregar(true)`; foco no "Confirmar" (setter do `@ViewChild`), retorno
  ao "Excluir" (setter do `@ViewChildren` com `id` por categoria), `Escape` cancela e foco no título da lista após
  excluir.
- **Motivo:** uma única convenção de escrita financeira no módulo, já coberta por testes na F1-T01-web; a tela nova
  não inventa um comportamento diferente para o mesmo problema.

### D66 — Sub-navegação do módulo (`financas-nav`) em Contas e Categorias
- **Contexto:** o seletor de módulo e a bottom nav apontam para `/financas`, que abre Contas (D27). Sem um segundo
  caminho, a tela nova só seria alcançável digitando a URL — e `/financas/categorias` é uma tela de produto.
- **Opções:** (a) link solto no cabeçalho de Contas; (b) componente de sub-navegação reutilizado nas duas telas;
  (c) item novo no menu do shell.
- **Escolha:** (b): `components/financas-nav` com dois links (`Contas`, `Categorias`), `routerLinkActive` +
  `aria-current="page"`, renderizado no topo das duas telas. `app-shell`/`menu` de Tarefas não mudam.
- **Motivo:** (a) duplicaria markup a cada tela nova; (c) mexeria no menu de Tarefas (regressão proibida) e no
  seletor de módulo. O componente é aditivo, cabe em qualquer tela da Fase 1 e mantém "módulo = `/financas`".
- **Custo assumido:** `ContasComponent` passou a importar o componente, então o spec de Contas ganhou
  `provideRouter([])` (o `RouterLink` injeta `ActivatedRoute`). Nenhuma asserção existente foi alterada.

### D67 — Sem dependência, sem backend e sem regressão de Tarefas/Admin
- **Contexto:** a tarefa é de UI sobre um contrato entregue.
- **Escolha:** nenhuma dependência nova, nenhum arquivo de backend/banco/migration/`scripts/`; `problema-api.ts`
  **não** foi alterado (uma mensagem nova por `code` mudaria o texto do 409 já testado na tela de Contas); nenhum
  arquivo de Tarefas/Admin/shell modificado. O gate `--frontend` (tsc + build + Karma) cobre a camada;
  `--postgres` não se aplica.
- **Motivo:** o contrato da spec §8 cobre tudo o que a tela precisa (lista plana, `versao`, idempotência,
  arquivamento, Problem Details e 429). Concentrar o texto novo no componente deixa o comportamento das Contas
  intacto e rastreável.

## Pendências registradas para a Fase 1/release (F1-T02-web)

- **Evidência PostgreSQL (CA12/CA13) segue condição de merge:** nada foi tocado em backend/banco nesta parte; a
  prova de RLS/`FORCE`/índices/FK composta/corrida continua dependendo de `bash scripts/verify-premium.sh
  --postgres` no CI/Docker (job `web-postgres`).
- **Teto/paginação da lista (auditor A3):** a tela renderiza todas as categorias que a API devolve (36 padrão +
  criação do usuário), sem paginação própria; a decisão de produto continua com a F1-T06/Fase 4.
- **Mover categoria de nível:** fora de escopo (a relação pai é imutável após a criação). A tela explica que
  natureza/nível não mudam e oferece excluir + recriar.
- **`-mobile`:** continua pendente no repositório `organiza-ai`; o contrato da spec §8 e esta entrega web são a
  referência de comportamento (inclusive o aviso de nome reservado por arquivada).

## Correções da revisão da F1-T02-web (rodada 1)

### D68 — Componente renomeado para `CategoriasFinanceirasComponent`
- **Contexto:** `financas/pages/categorias` declarava `CategoriasComponent`, o mesmo identificador da tela de
  Tarefas. As rotas lazy e os arquivos são separados, mas dois símbolos iguais confundem busca, import automático e
  stack trace.
- **Escolha:** renomear classe, seletor (`app-categorias-financeiras`), spec e import da rota; o caminho
  `financas/pages/categorias/` e o comportamento não mudam.
- **Motivo:** custo mecânico e nenhum contrato/tela de Tarefas tocado; o nome deixa claro que é a categoria
  financeira, não a de Tarefas.

### D69 — Foco depois de salvar e no erro da exclusão
- **Contexto:** durante o salvamento o botão de envio fica desabilitado e o foco cai no `body`; na falha da
  exclusão o "Confirmar" some e a linha pode nem voltar (404 de categoria excluída em outra sessão).
- **Escolha:** (a) o foco vai para o título do formulário (`tabindex="-1"`, consumido no `next` da recarga que segue
  o salvamento); (b) no erro da exclusão, o foco vai para o título da lista e `focoPendenteNoExcluir` é zerado.
- **Motivo:** o título anuncia o estado novo ("Criar categoria"/"Editar categoria") e o próximo Tab segue um caminho
  previsível (WCAG 2.4.3); zerar a pendência evita foco fantasma numa linha que pode não existir mais.

### D70 — Subcategorias contadas com as arquivadas
- **Contexto:** a contagem vinha das filhas visíveis; uma raiz com filha arquivada mostrava menos subcategorias do
  que as que o servidor considera ao recusar `DELETE`/`arquivar` com 409 `CATEGORIA_COM_SUBCATEGORIAS` (RC-05).
- **Opções:** (a) manter a contagem visível e explicar o bloqueio num texto; (b) contar em `this.categorias` e
  sinalizar as ocultas como "N ativas · M arquivadas"; (c) esconder o "Excluir" quando houver arquivada.
- **Escolha:** (b). O filtro "Mostrar arquivadas" continua só de exibição; a contagem é imune a ele.
- **Motivo:** informa o motivo do 409 sem remover uma ação que é válida quando as filhas somem; (c) tiraria a ação
  sem explicar e (a) não daria o número.

### D71 — Sufixo do 409 só com `message`, rota com a flag desligada e órfãs da paginação
- **Contexto:** o tradutor de erro tem fallback por status; um 409 `CATEGORIA_DUPLICADA` sem `message` viraria
  "alterado por outra pessoa" e o sufixo de arquivada contradiria o texto. O reviewer também pediu o cenário de rota
  com a flag desligada e lembrou que `montarSecoes` descarta filha cuja raiz não está na página.
- **Escolha:** (a) o sufixo exige `message` textual do servidor (`temMensagemDoServidor`, com letra/número); (b)
  cenário de `/financas/categorias` com a flag desligada em `financas.routes.spec.ts` (a proteção é a do pai,
  barata de cobrir); (c) **não** antecipar paginação — fica registrado que `montarSecoes` precisa anexar a filha à
  raiz da página (ou a uma seção própria) quando a A3 entrar.
- **Motivo:** (a) evita duas frases contraditórias; (b) fecha a cobertura sem duplicar lógica; (c) é decisão de
  produto já pendente e hoje a API devolve todas as categorias em uma chamada.

### Pendências desta rodada

- **Órfãs de `montarSecoes` com paginação (A3):** a lista não pagina hoje; quando paginar, a filha cuja raiz ficou
  fora da página não pode desaparecer (raiz sintética ou seção "sem categoria principal"). Gatilho F1-T06/Fase 4.
- **Evidência PostgreSQL (CA12/CA13)** continua condição de merge; nenhum arquivo de backend/banco foi tocado.
- **`-mobile`** segue pendente no repositório `organiza-ai`.

## F1-T03-api (2026-11-29) — lançamentos, exclusões protegidas e expurgo de PII

### D72 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F1-T03` com API ●, Web ● e Mobile ●; a regra é sub-tarefas por repositório.
- **Opções:** (a) entregar só a API; (b) adiantar a tela Angular; (c) compartilhar com o app.
- **Escolha:** (a). O roadmap fica 🟨 até `-web`/`-mobile`; a spec §8 é a fonte do contrato para os clientes.
- **Motivo:** mesma regra das F1-T01/T02; adiantar cliente sem spec da parte criaria tela sem critério e ampliaria o
  diff; o app vive em outro repositório.

### D73 — V011 só com o escopo de receita/despesa; tipos futuros por migration aditiva
- **Contexto:** o `MODELO-DE-DADOS.md` declara todos os campos de lançamento (transferência, cartão/fatura,
  parcelamento, recorrência, estorno, importação); a F1-T03 entrega receita/despesa. O CHECK do tipo e as colunas
  precisam refletir só o que existe.
- **Opções:** (a) criar a tabela completa com todos os tipos/colunas (mesmo sem uso); (b) criar só o subconjunto e
  ampliar com F1-T04/F2/F3; (c) criar a tabela completa e deixar o serviço recusar os tipos não suportados.
- **Escolha:** (b). `tipo CHECK ('RECEITA','DESPESA')`, `conta_id`/`categoria_id` nulos no banco (para o cartão/
  transferência futuros) mas obrigatórios por CHECK/serviço nos tipos atuais; sem `chave_idempotencia` (o mecanismo
  é `chaves_idempotencia`), sem colunas de cartão/parcelamento/recorrência/importação. O modelo foi anotado com o
  que entra em cada tarefa.
- **Motivo:** (a)/(c) criariam campos e valores aceitos pelo banco sem regra/serviço, um placeholder silencioso;
  (b) é a menor mudança e o CHECK é ampliado de forma aditiva quando a tarefa dona chegar.

### D74 — FKs compostas por espaço + `UNIQUE (espaco_id, id)` em contas; 409 e exclusão em ordem
- **Contexto:** `lancamentos.conta_id`/`categoria_id` precisam ser do mesmo espaço; a FK simples sozinha aceitaria
  o id de outro espaço por SQL manual. A exclusão de conta/categoria com histórico não pode apagar lançamentos
  (RC-05/D15 da F1-T01 e D51 da F1-T02).
- **Opções:** (a) só validar no serviço; (b) FK composta `(espaco_id, conta_id)`/`(espaco_id, categoria_id)` +
  `RESTRICT`; (c) FK simples + `CASCADE`.
- **Escolha:** (b). A V011 acrescenta `UNIQUE (espaco_id, id)` em `contas_financeiras` **antes** do `CREATE TABLE`
  (o PostgreSQL exige a unicidade no momento da FK) e as duas FKs compostas `RESTRICT` com nomes `_fkey`; a
  exclusão de conta/categoria com lançamento responde 409
  `CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS` (pré-checagem + violação nomeada), e `ExclusaoContaFinancas`
  remove **lançamentos → categorias (filhas/raízes) → espaço**. O caminho é arquivar ou reclassificar/excluir os
  lançamentos.
- **Motivo:** (a) deixa o banco permissivo para SQL manual; (c) apagaria histórico financeiro (viola ADR-0008) ou
  deixaria órfãos de outro espaço. A FK composta é a mesma decisão da V010 (D56/D57) e o 409 mantém o padrão de
  conta/categoria. A ordem da exclusão é testada na H2 e no PostgreSQL.

### D75 — `pagoEm` (DATE) como status pago/pendente
- **Contexto:** RF-031 pede status pago/pendente; o modelo tem `pago_em DATE NULL` (não há coluna `pago`). A
  F1-T04 usa `pago` booleano no rascunho, mas o lançamento é o contrato canônico.
- **Opções:** (a) `pago` booleano + data no servidor; (b) `pagoEm` DATE nulo = pendente; (c) os dois.
- **Escolha:** (b). O request/response usam `pagoEm`; `NULL`/ausente = pendente, data = pago (inclusive data
  anterior/diferente da competência). O cliente deriva o rótulo "pago" de `pagoEm != null`.
- **Motivo:** é o campo do modelo, preserva a data efetiva do pagamento (saldo/relatórios) e evita duas fontes de
  verdade (`pago` × `pago_em`). O rascunho da F1-T04 se adapta ao contrato do lançamento; nenhum estado ambíguo.

### D76 — Validação de conta/categoria/moeda/natureza e datas
- **Contexto:** RN-005/RN-071, o modelo e a F1-T02 exigem conta/categoria do espaço, natureza compatível e uma moeda
  por espaço; o DTO precisa espelhar as regras da conta.
- **Escolha:** conta e categoria são obrigatórias (`@NotNull @Positive`) e resolvidas por `findByIdAndEspacoId`
  (404 para outro espaço/inexistente); a categoria precisa ter a natureza do `tipo`
  (`422 NATUREZA_INCOMPATIVEL` com `errors[].campo = categoriaId` — construtor novo do erro, compatível com o
  existente); `moeda` é opcional (ausente = da conta; divergente = 422 `MOEDA_INCOMPATIVEL`; formato inválido =
  400); `data`/`pagoEm` são `AAAA-MM-DD` no ano 0001–9999; `valorCentavos` é inteiro JSON `> 0`; descrição/
  observação e ids validados na borda e no serviço (defesa em profundidade). Não há relação obrigatória entre
  `data` e `pagoEm` (pagamento antecipado/atrasado é legítimo).
- **Motivo:** é a opção que menos muda o contrato das contas/categorias (mesmos códigos/campos) e deixa o banco e o
  serviço como autoridades; um lançamento nunca fica com categoria de natureza trocada nem moeda diferente da conta.

### D77 — Conta/categoria arquivada: novo 409, edição do histórico permitida
- **Contexto:** arquivar é "some das listas, mantém histórico" (RF-013); um lançamento antigo pode usar uma conta/
  categoria arquivada depois. Bloquear qualquer edição impediria corrigir descrição/valor; permitir criar/trocar
  para uma arquivada reintroduziria dado novo em item retirado.
- **Opções:** (a) bloquear toda operação; (b) bloquear novo/troca (409) e permitir editar o lançamento que já usa;
  (c) permitir tudo.
- **Escolha:** (b). No `POST`, conta/categoria arquivada → 409 `CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA`; no `PUT`, a
  mesma conta/categoria já usada é aceita (o histórico continua editável) e a troca para uma arquivada → 409.
  Arquivar conta/categoria não altera lançamentos.
- **Motivo:** (a) transformaria o arquivamento em imutabilidade não pedida; (c) deixaria lançamento novo em item
  retirado e dificultaria o saldo. (b) preserva o histórico e mantém a semântica do arquivamento. Testado em
  `contaArquivada...`/`categoriaArquivada...`.

### D78 — Textos, centavos e limites da borda
- **Contexto:** a trilha passa a gravar descrição/valor; R6/D1 pede limite de payload/descrição. O `valor_centavos`
  do lançamento é positivo, diferente do saldo inicial (que aceita negativo/zero).
- **Escolha:** descrição até 200, NFC, sem controle/invisíveis/`<`/`>`, ao menos uma letra/número; observação até
  2000, NFC, aceita `<`/`>`, sem controle (exceto `\n`/`\t`/`\r`) nem invisíveis; `valorCentavos` usa
  `@CentavosInteiros(positivo = true)` (zero/negativo/decimal/string/fora do `long` → 400 com o campo), com uma
  opção nova no validador que mantém o saldo inicial aceitando negativo/zero; `data`/`pagoEm` no ano 1–9999.
- **Motivo:** mantém os nomes reais em pt-BR e remove só o que permite spoofing/abuso; a opção `positivo` é aditiva
  e não muda as contas (testes existentes). O serviço repete as regras para chamadas internas.

### D79 — Limite de corpo 64 KB no interceptor, residual de chunked documentado
- **Contexto:** não havia limite de corpo; a F1-T03 é a tarefa dona (R6/D1). Um filtro antes do guard da flag
  mudaria o 404 com a flag desligada.
- **Opções:** (a) filtro de stream com limite rígido antes do MVC; (b) `HandlerInterceptor` com `Content-Length`
  entre a flag e o rate limit; (c) só `@Size` nos campos.
- **Escolha:** (b): corpo > 64 KB → 413 `CORPO_MUITO_GRANDE` (Problem Details), sem consumir cota; a flag desligada
  continua 404 e a leitura normal não é afetada. Requisições sem `Content-Length` (chunked) ficam limitadas pelas
  constraints do parser e pelos campos (200/2000); residual baixo registrado na spec/threat model. (c) não limita o
  corpo; (a) quebraria a ordem 401 → 404 da flag.
- **Motivo:** o JSON normal tem poucos KB; o interceptor segue o padrão do rate limit (sem tocar no núcleo) e
  preserva o contrato da flag. O 413 é testado com 70 KB e a não-consumção de cota com limite 3.

### D80 — Expurgo de PII por espaço, com grant de coluna e política restrita (ADR-0012)
- **Contexto:** DD-03 exige anular IP/UA após 6 meses por `@Scheduled`. A trilha é append-only e a aplicação não
  tem `BYPASSRLS`; um update global precisaria de contexto privilegiado/role nova (proibidos).
- **Opções:** (a) GUC de manutenção/role `BYPASSRLS`/função `SECURITY DEFINER`; (b) job percorre usuários →
  espaços, define `app.espaco_id` e executa UPDATE escopado, com grant de coluna + política
  `USING (espaco_id = app.espaco_id AND ocorrido_em < now() - interval '6 months')` e
  `WITH CHECK (ip IS NULL AND user_agent IS NULL)`; (c) expurgo oportunista na escrita.
- **Escolha:** (b), com `@Scheduled` 1 h/24 h condicionado à flag, `GRANT UPDATE (ip, user_agent)` (sem UPDATE de
  tabela) e sem linha de trilha para o próprio expurgo. `RETENCAO_MESES=6` no serviço e `interval '6 months'` na
  política precisam mudar juntos; a política é recriada no bloco idempotente do runbook. (c) não cumpre a DD-03.
- **Motivo:** preserva o isolamento por espaço (a RLS continua valendo) e a maior parte do append-only; (a) cria
  caminho privilegiado/segredo e amplia a superfície. Duas instâncias são seguras (UPDATE condicional). ADR-0012
  registra a exceção e o F4-T01 revisa a trilha do espaço compartilhado.

### D81 — Guarda estática de log financeiro
- **Contexto:** a trilha grava descrição/valor; a F0-T09 deixou a guarda para a F1-T03.
- **Escolha:** `LogFinanceiroGuardaTests` varre `src/main/java/.../financas` e reprova chamadas de log/print que
  mencionem valor/descrição/saldo/e-mail/senha/token/IP/UA; inclui controle positivo (um log sintético reprova) e
  confere `show-sql=false`/`format_sql=false`.
- **Motivo:** é a única forma de impedir regressão silenciosa de log; o controle positivo evita guarda vazia e o
  escopo no módulo não reprova logs legítimos do núcleo (ex.: bootstrap do Admin, que não tem dado financeiro).

### D82 — Códigos/status novos sem mudar os existentes
- **Escolha:** 404 `NAO_ENCONTRADO` ("Lançamento não encontrado.", indistinguível de outro espaço/inexistente);
  409 `CONTA_COM_LANCAMENTOS`, `CATEGORIA_COM_LANCAMENTOS`, `CONTA_ARQUIVADA`, `CATEGORIA_ARQUIVADA`,
  `CONFLITO_CONCORRENCIA` (mensagem do lançamento); 422 `NATUREZA_INCOMPATIVEL` (campo `categoriaId`),
  `MOEDA_INCOMPATIVEL`, `CHAVE_IDEMPOTENCIA_REUTILIZADA`; 400 `DADOS_INVALIDOS`, `REQUISICAO_INVALIDA`,
  `CHAVE_IDEMPOTENCIA_INVALIDA`, `VALOR_INVALIDO`; 413 `CORPO_MUITO_GRANDE`; 429 `MUITAS_REQUISICOES`.
- **Motivo:** códigos específicos e sem colisão; 409 para estado (em uso/arquivado/concorrência), 422 para regra
  semântica (natureza/moeda), 404 sem detalhe para não enumerar; nenhum status/código de Tarefas/Admin/contas/
  categorias muda (a mensagem padrão de concorrência das contas é preservada; o lançamento usa o construtor novo).

### D83 — Sem cálculo financeiro novo; teste de propriedade da representação
- **Contexto:** a salvaguarda do modo autônomo pede teste de propriedades em cálculo financeiro; a F1-T03 não soma/
  divide/parcela (saldo é F1-T05).
- **Escolha:** `LancamentoValorPropriedadesTests` gera 1.000 `long` aleatórios (+ extremos 0/1/−1/MIN/MAX) e prova,
  pelo validador real do DTO, que todo inteiro é preservado no JSON e que a variante positiva recusa `<= 0`;
  decimais/strings também reprovam. Nenhum laço de cálculo novo; `DinheiroTests` (3.000 casos) continua no gate.
- **Motivo:** a regra de dinheiro desta tarefa é representação/contrato, não aritmética; um laço sobre "não há
  cálculo" testaria o próprio `long`. A propriedade cobre o risco real (truncamento/coerção) sem novo dependency.

### D84 — Sem dependência, sem regressão de Tarefas/Admin; docs e deploy
- **Escolha:** nenhuma dependência nova (Spring Scheduling já está no Boot); nenhum arquivo do núcleo/Tarefas/Admin
  alterado; o núcleo continua sem importar `financas`. V011 antes do jar 4.0, depois da V009/V010; a V007 continua
  por último. Atualizados: modelo, threat model, arquitetura, LGPD, ADR-0008/0012, runbook de deploy, README de
  migrations, roadmap, spec e PROGRESS. `--postgres` é condição de merge (CI/Docker).
- **Motivo:** a feature flag e o módulo isolam a dependência; a migration é aditiva e a única alteração em tabela
  existente é o `UNIQUE (espaco_id, id)` em contas, necessário à FK composta.

## Pendências registradas para a Fase 1/release (F1-T03)

- **`--postgres` pendente no CI (condição de merge):** o gate executa **33 testes** de `PostgresIntegrationTests`
  (inclui o fluxo de lançamentos, as FKs compostas, a RLS de `lancamentos` e o expurgo de PII por espaço) e todos
  ficam ignorados neste ambiente (Ryuk/Colima). Rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker
  (job `web-postgres`) antes do PR da fase; é a prova de `ddl-auto=validate` da V011, das políticas/FORCE,
  das FKs compostas, do cascade e do expurgo no PostgreSQL. CA14 da spec fica pendente de CI.
- **Residual de payload sem `Content-Length` (chunked):** o limite de 64 KB vale para o corpo declarado; chunked é
  limitado pelas constraints do parser e pelos campos (200/2000). Baixo no threat model (R6/D1); um filtro de
  stream com limite rígido é decisão futura se o risco crescer.
- **Teto de parcelas:** não se aplica à F1-T03 (não há parcelamento); fica com a F2-T04.
- **Reatribuição automática ao excluir categoria (RF-022):** o 409 `CATEGORIA_COM_LANCAMENTOS` bloqueia e o usuário
  reclassifica/exclui manualmente; a ação em lote é F1-T06.
- **Lista sem paginação:** a API devolve todos os lançamentos; F1-T06 decide filtros/paginação.
- **Job em uma transação:** o expurgo percorre usuários/espaços numa transação única; com volume grande, processar
  por lote/espaço é tarefa de performance antes de a base crescer (F1-T10/F2).
- **Retenção da trilha e espaço compartilhado (F3-T07/F4-T01):** a PII é anonimizada após 6 meses, mas a trilha
  (valor/descrição/operação) e a cascata do espaço compartilhado continuam nas tarefas donas.
- **Web/Mobile:** `F1-T03-web`/`F1-T03-mobile` precisam consumir o contrato (lista, formulário, `Idempotency-Key`,
  `versao`, pago/pendente, aviso de RN-014, 409 de conta/categoria arquivada/em uso e 413/429).

## Rodada de correções da revisão (F1-T03-api, 2026-11-29)

> Achados do `reviewer` (1 médio de evidência PG/CI e baixos 1–12) e do `security-auditor` (sem bloqueante/alto).
> Cada decisão abaixo segue o critério do `AGENTS.md`: menor mudança que preserve contrato/ADR e não enfraqueça
> teste.

### D85 — Teste do 409 no `DELETE` de lançamento (editar × excluir)
- **Contexto:** a tradução de `OptimisticLockingFailureException` no `excluir` não tinha teste; só o `PUT` tinha.
- **Opções:** (a) teste de repositório com duas transações e `latch`; (b) requisições HTTP concorrentes sem
  barreira (resultado não determinístico); (c) decorador `@Primary` do repositório que para a thread da exclusão
  entre o carregamento e o `delete`.
- **Escolha:** (c) em `LancamentosFinanceirosExclusaoConcorrenciaTests`: a exclusão HTTP para no `delete`, a
  edição concorrente é confirmada por outra conexão (`update ... versao = versao + 1`) e a exclusão segue. A
  resposta é 409 `CONFLITO_CONCORRENCIA` (nunca 500), o lançamento continua com a edição, a versão é 1 e **não há
  trilha `EXCLUIR`** da perdedora.
- **Motivo:** determinístico (sem `sleep`), exercita o serviço/handler HTTP de verdade e não altera código de
  produção; (b) deixaria a asserção frouxa — justamente o que o achado apontou.

### D86 — Expurgo de PII em uma transação por espaço
- **Contexto:** o job percorria usuários/espaços em **uma** transação; um espaço com problema abortava o run.
- **Opções:** (a) `@Transactional(REQUIRES_NEW)` com auto-injeção; (b) `TransactionTemplate` com
  `PROPAGATION_REQUIRES_NEW` no laço; (c) manter uma transação e capturar por espaço (não desfaria a transação
  suja).
- **Escolha:** (b): `ExpurgoPiiAuditoriaService` usa dois `TransactionTemplate` (leitura para listar espaços e
  `REQUIRES_NEW` para cada `expurgarEspaco`), expõe `expurgarEspaco(usuarioId, espacoId, corte)` com
  `@Transactional(REQUIRES_NEW)` para chamadas externas, agrega a contagem e loga um aviso sem PII quando um
  espaço falha (o run continua).
- **Motivo:** o `set_config(..., true)` exige transação e o contexto não pode vazar entre espaços; (a) depende de
  auto-proxy e esconde a fronteira; (c) não isola a falha. Testes: unidade (`ExpurgoPiiAuditoriaServiceTests`,
  com um espaço falhando) + H2 + PG com o role restrito.

### D87 — `ExpurgoPiiAuditoriaService.expurgar(corte)` recusa corte futuro
- **Contexto:** o método com corte explícito é usado por teste/operador; um corte futuro anonimizaria tudo.
- **Opções:** (a) tornar o método *package-private*; (b) validar `corte <= agora(UTC) − 6 meses`.
- **Escolha:** (b), com `IllegalArgumentException` antes de qualquer leitura/UPDATE; o teste cobre nulo, agora,
  `agora − 6 meses + 1 dia` e `agora + 1 ano`, provando que nada muda.
- **Motivo:** (a) impediria o teste do serviço (pacote de teste diferente) e o operador legítimo; (b) mantém a
  política do banco como autoridade (um desvio de relógio só adia) e ampliar a retenção segue exigindo
  migration/ADR (ADR-0012).

### D88 — Bean do job condicionado à flag
- **Escolha:** `@ConditionalOnProperty(name = "app.modulos.financas.habilitado", havingValue = "true")` no
  `ExpurgoPiiAuditoriaJob` (além do `@EnableScheduling` condicional). Teste com `ApplicationContextRunner`:
  flag ligada cria o bean; desligada/ausente não cria.
- **Motivo:** defesa em profundidade e boot limpo; com o módulo desligado não existe `@Scheduled` para expurgar.

### D89 — Teto de valor do lançamento
- **Contexto:** `Long.MAX_VALUE` era aceito (só não havia cálculo); um valor absurdo estouraria somas futuras e
  perde precisão no JavaScript.
- **Escolha:** teto de negócio de **R$ 100 bi** (`10_000_000_000_000` centavos) em
  `LimiteValorLancamento.TETO_CENTAVOS`, aplicado na borda (`@CentavosInteiros.maximo`, aditivo — o saldo
  inicial de conta mantém o padrão `long`) e no serviço (`VALOR_INVALIDO` com o campo). Acima do teto → 400;
  `Long.MAX_VALUE` deixa de ser aceito (CA-limite atualizado).
- **Motivo:** contrato simples e documentado, dentro do inteiro seguro do JS, muito acima de patrimônio pessoal
  real; protege F1-T05/Fase 3 sem mudar a representação (centavos `long`).

### D90 — Autoria técnica amarrada ao usuário do contexto (as duas colunas)
- **Escolha:** as políticas de INSERT **e** UPDATE de `lancamentos` exigem as duas colunas:
  `(criado_por IS NULL OR criado_por = nullif(current_setting('app.usuario_id', true), '')::bigint)` **e**
  `(atualizado_por IS NULL OR atualizado_por = ...)`. O serviço sempre grava o usuário autenticado e as
  fixtures podem gravar `NULL`. A anulação pela FK `ON DELETE SET NULL` (exclusão de conta) não passa pela
  política: o PostgreSQL executa as verificações de integridade referencial ignorando a RLS; o cenário PG
  `exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido` prova a anulação sem abortar o delete.
- **Motivo:** defesa em profundidade da trilha (um lançamento não nasce nem é assinado por outro usuário em
  nenhuma das colunas), sem ampliar o contrato; INSERT com `atualizado_por` alheio e UPDATE com `criado_por`
  alheio são `42501` (`PostgresRlsIsolationTests.lancamentosFinanceirosPorEspaco`).

### D91 — Defesa em profundidade da trilha: trigger genérico + sem índice global
- **Contexto:** o grant de coluna e a política protegem `organiza_ai_app`; um role com `UPDATE` de tabela
  (configuração futura errada) poderia reescrever conteúdo. O índice global em `ocorrido_em` era redundante.
- **Escolha:** trigger `trg_auditoria_financeira_somente_pii` (`BEFORE UPDATE`, `FOR EACH ROW`) que compara
  `to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id'` com o `OLD` (comparação genérica: cobre qualquer
  coluna atual/futura, sem lista fixa) e recusa escrever PII nova; o ator pode ir a `NULL` (FK da exclusão de
  conta) e não pode ser trocado. Teste PG com o superusuário; guarda estática (`RlsCoberturaMigracoesTests`)
  falha se o trigger voltar à lista fixa ou perder a exceção do ator. **Removido** o
  `idx_auditoria_financeira_ocorrido_em` da V011 (ainda não aplicada): o job filtra `espaco_id + ocorrido_em` e
  usa o `(espaco_id, ocorrido_em DESC)` da V008. Guarda estática de que não existe `GRANT UPDATE` de tabela e
  teste PG de `has_table_privilege(... 'UPDATE') = false`.
- **Motivo:** o trigger não substitui a política/coluna (primeira camada), apenas fecha o pior caso; a lista fixa
  envelheceria a cada coluna nova (e abortava a exclusão de conta pela FK); o índice novo só custaria escrita na
  tabela append-only.

### D92 — Rate limit antes do limite de corpo; chunked com limite real
- **Contexto:** o limite declarado rodava antes do rate limit, então um 413 não consumia cota (flood grátis); e
  `Transfer-Encoding: chunked` só era contido pelo parser.
- **Opções:** (a) rate limit antes do corpo (413 consome cota); (b) contador próprio de 413; (c) manter e
  documentar o residual.
- **Escolha:** (a) — `FinancasWebConfig` passa a registrar flag → rate limit → limite de corpo — **mais** um
  filtro `LimiteCorpoFinancasFiltro` (`@Order(LOWEST_PRECEDENCE - 100)`, depois do `AutorizacaoFilter`, cuja
  ordem ficou explícita em `LOWEST_PRECEDENCE - 1000`) que, para `POST/PUT/PATCH` sem `Content-Length`, drena no
  máximo 64 KB + 1, responde o mesmo 413 e consome a cota quando há identidade; dentro do limite, entrega o corpo
  ao MVC por um wrapper em memória. (b) criaria um segundo contador e mais um caminho de erro; (c) não fecha o
  vetor.
- **Motivo:** um corpo gigante nunca é caminho livre e o residual de chunked deixa de existir; custo para o
  usuário legítimo é 1 escrita quando ele realmente envia um corpo acima do contrato.

### D93 — `observacao` alinhada à `descricao` (sem `<`/`>`)
- **Escolha:** a observação recusa `<`/`>` na borda e no serviço (400 `DADOS_INVALIDOS`/`VALOR_INVALIDO` com o
  campo), mantendo NFC, 2000, sem controle (exceto `\n`/`\t`/`\r`) e sem invisíveis; teste HTTP e teste do
  serviço (defesa em profundidade).
- **Motivo:** o texto é devolvido cru para web/app; impedir HTML na borda evita depender de sanitização de cada
  cliente e alinha o contrato das duas colunas (a spec e o threat model foram atualizados).

### D94 — Lista sem paginação: risco aceito com dono (F1-T06)
- **Contexto:** o reviewer (médio #7) e o `security-auditor` (#1) apontaram lista sem teto e leituras fora do
  rate limit.
- **Escolha:** **não** inventar um contrato agora. A lista continua devolvendo todos os lançamentos do espaço;
  o risco fica registrado aqui, na spec (§11) e no PROGRESS com gatilho explícito **F1-T06**, que é dona de
  filtros/paginação e deve entrar com teste de volume. O único freio atual é o **`60 escritas/min`** das
  escritas (DD-02); leituras não consomem cota. Um `limit` defensivo opcional não foi adicionado para não fixar
  semântica antes da tarefa dona.
- **Motivo:** o volume do MVP é baixo (um espaço pessoal), a tarefa dona já está na fase e um campo novo sem
  `next`/ordenação estável viraria dívida de contrato.

### D95 — Guarda de log por instrução e com o handler do núcleo
- **Escolha:** `LogFinanceiroGuardaTests` passa a unir chamadas multilinha (parênteses balanceados, ignorando
  parênteses de string/char/text block/comentário) antes da checagem e a varrer também
  `config/ErrosApi.java` (handler de erro do núcleo). Controles positivos para multilinha e para o núcleo
  continuam obrigatórios.
- **Motivo:** a varredura por linha deixava um termo proibido escapar na continuação de uma chamada; o núcleo
  também loga e não pode receber dado financeiro. Nenhum teste foi afrouxado (o controle positivo e a contagem
  de arquivos permanecem).

### D96 — Evidência PG/CI e o que fica pendente
- **Escolha:** `bash scripts/verify-premium.sh` completo verde no H2 (contagem na spec §12/PROGRESS);
  `--postgres` continua **bloqueado no ambiente** (Ryuk/Colima) — **não** foi tentado nesta rodada. A evidência
  PostgreSQL dos CAs 13/14 (incluindo o job com role restrita, o trigger e a autoria técnica) é **condição de
  merge** no job `web-postgres`.
- **Motivo:** rodar `--postgres` sem Docker produziria "tudo ignorado" e daria falsa evidência; o CI é o lugar
  correto e já está configurado (`STACK.md`).
- **Aceitos só documentados (item 14):** XFF forjável (R5/F1-T10), retenção de IP/UA em
  `sessoes`/`auditoria_admin`/`tentativas_login` e o conteúdo da trilha (R16/R2, F3-T07) — conferidos no
  threat model/PROGRESS; o que faltava (R16) foi registrado.

### D97 — A1: trigger da trilha aceita o ator indo a NULL na exclusão de conta
- **Contexto (achado ALTO da 2ª rodada):** a FK `auditoria_financeira.ator_usuario_id ON DELETE SET NULL` executa
  um UPDATE de integridade referencial ao apagar o usuário. Com o trigger recusando qualquer mudança em
  `ator_usuario_id`, a exclusão de conta (LGPD) abortava quando a trilha estava num espaço que sobrevive (outro
  `DONO`/posse transferida).
- **Opções:** (a) remover a FK/a trilha do espaço compartilhado; (b) anular o ator na aplicação antes do delete
  (o `delete` de `usuarios` é da `ContaService`, fora do módulo); (c) permitir no trigger somente a transição
  para `NULL` e continuar recusando a troca por outro usuário.
- **Escolha:** (c), com `NEW.ator_usuario_id IS DISTINCT FROM OLD.ator_usuario_id AND NEW.ator_usuario_id IS NOT
  NULL`; a comparação genérica de conteúdo remove `ator_usuario_id` do JSONB comparado. `lancamentos.criado_por`
  e `atualizado_por` também são anulados pela FK; as políticas de INSERT/UPDATE continuam exigindo as duas
  colunas (D90) e o PostgreSQL ignora a RLS nas verificações de RI, então a anulação passa — provado no PG.
- **Motivo:** preserva a trilha (append-only) e o lançamento no espaço que sobrevive, cumpre a LGPD e não abre a
  troca de autoria; a alternativa (b) duplicaria a regra de FK no serviço do núcleo (que não importa `financas`,
  ADR-0002) e (a) perderia histórico. Teste PG obrigatório:
  `exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido` (204, ator `NULL`, conteúdo intacto, autoria do
  lançamento `NULL`, nada no espaço do terceiro); H2 cobre a trilha com ator nulo em `ExclusaoContaEspacoTests`.

### D98 — A2: formulário não é lido antes do 401/limite
- **Contexto:** `AutorizacaoFilter.getParameter("usuarioId")` e o `FormContentFilter` do Spring podiam ler/copiar
  `application/x-www-form-urlencoded` de PUT/PATCH antes do 401 e do limite de 64 KB (DoS pré-autenticação).
- **Escolha:** `spring.mvc.formcontent.filter.enabled=false` (a API não usa formulários; teste de contexto prova
  que o bean sumiu) e leitura manual do primeiro `usuarioId` da query string (`AutorizacaoFilter.usuarioIdDaQuery`,
  com a mesma decodificação do container: `%XX` e `+`; primeira ocorrência; falha de decode vira texto bruto e
  403). Testes: parser unitário (encoding/`+`/repetição/ausente), impersonação `%75suarioId` → 403, PUT/PATCH
  form sem token → 401 com socket que **não envia** o corpo declarado de 70 KB (se o servidor drenar, o teste
  estoura o timeout), POST form 70 KB autenticado em rota sem `consumes` → 413 e form chunked → 413.
- **Atualização D102 (verificação final):** o IDOR descoberto depois mostrou que o form em escrita não podia
  chegar ao controller; o `AutorizacaoFilter` passou a responder **415** pelo cabeçalho e os dois testes de 413 por
  form foram reescritos para 415 (o limite de 64 KB do **chunked JSON** continua provado em
  `LimiteCorpoChunkedCotaTests`/`LancamentosFinanceirosApiTests`).
- **Motivo:** fecha o vetor no ponto certo sem tocar nas rotas de Tarefas/Admin (elas continuam lendo
  `usuarioId` da query), sem parser próprio de formulário e com uma única regra de decodificação.

### D99 — A3/A9: 429 quando o chunked encontra a cota esgotada
- **Contexto:** o 413 do `LimiteCorpoFinancasFiltro` registrava a escrita e ignorava a `Decisao`; um cliente já
  bloqueado continuava recebendo 413 (sem `Retry-After`) e o caminho não consultava o rate limit.
- **Escolha:** usar a `Decisao` do `LimiteEscritasFinancas`: cota livre → 413 (uma escrita consumida); cota
  esgotada → 429 `MUITAS_REQUISICOES` + `Retry-After` (mesmo corpo do interceptor, extraído para
  `LimiteCorpoFinancasInterceptor.responder429`). O filtro responde e não chama a cadeia, então o interceptor
  não conta de novo. Testes: unidade da fronteira 65 536 aceito/65 537 recusado e prova de **uma** escrita
  consumida; HTTP com limite 1: 1º chunked grande 413, 2º 429, escrita pequena 429.
- **Motivo:** o corpo grande deixa de ser um caminho que fura o rate limit e a resposta fica coerente com as
  demais escritas, sem segundo contador.

### D100 — A5: condição do agendador/job usa o parser da flag
- **Contexto:** `@ConditionalOnProperty(havingValue="true")` é textual; `TRUE` ou `" true "` ligavam o módulo
  (`FeatureFlagFinancas`) mas não criavam o agendador/job — o expurgo de PII simplesmente não rodava.
- **Escolha:** `CondicaoModuloFinancas implements Condition`, lendo `FeatureFlagFinancas.PROPRIEDADE` e chamando
  `FeatureFlagFinancas.interpretar` (mesmo parser; valor inválido falha a inicialização com a mensagem do RC-11).
  Aplicada em `FinancasAgendamentoConfig` e `ExpurgoPiiAuditoriaJob`; teste com `ApplicationContextRunner` para
  `true`, `TRUE`, `" true "`, `false`, `FALSE`, `" false "` e ausente, conferindo agendador **e** job.
- **Motivo:** uma única interpretação da flag evita divergência entre módulo ligado e job ausente, sem
  dependência nova.

### D101 — A7: guarda de log pega camelCase, acessores e `logger`
- **Contexto:** `\bvalor\b` não pegava `valorCentavos`/`getDescricao`, e a chamada só reconhecia `log.`; um
  `logger.info(...)` passava.
- **Escolha:** `CHAMADA` aceita `log|logger` (case-insensitive); `TERMO_PROIBIDO` aceita prefixo/sufixo
  (`valorCentavos`, `getDescricao`, `getSaldo`, `userAgent`) e as formas de IP `ip`, `getIp`, `enderecoIp`,
  `ipAddress` sem casar "participação"/"script" (alternativas camelCase sensíveis à caixa). Controles positivos
  para todas as formas e neutro no `logger`; a varredura real continua verde.
- **Motivo:** o guarda cobre o que o código realmente escreve hoje e o que uma mudança previsível escreveria,
  sem proibir palavras comuns em mensagens neutras.

### D97–D101 — efeito no escopo
- Sem dependência, serviço externo, migration destrutiva ou mudança em CI/gate. A V011 continua aditiva e não foi
  aplicada; `--postgres` segue bloqueado no ambiente (Ryuk/Colima) e é condição de merge no CI (`web-postgres`).
- Riscos aceitos mantidos: R17 (stack trace do 500 pode conter a linha com valores em `PSQLException`, dono
  F1-T10/owner — não mexer no log global agora), a importação multipart futura precisa de carve-out **do limite de
  64 KB e da allowlist JSON** (F3-T04) e paginação segue na F1-T06.

## Verificação final de segurança da F1-T03-api (2026-11-29)

### D102 — Escrita com formulário é 415 (fecha o IDOR de `usuarioId` no corpo)
- **Contexto (achado ALTO da verificação final):** a correção A2 (D98) passou a ler o `usuarioId` só da query
  string. Mas `POST /api/tarefas/{id}/restaurar` usa `@RequestParam Long usuarioId`: com
  `application/x-www-form-urlencoded`, o Tomcat parseia o corpo e o `@RequestParam` recebe o valor do form. O
  filtro não vê o corpo, então um usuário B autenticado enviava `usuarioId=A` no form e restaurava a tarefa de A
  (IDOR, com dados de A na resposta).
- **Opções:** (a) mexer no `TarefaController`/`TarefaService` para ignorar o `usuarioId` de form ou derivá-lo da
  sessão (muda contrato de Tarefas e o escopo da fase, com risco de regressão no Mobile); (b) `getParameter` no
  filtro (volta a ler/drenar o corpo antes do 401); (c) recusar `form-urlencoded` em escritas **na borda**, pelo
  cabeçalho, com 415.
- **Escolha (primeira versão, ampliada por D107):** (c) no `AutorizacaoFilter`, depois do 401/RBAC e antes do
  controller: `POST`/`PUT`/`PATCH`/`DELETE` sob `/api/**` com `application/x-www-form-urlencoded` (com ou sem
  parâmetros/caixa) → 415 Problem Details `MIDIA_NAO_SUPORTADA`, sem tocar no corpo. JSON e GET/HEAD seguiam
  normais. **A revisão seguinte (security-auditor) mostrou que listar só form-urlencoded deixava dois ALTOS:**
  `multipart/form-data` também popula `@RequestParam` quando o container parseia as partes, e um valor malformado
  como `application/x-www-form-urlencoded;=x` escapava porque `MediaType.parseMediaType` lança
  `InvalidMediaTypeException` enquanto o Tomcat normaliza e parseia. A regra vigente é a **allowlist JSON de D107**
  (base do `Content-Type` precisa ser `application/json`; qualquer outra mídia com corpo é 415).
- **Motivo:** é a menor mudança que fecha o vetor em **toda** a API sem alterar o contrato de Tarefas além do
  necessário (form/multipart deixam de ser aceitos; a query `usuarioId` continua exatamente igual) e sem reabrir o
  DoS pré-autenticação (a decisão usa só os cabeçalhos; 401 continua primeiro).
- **Testes (atualizados por D107):** `AutorizacaoFilterParametrosTests` (unidade da allowlist, corpo declarado,
  base da mídia), `AutorizacaoFilterSegurancaTests.escritaComFormularioEh415` (401 sem token primeiro e 415
  uniforme inclusive em rota inexistente) e as regressões de Tarefas/Hábitos/Categorias em `PremiumApiTests`
  (B com `usuarioId=A` no form/multipart → 415, tarefa/dados de A intactos; caminho legítimo com `usuarioId` de A
  na query → 200). Os testes de 413 por form foram reescritos para 415; a prova do limite de 64 KB **chunked JSON**
  continua em `LimiteCorpoChunkedCotaTests` e `LancamentosFinanceirosApiTests`.
- **Efeito no escopo:** `--postgres` não é exigido para o 415 (H2 cobre); o limite de corpo e a cota continuam
  valendo para JSON. O 415 de form não consome cota (não há corpo lido nem controller); a regra é de
  método/mídia, uniforme e sem enumeração de rota. Documentado em `docs/USER-ACCOUNT-SECURITY.md`, threat model
  (S2/D1) e spec (CA-form).

### D103 — Expurgo: métodos internos package-private e teste PG pelo caminho público
- **Contexto (achado ALTO):** `2f285ff` removeu o `@Transactional` inerte, mas `expurgarEspaco`/`espacosDoUsuario`
  continuavam **públicos**; o teste PG chamava `expurgarEspaco` de fora, sem transação, e no PostgreSQL cairia no
  fail-closed do `ContextoEspacoRls` (o H2 não pega).
- **Escolha:** os dois métodos viram **package-private** (a fronteira é o `TransactionTemplate`; não há caminho
  transacional externo). O teste PG passa a exercitar só `expurgar(corte)`: linha antiga em dois espaços
  anonimizada nos dois, recentes intactas, conteúdo intacto, idempotência (2ª execução = 0) e falha simulada em um
  espaço (wrapper de `JdbcTemplate` que falha no UPDATE daquele espaço) com o outro concluído, o falho intocado e a
  contagem só do sucesso. O H2 removeu a chamada direta (a validação interna do corte continua na unidade do mesmo
  pacote).
- **Motivo:** elimina a possibilidade de um chamador externo (teste/serviço) aplicar `set_config`/UPDATE fora da
  transação e transforma a garantia em compilação, não em disciplina. ADR-0012 §6 e RC-09 atualizados.

### D104 — Autoria no espaço compartilhado: consequência consciente e gatilho F4-T01
- **Contexto:** a política de UPDATE de `lancamentos` (RC-11/A4) exige `criado_por` **e** `atualizado_por` nulos ou
  iguais a `app.usuario_id`. No espaço compartilhado da F4, um `EDITOR` que edite um lançamento do `DONO` recebe
  `42501`.
- **Escolha:** registrar como **consequência consciente** (não é bug silencioso) em ADR-0008 e na spec (RC-11), com
  gatilho explícito na **F4-T01** (política própria por papel/membro e/ou trigger de imutabilidade de
  `criado_por`, separando "quem criou" de "quem pode editar"). Nada muda agora: o espaço é pessoal e só o `DONO`
  escreve.
- **Motivo:** manter a defesa em profundidade da trilha hoje e não antecipar contrato de compartilhamento antes da
  tarefa dona.

### D105 — Prova A1 sob RLS com o role restrito
- **Contexto (achado MÉDIO):** o teste A1 (`exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido`) roda no
  contexto Spring **superusuário**; ele não provava que o `UPDATE` de integridade referencial (FK `ON DELETE SET
  NULL`) atravessa a RLS `FORCE` com `organiza_ai_app`.
- **Escolha:** novo cenário em `PostgresRlsIsolationTests` (`exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito`):
  com a conexão restrita, transfere a posse do espaço do titular para outro `DONO` (marca
  `app.transferencia_posse`), remove o vínculo, apaga `usuarios` e assere `ator_usuario_id`, `criado_por` e
  `atualizado_por` nulos, conteúdo/lançamento intactos e o outro espaço (autoria, trilha e conteúdo) intocado.
  Fixtures com `antes`/`depois` JSONB para o fingerprint da trilha.
- **Motivo:** é a evidência que o A1 exige (RI ignora a RLS, mas o trigger e o privilégio continuam valendo); roda
  no `web-postgres` (CI), como as demais.

### D106 — Higiene da verificação final
- Import morto `ConditionalOnProperty` removido de `FinancasAgendamentoConfig`; duas instruções coladas separadas
  em `ExclusaoContaEspacoTests`/`LimiteEscritasFinanceirasApiTests`; `docs/USER-ACCOUNT-SECURITY.md` atualizado
  (o filtro compara o `usuarioId` só da query e agora recusa form em escrita com 415).
- **Sem** dependência, migration, mudança de contrato de Tarefas (além de o form deixar de ser aceito) ou de gate.
  Mudanças em Tarefas: apenas a regressão em `PremiumApiTests` (nenhum arquivo de produção de Tarefas/Admin).

### D107 — Allowlist JSON para escritas com corpo (multipart e `Content-Type` malformado também são 415)
- **Contexto (achados ALTOS do security-auditor na rodada final):** a regra de D102 listava apenas
  `application/x-www-form-urlencoded`. (1) `multipart/form-data` também popula `@RequestParam` quando o
  `MultipartConfigElement` do Spring/Tomcat parseia as partes: B autenticado podia enviar a parte `usuarioId=A` em
  `POST /api/tarefas/{id}/restaurar` (sem query) e o controller usava o id de A. (2) Um `Content-Type` malformado
  como `application/x-www-form-urlencoded;=x` lançava `InvalidMediaTypeException` em `parseMediaType` e o filtro
  deixava passar; o Tomcat normalizava a base e parseia o corpo — mesmo IDOR.
- **Opções:** (a) acrescentar `multipart` e `text/plain` à lista de tipos proibidos (continua frágil: qualquer
  variação malformada ou tipo novo escapa); (b) manter `parseMediaType` com normalização própria (duplica a
  tolerância do container e arrisca divergência); (c) **allowlist**: escrita com corpo só passa se a base do
  `Content-Type` for `application/json`.
- **Escolha:** (c) no `AutorizacaoFilter`, depois do 401/403 e antes do controller. "Com corpo" =
  `Content-Length > 0` **ou** `Transfer-Encoding` presente (escritas sem corpo, como `DELETE`, seguem permitidas;
  `Content-Length` ilegível conta como corpo, fail closed). A base é o texto antes do primeiro `;`, com `trim` e
  minúsculas — **sem `parseMediaType`**. Qualquer outra coisa (form, multipart, `text/plain`, ausente, malformada)
  → **415 `MIDIA_NAO_SUPORTADA`**, mensagem do contrato MVC "Envie o conteúdo como application/json." e
  `Accept: application/json`, sem ler o corpo. Cadastro/login públicos usam a mesma checagem (são JSON). Não existe
  rota multipart no `src/main` (grep: só `consumes = APPLICATION_JSON_VALUE` em Finanças), então nenhum endpoint
  legítimo depende de multipart hoje.
- **Motivo:** allowlist falha fechado e não depende de enumerar vetores; a decisão é só de cabeçalhos (não reabre o
  401 sem drenar o corpo nem o limite de 64 KB) e preserva o caminho legítimo JSON + query exatamente como era
  (mesmo status/código/mensagem/`Accept` do 415 anterior do MVC, o que mantém o contrato de Tarefas e os testes PG).
- **Testes:** `PremiumApiTests.multipartComUsuarioIdDeOutroNaoRestauraTarefaAlheia` (parte `usuarioId=A`, sem query
  → 415, tarefa de A na lixeira; query legítima → 200), `midiaMalformadaNaoRestauraTarefaAlheia`
  (`application/x-www-form-urlencoded;=x` com corpo → 415 e nada restaurado),
  `jsonComCharsetEEscritaSemCorpoContinuamFuncionando` (JSON `charset` → 200; `DELETE` sem corpo → 204) e
  `multipartNaoAlteraHabitosNemCategoriasDeOutroUsuario` (mesmo vetor em `/habitos` e `/categorias` → 415, dados de
  A intactos). Unidade em `AutorizacaoFilterParametrosTests` (allowlist, `Content-Length`/`Transfer-Encoding` e base
  do `Content-Type`) e HTTP em `AutorizacaoFilterSegurancaTests`. Na flag desligada, `text/plain` passou de 404 do
  guard para **415 uniforme da borda** (antes do guard), o que não revela rota; os testes R7 foram ajustados.
- **Efeito no escopo:** a importação multipart da **F3-T04** precisa de carve-out explícito (rota com `consumes`
  próprio, limite de corpo próprio e sem `@RequestParam` de usuário). A dívida estrutural de Tarefas/Hábitos/
  Categorias (derivar o usuário de `request.getAttribute("usuarioAutenticado")` em vez de `@RequestParam`) fica
  registrada como **R18** com dono **F1-T10 ou tarefa própria**. Gate completo verde: **394 testes H2** e **234
  Karma**; `--postgres` segue bloqueado no ambiente e é condição de merge no CI (CA14).

### D102–D107 — efeito no escopo
- `--postgres` segue indisponível no ambiente (Ryuk/Colima) e é condição de merge no CI (`web-postgres`), agora com
  36 testes PG (17 do fluxo + 19 da base RLS).
- Gate completo (`bash scripts/verify-premium.sh`) verde com **394 testes H2** e **234 testes Karma**; nenhuma
  migration nova; Tarefas/Admin intactos no caminho legítimo (a borda só passou a recusar form/multipart/mídia
  inválida em escrita — JSON + query continuam idênticos — e a regressão correspondente foi ampliada).

## Entrega da parte `-web` (F1-T03-web, 2026-11-29)

### D108 — Escopo só web e carga conjunta das três listas
- **Contexto:** a tela precisa de lançamentos, contas e categorias para montar a lista e os selects; a API já entrega
  os três `GET`s com `incluirArquivadas` em contas/categorias.
- **Opções:** (a) três chamadas em `forkJoin` com uma única carga; (b) carregar sob demanda ao abrir cada select;
  (c) pedir uma rota agregada à API.
- **Escolha:** (a). `LancamentosFinanceirosComponent.carregar()` faz `forkJoin` de
  `LancamentoFinanceiroService.listar()`, `ContaFinanceiraService.listar(true)` e
  `CategoriaFinanceiraService.listar(true)`; qualquer falha exibe um único erro com "Tentar novamente" e esconde
  formulário/lista (não há tela com select incompleto). (c) mudaria o contrato já revisado; (b) espalharia estados
  de carga pela tela e deixaria a lista renderizar nomes ausentes.
- **Motivo:** é a menor mudança, uma chamada por recurso, com o servidor como autoridade e sem contrato novo.

### D109 — Pago/pendente como checkbox + data (`pagoEm`), sem booleano `pago`
- **Contexto:** o contrato usa `pagoEm: DATE` nulo = pendente (D75) e o rascunho da F1-T04 tem `pago` booleano.
- **Escolha:** a tela mostra "Já foi pago" (checkbox) e a data do pagamento só quando marcado; ao marcar, a data
  padrão é a data do lançamento (ou hoje, se a data ainda não for válida); desmarcar envia `null` e esconde o campo.
  O corpo **não** leva `pago` — só `pagoEm` —, mantendo uma única fonte de verdade. Não há relação obrigatória entre
  `data` e `pagoEm` (pagamento antecipado/atrasado é legítimo).
- **Motivo:** é o campo do modelo, evita dois estados divergentes e mantém o contrato da API intacto.

### D110 — Conta/categoria arquivada e natureza na tela
- **Contexto:** RF-09 permite editar um lançamento que já usa conta/categoria arquivada, mas recusa novo/troca; a
  categoria precisa ter a natureza do tipo (RN-071).
- **Escolha:** a tela carrega contas/categorias com `incluirArquivadas=true`, mas os selects oferecem só as ativas,
  **mais** a conta/categoria já usada pelo lançamento em edição (marcadas com "(arquivada)"); as demais arquivadas
  não aparecem. A categoria é filtrada pela natureza do tipo e, ao trocar o tipo, uma seleção incompatível é limpa.
  O servidor continua sendo a autoridade: 409/422 são exibidos e, na edição, encerram/recarregam como as demais
  concorrências.
- **Motivo:** espelha a regra na UX sem impedir o histórico editável nem oferecer dado novo em item retirado; a
  lista completa em memória também resolve o nome de um lançamento antigo.

### D111 — `Idempotency-Key`, payload e `versao`
- **Escolha:** mesma mecânica da F1-T01-web (D29/D38): chave por envio com impressão do `JSON.stringify` do payload,
  reusada só na retentativa idêntica e renovada após sucesso, alteração dos dados ou `401`; `POST` sem `moeda`
  (ausente = moeda da conta) e sem `pago`/`espacoId`; `PUT` completo com a `versao` lida.
- **Motivo:** uma única convenção de escrita financeira no módulo, já coberta por testes; omitir `moeda` evita 422
  desnecessário e o cliente não tem cálculo de câmbio.

### D112 — Lista plana, sem filtros/totais, e sinal de exibição
- **Contexto:** a API devolve todos os lançamentos em `data desc`/`id desc`; filtros/paginação são F1-T06 e saldos são
  F1-T05. Somar valores no cliente violaria "cálculo só no backend".
- **Escolha:** a tela desenha a lista na ordem do servidor, sem reordenar, filtrar ou paginar, e o resumo só conta
  itens ("N lançamentos · N pagos · N pendentes"). O valor é formatado por `formatarCentavos` e recebe o **prefixo
  de exibição** `+`/`-` derivado do tipo (RN-012) — nenhuma soma, subtração ou saldo. Centavos ímpares e o teto de
  R$ 100 bi são exibidos sem truncar.
- **Motivo:** respeita as tarefas donas e a ADR-0003/0009; o sinal é informação de direção, não aritmética.

### D113 — 409/404/401 e o 409 de registro em uso
- **Escolha:** na edição, 409 (concorrência/arquivada) e 404 encerram a edição, mostram a `message` do servidor e
  recarregam; no `POST`, 409/404/422/413/429 preservam o formulário e a chave pendente (um 409/404 ali pode ser
  conta/categoria arquivada ou a flag desligada); `401` reseta o formulário e descarta a chave. O 409 de
  conta/categoria **com lançamentos** (`CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`) já era exibido pelas
  telas de contas/categorias porque o tradutor usa `message` de 4xx para códigos desconhecidos; nenhum mapa novo em
  `problema-api.ts` (mudaria textos já testados) e as duas telas ganharam teste de regressão.
- **Motivo:** `message` já é o texto do produto (ADR-0007) e o comportamento segue o padrão da F1-T01/T02; duplicar
  os textos no mapa criaria duas fontes de verdade.

### D114 — Foco/aria e W4 reusados
- **Escolha:** foco no primeiro inválido (descrição → valor → data → pagamento → conta → categoria), no
  "Confirmar" da exclusão (setter do `@ViewChild`), de volta ao "Excluir" ao cancelar (`Escape`), no título da lista
  após excluir e no título do formulário após salvar; `role="alert"`/`role="status"`; `aria-invalid`/
  `aria-describedby` nos campos e nos textos de erro. Formulário e títulos **ficam montados durante a recarga** (o
  "Carregando…" é do corpo da lista), então o foco no título funciona também com resposta assíncrona — antes o
  `@if (carregando)` desmontava os `<h2 tabindex="-1">` e o `focus()` virava no-op. O `<form>` leva
  `autocomplete="off"` (A4). Nenhum valor/lista/observação vai para `localStorage`/`sessionStorage`; a tela comprova
  com `Storage.prototype.setItem` espionado e `length` zero.
- **Motivo:** é o padrão já provado nas telas de contas/categorias (D38/D41/D69) e fecha o W4 no novo caminho; o
  teste da rodada 1 usa `Subject` para provar o foco com recarga realmente assíncrona (antes os mocks `of(...)`
  escondiam o bug).

### D115 — Sem dependência/backend, gate e testes
- **Escolha:** nenhuma dependência nova, nenhum arquivo de backend/banco/migration/CI; `--postgres` não se aplica.
  Gate `--frontend` (tsc + build + Karma) e gate completo verdes — **276 testes Karma** (234 anteriores + 42:
  4 do serviço, 34 do componente, 2 das rotas, 1 em contas e 1 em categorias), 0 falhas; backend H2 inalterado.
  Nenhum teste existente enfraquecido: as expectativas da `financas-nav`/rotas foram ampliadas para o terceiro item
  e as duas telas ganharam cenários novos. **Não há cálculo financeiro novo** (só formatação/validação de
  representação): o laço de propriedades de `dinheiro.spec.ts` (1.000 valores) continua no gate e a tela cobre o
  teto/centavos ímpares sem aritmética — um teste de propriedades próprio não se aplica (D83).
- **Motivo:** o contrato já foi entregue e revisado na `-api`; concentrar o diff no módulo Finanças mantém
  Tarefas/Admin intactos e o risco restrito à borda de dinheiro.

## Correções da revisão/auditoria da F1-T03-web (rodada 1)

### D116 — Foco com recarga assíncrona, asserção vazia, aviso de conta e autofill
- **Contexto:** `reviewer` (1 médio + 1 baixo + cosmético) e `security-auditor` (A1–A7, sem bloqueante/alto).
  O médio: formulário e lista estavam **dentro** do `@if (carregando)`; toda recarga desmontava os títulos e o
  `focus()` pós-salvar/excluir caía no `body`, sem teste pegando (mocks `of(...)` síncronos). O baixo: a asserção
  do aviso de categoria usava um texto que não existe ("Nenhuma categoria de receita disponível."), então era
  sempre verdadeira. O cosmético: "Nenhuma conta ativa…" aparecia mesmo editando um lançamento cuja conta
  arquivada era legitimamente selecionável (D110).
- **Escolha:**
  - Formulário e ambos os títulos ficam **sempre montados** (como contas/categorias); o estado "Carregando…" e o
    erro de carga vão para o corpo do card da lista. `aplicarFocoDoSalvamento()` consome o foco pendente também no
    `error` da recarga. Dois testes novos com `Subject` (`next()` + `fixture.whenStable()`) provam
    `document.activeElement` no título do formulário após salvar e no título da lista após excluir; um terceiro
    cobre a recarga pós-salvamento que falha.
  - A asserção passou ao texto real ("Nenhuma categoria de receita ativa.") e o cenário positivo/negativo ganhou
    teste próprio: tipo com categoria ativa não mostra o aviso; tipo sem categoria ativa (inclusive quando só há
    arquivada) mostra o aviso e o link para categorias.
  - O aviso de conta passou a depender de `contasDisponiveis.length === 0` (e não de `contasAtivas`), com teste
    em que a única conta é a arquivada usada pelo lançamento em edição; os dois avisos de lista vazia também não
    aparecem quando a primeira carga falha (teste próprio, sem mensagem contraditória com o erro).
  - `<form autocomplete="off">` além da descrição (A4), com teste de atributo.
  - **Aceitos só registrados:** A1 (último fallback da chave sem Web Crypto) já está em D37 e no código; A2
    (`message` de 4xx desconhecido sanitizada) é o contrato compartilhado da F0-T08/W1/W6; A5 (paginação) é D94,
    dona F1-T06; A6 (rate limit por instância) é R6/D4; A7 (logout entre abas) foi registrado como **W10** no
    threat model e nas pendências do PROGRESS. Nenhum teste foi enfraquecido; Tarefas/Admin intocados. **283 testes
    Karma** (41 do componente) verdes no gate completo, backend H2 inalterado (394).
- **Motivo:** manter os títulos montados é a menor mudança que corrige a causa do foco sem `afterNextRender` nem
  estado extra, e alinha a tela ao padrão já revisado de contas/categorias; os testes com `Subject` fecham o falso
  verde apontado.

## Pendências registradas para a Fase 1/release (F1-T03-web)

- **`-mobile` pendente:** a tela web e o contrato §8 são a referência; o app vive no `organiza-ai`.
- **Paginação/busca (F1-T06):** a lista renderiza todos os lançamentos da API; quando o contrato paginar, a tela
  precisa de busca/filtro e "carregar mais" (mesmo risco aceito D94).
- **Saldos/totais (F1-T05):** não há soma na tela por decisão; o saldo realizado/previsto é do backend.
- **`--postgres`/CA14:** segue condição de merge no CI; esta parte não toca banco/backend.
- **Validação humana:** conferir no navegador a máscara de valor/data, o checkbox de pago, o aviso de RN-014 e o
  anúncio de erro com leitor de tela.

## F1-T04-api — transferências entre contas

### D117 — Escopo só `-api`, com V012 própria
- **Contexto:** a spec `F1-T04` cobre API, Web e Mobile; a sub-tarefa pedida é `F1-T04-api`. O rascunho dizia
  "constraint de transferência na migration da F1-T03 (ou V0xx próprio)".
- **Opções:** (a) alterar a V011 (já aplicada em ambientes de ensaio/CI); (b) criar `V012__financas_transferencias.sql`;
  (c) deixar só no Hibernate e adiar a migration.
- **Escolha:** (b). A V011 fica imutável; a V012 é aditiva e entra depois dela, antes do jar 4.0. O H2 continua
  gerando o schema pelas anotações, e a V012 é provada por guarda estática + PostgreSQL no CI.
- **Motivo:** migration publicada não é reescrita (regra do projeto); (c) faria o `ddl-auto=validate` de produção
  falhar nas colunas novas e não teria CHECK de par no banco.

### D118 — Contrato: `pagoEm`, 404 `NAO_ENCONTRADO`, sem `GET` por grupo e sem `Location`
- **Contexto:** o rascunho da spec usava `pago` booleano no request, 404 `RECURSO_NAO_ENCONTRADO`, expunha só
  POST/PUT/DELETE e um `versao:null` no exemplo de criação.
- **Opções:** seguir o rascunho ao pé da letra; ou alinhar ao contrato já entregue de lançamentos/contas.
- **Escolha:** request com `pagoEm` (DATE, nulo = pendente) + `data`; 404 com o código existente
  `NAO_ENCONTRADO` (mensagem "Transferência não encontrada."); POST sem `Location`; sem `GET
  /transferencias/{grupoId}` (a lista de lançamentos entrega as pernas).
- **Motivo:** D75 já fixou `pagoEm` como o status pago/pendente da F1 (o app/web da F1-T03 o usam); um `pago`
  booleano criaria dois campos para a mesma informação e o `pago_em` do modelo ficaria ambíguo. Trocar o código do
  404 quebraria o contrato das contas/categorias/lançamentos (D14) e daria dois códigos para "não existe". `Location`
  apontaria para uma rota que não existe. O exemplo de criação com `versao` foi corrigido na spec; o DTO não aceita
  `versao` na criação (campo extra é ignorado pelo Spring Boot; o contrato documentado é o mínimo).

### D119 — V012: colunas, CHECKs e índices do par
- **Contexto:** o modelo declara `grupo_transferencia_id UUID` e `direcao_transferencia VARCHAR(7)` (SAIDA/ENTRADA),
  e a integridade exige exatamente duas pernas por grupo.
- **Escolha:** `ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS` das duas colunas; `DROP`+`ADD` do
  `ck_lancamentos_tipo` incluindo `TRANSFERENCIA`; `ck_lancamentos_transferencia_obrigatoria` (tipo
  TRANSFERENCIA ⇒ grupo, direção e conta não nulos, categoria nula), `ck_lancamentos_transferencia_exclusiva`
  (grupo/direção nulos fora de TRANSFERENCIA) e `ck_lancamentos_direcao_transferencia` (SAIDA/ENTRADA); índice
  `(espaco_id, grupo_transferencia_id)` e índice único parcial `(espaco_id, grupo, direção)`.
- **Motivo:** o tipo não pode existir sem direção (a RN-012 depende dela) nem carregar categoria (RN-022); o único
  parcial impede duas pernas `SAIDA` no mesmo grupo (defesa contra duplicação/retry fora da idempotência). Nenhuma
  política nova: as 4 da V011 filtram a linha inteira por `app.espaco_id`, e o GRANT de tabela cobre as colunas
  novas; um espaço não vê/edita o grupo do outro (a FK composta garante que cada perna use conta do próprio espaço).

### D120 — Criação: par na mesma transação, ordem de validação e `SAIDA`/`ENTRADA`
- **Contexto:** RN-020 exige as duas pernas na mesma transação; CA3/CA-limite/RN-005 definem as recusas.
- **Escolha:** `TransferenciaService.criar` (1) resolve a origem e o destino dentro do espaço (404 NAO_ENCONTRADO,
  inclusive id de outro espaço), (2) recusa a mesma conta (422 `TRANSFERENCIA_MESMA_CONTA`, campo `contaDestinoId`),
  (3) recusa moedas diferentes entre as contas (422 `MOEDAS_DIFERENTES`, campo `contaDestinoId`) e `moeda` do
  request divergente (422 `MOEDA_INCOMPATIVEL`), (4) exige as duas contas ativas (409 `CONTA_ARQUIVADA`), (5) valida
  centavos > 0 até o teto, datas 0001–9999 e descrição com a mesma defesa do lançamento, (6) gera o UUID no servidor,
  grava `SAIDA` (conta de origem) e `ENTRADA` (conta de destino) com `saveAllAndFlush` e (7) registra a trilha.
- **Motivo:** carregar antes de comparar mantém o 404 indistinguível para id inexistente/de outro espaço (não
  confirma existência só porque os ids são iguais). O `saveAllAndFlush` em um único flush prova o rollback se a
  segunda perna falhar. O teto e os textos reutilizam a regra já revisada da F1-T03 (D78/D89).

### D121 — Edição/exclusão pela unidade (`grupoId`), com versão das duas pernas
- **Contexto:** RN-021 e CA4/CA5 pedem editar/excluir as duas pernas juntas; RN-103 pede controle otimista.
- **Escolha:** `PUT`/`DELETE /api/financas/transferencias/{grupoId}`. O serviço carrega o par do espaço (UUID
  inválido ou grupo inexistente/de outro espaço → 404), exige exatamente duas pernas (uma de cada direção; par
  corrompido é `IllegalStateException` → 500 explícito, nunca edição parcial silenciosa), compara a `versao` enviada
  com as duas e grava as duas com `saveAllAndFlush`; `OptimisticLockingFailureException` vira 409
  `CONFLITO_CONCORRENCIA` (inclusive DELETE × PUT). A edição mantém a conta já usada se ela estiver arquivada (D77)
  e recusa trocar para uma arquivada; excluir não pede versão (como no lançamento).
- **Motivo:** a unidade pública é o grupo; operar por id de perna exigiria o cliente saber qual perna editar e
  abriria o caminho de perna órfã. A versão nas duas pernas evita que duas abas editem valores diferentes e uma
  sobrescreva a outra.

### D122 — Auditoria por perna e retrato único
- **Contexto:** `auditoria_financeira.entidade_id` é BIGINT e o grupo é UUID; a trilha é lida por lançamento.
- **Escolha:** uma linha de trilha por perna (entidade `LANCAMENTO_FINANCEIRO`, operação `CRIAR`/`ALTERAR`/`EXCLUIR`)
  com o retrato contendo `grupoTransferenciaId`, `direcaoTransferencia`, valor, moeda, data, `pagoEm`, conta,
  categoria (nula), descrição e versão. O retrato foi extraído para `RetratoLancamento` e é compartilhado pelo
  serviço de lançamentos (mesmos campos; comportamento preservado).
- **Motivo:** manter `entidade_id` BIGINT correto e o histórico por lançamento (RN-112) sem criar uma entidade
  `TRANSFERENCIA` cujo id não caberia na coluna. Um registro só por grupo ficaria órfão de vínculo e não seria
  encontrável na consulta de histórico por perna.

### D123 — A rota de lançamento recusa perna de transferência (422 `TRANSFERENCIA_EM_PAR`)
- **Contexto:** `PUT`/`DELETE /api/financas/lancamentos/{id}` continuam existindo e aceitariam uma perna
  `TRANSFERENCIA`; o DTO do `PUT` só expressa RECEITA/DESPESA e a exclusão deixaria perna órfã.
- **Escolha:** o serviço de lançamentos carrega a entidade e, antes de qualquer validação, se `tipo =
  TRANSFERENCIA` lança `TransferenciaEmParException` (422 `TRANSFERENCIA_EM_PAR`, mensagem apontando a rota do grupo).
  Vale para `PUT` e `DELETE`; `GET` continua lendo. O `tipo` aceito na criação/edição de lançamento passa a ser
  explicitamente RECEITA/DESPESA.
- **Motivo:** 422 é regra de negócio (a operação não é permitida para esse recurso), não 404 (o recurso existe) nem
  409 (não há estado transitório). Impede a única forma de quebrar o par fora do serviço de transferências.

### D124 — Lista expõe `grupoTransferenciaId`/`direcaoTransferencia`
- **Contexto:** RF-03 pede uma linha por transferência na lista e a perna da conta ao filtrar; a F1-T03 já devolve
  lançamentos sem noção de grupo.
- **Escolha:** `LancamentoFinanceiroResponse` ganha os dois campos (nulos para RECEITA/DESPESA). O `tipo` da perna é
  `TRANSFERENCIA` e a categoria é nula; o web/app agrupa por `grupoTransferenciaId` e escolhe a perna exibida pelo
  filtro de conta.
- **Motivo:** aditivo no contrato (clientes existentes ignoram campos novos), sem rota/consulta extra e sem quebrar
  a lista ordenada por data/id. Uma lista separada de transferências duplicaria contrato e teste.

### D125 — Evidência: propriedades, rollback, concorrência e PG/CI
- **Contexto:** a tarefa é de risco e a spec pede teste de propriedades para o saldo total; o CA-limite pede provar
  que a falha da 2ª inserção não deixa perna órfã.
- **Escolha:** teste de propriedades com 200 valores aleatórios (semente fixa, incluindo R$ 0,01 e o teto) criando
  transferências reais no H2 e conferindo que a soma assinada das pernas é zero, que cada ponta tem o efeito oposto
  e que os campos são idênticos. Rollback provado com `@MockitoSpyBean` no repositório: o spy persiste a primeira
  perna pelo caminho real e falha a segunda, com `count(*) = 0` depois. Dois PUT concorrentes → 200/409. Isolamento
  por RLS e `ddl-auto=validate` no PostgreSQL ficam em
  `PostgresRlsIsolationTests`/`PostgresIntegrationTests`; **não rodam neste Desktop**
  (Ryuk/Colima) e são condição de merge no CI (`web-postgres`), como nas tarefas anteriores.
- **Motivo:** a soma assinada é exatamente o efeito da transferência (RN-012) e um laço de valores aleatórios pega
  erros de cópia entre as pernas; o spy é a única forma determinística de falhar a segunda inserção sem mexer na
  produção. Nenhum teste existente foi enfraquecido.

### D126 — Documentação e ordem de deploy (V012 antes do jar; initdb 12/13)
- **Escolha:** `database/migrations/README.md` e `docs/DEPLOY-VM-POSTGRESQL.md` listam a V012 como pré-requisito do
  jar 4.0 (depois da V011); o initdb do `PostgresIntegrationTests` monta `12-v012.sql` e passa os privilégios para
  `13-privilegios.sql` (as três guardas estáticas que citavam `12-privilegios.sql` foram atualizadas para o novo
  nome); `MODELO-DE-DADOS.md`/`ROADMAP-4.0.md`/`THREAT-MODEL.md`/`PROGRESS.md` ganham a seção da tarefa.
- **Motivo:** o jar com as colunas novas não sobe sem a V012 (`ddl-auto=validate`); a numeração do initdb precisa
  manter privilégios depois de todas as migrations financeiras, inclusive a nova.

## Correções da revisão/auditoria da F1-T04-api (rodada 1)

> `reviewer`: **APROVADO COM RESSALVAS** (2 médios + baixos/info); `security-auditor`: **SEM ACHADO
> BLOQUEANTE/ALTO** (1 baixo operacional na janela de deploy). Nenhum teste foi enfraquecido e nenhum contrato de
> sucesso mudou; o único comportamento novo é a versão vencida responder 409 antes das validações de entrada.

### D127 — Defesa de entrada compartilhada em `CamposLancamento`
- **Contexto:** `LancamentoFinanceiroService` e `TransferenciaService` repetiam `DESCRICAO_MAXIMA`,
  `TEXTO_UTIL`/`DESCRICAO_INVALIDA`, `descricao()`, `centavos()`, `data()`, `dataOpcional()`, `valorInvalido()` e o
  teto. Qualquer ajuste de mensagem/limite precisaria ser feito em dois lugares — o risco de divergir o contrato
  das pernas e do lançamento.
- **Opções:** (a) manter a duplicação; (b) extrair um utilitário público; (c) extrair um helper
  *package-private* no pacote `financas.service`, como `RetratoLancamento`.
- **Escolha:** (c). `CamposLancamento` concentra descrição (200, NFC, sem controle/invisíveis/`<`/`>`, com letra ou
  número), centavos (inteiro positivo até `LimiteValorLancamento.TETO_CENTAVOS`), data/dataOpcional
  (0001–9999) e `valorInvalido(campo, mensagem)`; os dois serviços só chamam o helper e `observacao`/`tipo`
  continuam no serviço de lançamento usando o mesmo `valorInvalido`. Mensagens e testes existentes não mudaram.
- **Motivo:** é a menor mudança que remove a duplicação sem ampliar a API pública do módulo nem mexer no
  `ErroCampo`/Problem Details; o padrão é o mesmo já usado para o retrato da trilha (D122).

### D128 — Versão única no `TransferenciaResponse` e 409 antes das validações no `PUT`
- **Contexto (médio):** a resposta da unidade usava `Math.max` das versões. Um par divergente (impossível pelo
  serviço, mas possível por SQL/corrupção) era mascarado: a resposta devolvia a maior versão e o `PUT` seguinte
  comparava com as duas pernas e respondia 409 para sempre. A checagem de versão também vinha **depois** de
  contas/moeda/valor/data/arquivamento, então uma sessão velha podia receber 422/404/409 enganoso.
- **Opções:** (a) manter `Math.max` e documentar a saída por exclusão; (b) exigir igualdade e falhar alto
  (`IllegalStateException`/500) como o resto do par; (c) escolher a versão da perna `SAIDA`.
- **Escolha:** (b). `TransferenciaResponse.de` exige as duas versões não nulas e iguais; divergência lança
  `IllegalStateException` ("as duas pernas precisam ter a mesma versão"). No `PUT`, `exigirVersao` roda logo
  depois de `carregarPar`, antes de resolver/validar conta, moeda, valor, data e arquivamento (a validação de forma
  do DTO continua na borda: payload malformado é 400 independentemente da versão). Testes:
  `TransferenciaResponseTests` (par válido, divergente e sem versão) e, no HTTP, versão vencida com mesma conta
  (antes 422) e conta inexistente (antes 404) → 409 `CONFLITO_CONCORRENCIA`, sem alterar o par.
- **Motivo:** é o único caminho que não esconde estado inconsistente nem gera 409 eterno; a versão vencida é o
  erro mais acionável para o cliente (recarregar), e a regra já era "a versão das duas pernas" na spec/D121.

### D129 — Provas de replay, auditoria e borda de valor
- **Contexto (baixos):** o replay do `POST` não asseria a ausência de `Location`; a trilha era lida em duas
  consultas e comparada por índice (frágil à ordem do banco); o CA-limite só testava `0`, decimal, string e
  `teto+1`; o `update` de moeda no teste não filtrava o espaço.
- **Escolha:** o replay assere `Location` ausente (D118); a trilha `ALTERAR` é lida por `JOIN` com `lancamentos`
  ordenada por `entidade_id` e asserida por **perna/direção** (`SAIDA`/`ENTRADA`, antes 50000 → depois 30000,
  direção presente nos dois snapshots); o CA-limite inclui `-1` e `-teto` no laço de 400; os `update
  contas_financeiras` filtram `id` **e** `espaco_id`.
- **Motivo:** a asserção por direção não depende de índice nem de ordem de retorno; o replay e os negativos são
  o contrato documentado que faltava provar; o filtro por espaço evita que o teste de um usuário altere outro em
  execução paralela/futura.

### D130 — Javadoc do initdb e da idempotência
- **Escolha:** `PostgresIntegrationTests` cita as migrations **V002–V012** e o initdb de `02-v002.sql` a
  `12-v012.sql`; `IdempotenciaFinanceira` tem um único Javadoc para `validarChave` (antes do efeito) e outro para
  `executar` (replay/corrida), sem dois comentários consecutivos.
- **Motivo:** documentação precisava refletir o initdb atual (12/13) e o Javadoc duplicado tornava ambíguo qual
  contrato pertencia a qual método; nenhuma linha de produção mudou.

### D131 — Janela de deploy §3.1 com a V012 e guarda ordenada
- **Contexto (baixo operacional do `security-auditor`):** a §3.1 listava V008–V011 nos passos 3/4 e o smoke test
  não exercitava a transferência; a guarda estática só procurava o nome `V012` no arquivo, sem provar a ordem
  exigida pelo `ddl-auto=validate`.
- **Escolha:** o passo 3 aplica **V008, V009, V010, V011 e V012 antes do jar 4.0** (V012 depois da V011; a V012
  herda RLS/`GRANT` de `lancamentos`); o passo 4 lista a V012 entre as migrations já no lugar; o smoke test
  inclui `POST /api/financas/transferencias` com `Idempotency-Key` → **201 e replay idêntico sem `Location`**, antes
  e depois da V007. `TransferenciasBaseTests` extrai o bloco da §3.1, localiza os passos 3 e 4 e assere
  `V011 < V012 < jar 4.0` no passo 3, V012 no passo 4 e a transferência/replay no smoke test.
- **Motivo:** a janela é a única evidência operacional da ordem que o `validate` exige; a guarda por posição
  dentro do bloco impede regressão silenciosa (nome presente fora de ordem não passa).

### D132 — Evidência da rodada e escopo
- **Escolha:** `bash scripts/verify-premium.sh` completo verde na árvore das correções — backend **423 testes H2**
  (420 + 3 de `TransferenciaResponseTests`), 0 falhas/erros/skips + `package` + tsc/build Angular + **283 Karma**,
  0 falhas. `--postgres` **não** foi tentado (Ryuk/Colima segue bloqueado); CA-isolamento e `ddl-auto=validate` da
  V012 continuam condição de merge no CI (`web-postgres`), como nas tarefas anteriores.
- **Sem** dependência, migration, mudança de contrato de sucesso, alteração de Tarefas/Admin ou de
  CI/gate/`AGENTS.md`/`opencode.jsonc`/`dev-standards`. Nenhum teste existente foi enfraquecido: os testes
  alterados ganharam asserções; os 3 novos cobrem o par divergente/sem versão.

## F1-T04-web — transferências na tela de lançamentos

### D133 — Escopo só `-web`, na mesma tela de lançamentos
- **Contexto:** a spec §9 fala em "aba Transferência em `financas/pages/lancamento-form`", mas o web da F1-T03
  entregou a tela em `financas/pages/lancamentos` (formulário e lista juntos). Criar rota/tela nova duplicaria a
  carga de contas/categorias e a lógica de idempotência.
- **Opções:** (a) rota nova `/financas/transferencias`; (b) terceira opção "Transferência" no seletor de tipo da
  tela existente; (c) modal separado.
- **Escolha:** (b). O seletor "Tipo" ganha "Transferência"; ao escolhê-la, o formulário mostra origem/destino e
  esconde categoria/observação, mantendo descrição, valor, data e pago/pendente. A lista ganha linha própria.
- **Motivo:** é a menor mudança que atende RF-01/RF-02/RF-03, reusa a carga conjunta e os padrões já revisados
  (problema-api, foco, W4) e não toca em rota, shell, Tarefas ou Admin. "Aba" é interpretada como modo do
  formulário, não como rota nova.

### D134 — Uma linha por transferência, consolidada no cliente
- **Contexto:** a API devolve **duas pernas** em `GET /lancamentos` (D124) e o cliente precisa desenhar uma linha
  (RF-03). A lista não tem filtro por conta nesta fase.
- **Escolha:** função pura `agruparLancamentos` em `financas/dominio/transferencias.ts`: agrupa por
  `grupoTransferenciaId`, mantém a posição da primeira perna na ordem do servidor (`data desc`, `id desc`), usa a
  perna `SAIDA` como origem e a `ENTRADA` como destino e ignora as demais pernas da linha. Par incompleto
  (menos de duas pernas, falta uma direção ou versões divergentes) vira linha "Incompleta", com editar/excluir
  desabilitados; nunca some da lista nem é somado.
- **Motivo:** o servidor garante o par (V012/serviço); o cliente não deve recalcular saldo nem esconder dado
  inconsistente. Sem filtro por conta, "mostrar a perna daquela conta" (RF-03) fica sem caso de uso e a F1-T06 é
  dona da paginação/filtros.

### D135 — Contrato de escrita da transferência
- **Escolha:** `POST /api/financas/transferencias` com `{contaOrigemId, contaDestinoId, valorCentavos, data,
  pagoEm, descricao}` + `Idempotency-Key`; `moeda`, `observacao`, `versao` e ids de espaço/usuário ficam fora do
  corpo (a moeda vem da conta, `pagoEm` nulo = pendente e a versão só existe no `PUT`). A chave segue o padrão
  D29/D111: por impressão digital do payload, reusada na retentativa idêntica e renovada após sucesso, alteração
  ou `401`. `PUT /{grupoId}` envia o mesmo corpo + `versao`; `DELETE /{grupoId}` não pede versão.
- **Motivo:** espelha o contrato da §8 e o comportamento já revisado da F1-T03; não inventa campo que a API não
  aceita (`observacao`/`moeda`/`pago`).

### D136 — Edição pela unidade, com o tipo travado
- **Contexto:** a unidade pública é o `grupoId`; um lançamento comum não pode virar transferência pelo `PUT` de
  lançamento (D123) e a perna de transferência não é editável por `/lancamentos/{id}`.
- **Escolha:** "Editar" na linha da transferência entra no modo Transferência com origem/destino/valor/data/
  `pagoEm`/descrição e o seletor de tipo **desabilitado**; `salvar` usa `PUT /transferencias/{grupoId}` com a
  `versao` da linha. `409`/`404` encerram a edição e recarregam (mensagem do servidor preservada); `401` reseta
  estado e chave. Ao editar um lançamento comum, "Transferência" não é oferecida no seletor.
- **Motivo:** mantém a integridade do par e espelha o 422 `TRANSFERENCIA_EM_PAR`; a versão é a das duas pernas
  (RN-103) e a falha de concorrência já tem tratamento padrão na tela.

### D137 — Contas arquivadas e mesma moeda
- **Escolha:** origem/destino novos só oferecem contas ativas; na edição, as contas já usadas pela transferência
  continuam selecionáveis (D77) e a conta de destino não oferece a de origem. O formulário valida origem ≠
  destino (mensagem no `contaDestinoId`, além do 422 do servidor) e mostra um aviso informativo (não bloqueante)
  quando as duas contas selecionadas usam moedas diferentes — a autoridade é o 422 `MOEDAS_DIFERENTES`.
- **Motivo:** evita a viagem ao servidor nos casos mais comuns sem duplicar a regra; moeda diferente é regra de
  domínio (RN-005) e continua sendo recusada na API.

### D138 — Erros e campos do Problem Details
- **Escolha:** `contaOrigemId` do `errors[]` marca a conta de origem (`contaId` do formulário) e `contaDestinoId`
  marca a de destino; `422` `TRANSFERENCIA_MESMA_CONTA`/`MOEDAS_DIFERENTES` chegam no `contaDestinoId` e são
  exibidos ali, com a `message` no topo. `409`/`404` na edição encerram e recarregam; na criação o formulário e a
  chave são preservados (mesmo comportamento da F1-T03); `413`/`429`/5xx usam o texto seguro do
  `traduzirErroApi`.
- **Motivo:** é o contrato real do backend (`TransferenciaMesmaContaException`/`MoedasDiferentesException` com
  `ErroCampo("contaDestinoId")`) e mantém o padrão de acessibilidade já revisado.

### D139 — Acessibilidade, foco e W4
- **Escolha:** foco no primeiro inválido na ordem descrição → valor → data → pagamento → origem → destino; foco no
  "Confirmar" da exclusão e retorno ao "Excluir" com `Escape`; foco no título da lista após excluir e no título do
  formulário após salvar; ações bloqueadas durante operação em voo/recarga; nenhum valor financeiro em
  `localStorage`/`sessionStorage`.
- **Motivo:** replica os padrões já aprovados nas telas de contas/categorias/lançamentos (WCAG 2.4.3, W4) sem
  introduzir componente novo de foco.

### D140 — Evidência de testes
- **Escolha:** testes de domínio da consolidação (ordem, par completo, incompleto, pernas isoladas), de serviço
  (URL/método/headers/`Idempotency-Key`) e de componente (criar, editar, excluir, 409/404/422/401, conta
  arquivada, mesma conta, idempotência, foco e W4). Os testes existentes ganham apenas os campos novos das
  fixtures; nenhuma asserção é removida ou enfraquecida.
- **Pendência de propriedades:** não há cálculo financeiro novo no cliente (só agrupamento e formatação), então a
  propriedade coberta é a da consolidação (cada perna aparece uma única vez e o par completo vira uma linha). A
  soma assinada zero já está provada na `F1-T04-api`.
- **Gate:** `bash scripts/verify-premium.sh --frontend` (tsc + build + Karma). `--postgres` não se aplica (sem
  backend/banco).

### D141 — Documentação da parte
- **Escolha:** spec `F1-T04` ganha a §12 com o que foi entregue, critérios `CA-web-*`, execução real e pendências;
  o roadmap segue 🟨 (falta `-mobile`) e o `PROGRESS.md` registra a parte `-web`.
- **Motivo:** mesmo formato das partes `-api`/`-web` anteriores e rastreabilidade para o `-mobile`.

## Correções da revisão/auditoria da F1-T04-web (rodada 1)

> `reviewer`: **APROVADO COM RESSALVAS** (5 baixos). `security-auditor`: **SEM ACHADO BLOQUEANTE/ALTO** (A1–A5).
> Correções aplicadas em commits separados por bloco, sem enfraquecer teste e sem tocar em backend/banco/Tarefas.

### D142 — Foco no campo marcado pelo servidor e aviso de erro focável (CA-web-9)
- **Contexto:** `tratarErroDeEscrita` gravava `errosServidor`, mas `focarPrimeiroInvalido` só olhava
  `controle.invalid`. Um 422 que marca `contaDestinoId` (mesma conta/moedas diferentes) ou `contaOrigemId` exibia o
  texto ao lado do select e deixava o foco onde estava; em erro sem campo (429/5xx/rede) o foco ficava no `body`.
- **Opções:** (a) manter só `controle.invalid`; (b) percorrer a ordem da tela considerando `invalid` **ou**
  `errosServidor`, e tornar o flash focável (`tabindex="-1"`) para receber o foco quando nenhum campo é conhecido;
  (c) `setTimeout` para focar depois do render.
- **Escolha:** (b). O `ViewChild("flashErro")` é um setter (mesmo padrão do "Confirmar") que aplica o foco quando o
  `@if (erro)` monta o aviso; com o aviso já montado, o foco é direto. A ordem continua a documentada em D139
  (tipo → descrição → valor → data → pagamento → conta → destino → categoria → observação); `tipo` só pode vir do
  servidor, porque o controle local nunca fica inválido. O flash ganhou `:focus` visível no CSS.
- **Motivo:** o campo marcado é a informação que o usuário precisa corrigir; recorrer ao aviso só quando não há campo
  evita anunciar duas vezes e mantém o leitor de tela no ponto certo (WCAG 2.4.3). (c) criaria dependência de tempo no
  teste e poderia focar um elemento que já saiu do DOM.
- **Testes:** `document.activeElement` no `contaDestinoId` (422 `TRANSFERENCIA_MESMA_CONTA`) e no `contaOrigemId`
  (422 de conta de origem), e foco no aviso (`role="alert"`, `tabindex="-1"`) no 500 sem campo. O teste do 422 de
  destino ganhou `aria-invalid`.

### D143 — Estado do par: `parcial` (perna faltando) × `divergente` (versões/pernas fora do par)
- **Contexto:** `TransferenciaConsolidada.completa` juntava dois problemas diferentes: perna faltando e versões
  divergentes (ou perna repetida). A lista chamava os dois de "Incompleta" e dava a mesma orientação, embora só o
  primeiro se resolve quando a outra perna aparece.
- **Opções:** (a) manter um booleano e trocar o texto para "Par inconsistente"; (b) expor `estado` com
  `completa`/`parcial`/`divergente` e textos próprios; (c) recalcular/corrigir o par no cliente.
- **Escolha:** (b). `estadoDoPar` classifica: sem `SAIDA` ou sem `ENTRADA` → `parcial`; com as duas direções mas
  `pernas.length !== 2` ou versões diferentes → `divergente`; caso canônico → `completa`. A lista mostra
  "Incompleta"/"Par incompleto" no parcial e "Versões divergentes" no divergente, com a orientação "recarregue a lista
  e tente de novo; se persistir, avise o suporte". `podeEditarTransferencia` passa a exigir `estado === "completa"`.
- **Motivo:** o cliente não pode inventar a perna que falta nem escolher uma versão (RN-103); separar o estado deixa
  a orientação correta e o teste do domínio distingue os dois casos. (c) esconderia a inconsistência em vez de
  sinalizá-la (D134).
- **Testes:** domínio com par divergente por versão e por perna repetida (dois testes, antes um só) e componente com
  badge, orientação e ações desabilitadas no divergente.

### D144 — Nome acessível da transferência com descrição, contas e data
- **Contexto:** os `aria-label` de editar/excluir/confirmar/cancelar usavam só a descrição. Duas transferências com a
  mesma descrição (ex.: "Transferência") geravam botões homônimos, e o leitor de tela/controle por voz não distinguia
  qual linha seria afetada.
- **Escolha:** `rotuloDaTransferencia` = `descrição (origem → destino, dd/mm/aaaa)`, usado nos quatro botões da linha.
- **Motivo:** WCAG 2.5.3 (rótulo no nome) e desambiguação sem esconder a descrição; o formato já é o da linha
  (`formatarDataApi`/nomes das contas), então não cria um vocabulário novo. Teste com duas transferências de mesma
  descrição prova rótulos distintos e completos.

### D145 — Cobertura dos caminhos de erro e do `Content-Type` (reviewer #2, security A4)
- **Contexto:** o 409 do `DELETE` da transferência e o 422 `MOEDAS_DIFERENTES` no `contaDestinoId` não tinham teste
  próprio; os specs de serviço não asseriam que o corpo objeto vira JSON, então uma regressão para formulário/texto
  só apareceria como 415 em produção.
- **Escolha:** testes novos para o `DELETE` com 409 (mensagem, confirmação fechada, foco no título e recarga) e para o
  422 `MOEDAS_DIFERENTES` (campo, `aria-invalid` e foco no select). Nos quatro specs de escrita, asserção de
  `detectContentTypeHeader() === "application/json"` — é o valor que o backend Angular usa para montar o header
  enviado; o objeto `HttpRequest` do `HttpTestingController` não carrega o `Content-Type` porque ele é calculado na
  serialização.
- **Motivo:** fecha a cobertura sem duplicar lógica; o `Content-Type` é contrato de borda (415 `MIDIA_NAO_SUPORTADA`)
  e agora está preso ao teste, como pediu o A4. Nenhuma asserção existente foi removida.

### D146 — Remoção de `readonly tipos`
- **Contexto:** o template usa `tiposDisponiveis` (que muda com a edição); `tipos` era o resto da versão anterior e
  não tinha leitor.
- **Escolha:** remover o campo. **Motivo:** menor superfície e uma única lista de opções; sem mudança de comportamento.

### D147 — Evidência e o flake do `AdminApiTests`
- **Escolha:** `bash scripts/verify-premium.sh` completo verde no HEAD de código (`a5c7d0f`): backend **423 H2**, 0
  falhas/erros/skips + `package` + tsc/build Angular + **313 Karma**, 0 falhas. A primeira execução full falhou em
  `AdminApiTests.adminManagesUsersButNotAdminsOrRoles` (login 401), teste que não toca o diff; `--backend` isolado e a
  segunda execução full passaram com os mesmos 423 testes. Registrado como **flake de ambiente**, sem mudança de
  teste/código. Detalhe: o helper de mensagens lê `-F`, porque o shell do modo autônomo não aceita múltiplos `-m`.
- **Motivo:** evidência honesta: o gate final está verde, e a falha intermitente não foi escondida nem "consertada"
  afrouxando o teste; a próxima sessão sabe que ela pode reaparecer.

### D148 — Risco aceito: chave de idempotência só em memória (A2) e A1/A3/A5
- **Contexto:** a `Idempotency-Key` da transferência vive no componente (D29/D111) e é perdida ao recarregar/fechar a
  aba. Se a resposta de uma criação se perder (queda/rede) e o usuário recarregar e reenviar, o servidor não tem como
  reconhecer o replay e a transferência pode duplicar. O auditor classificou como baixo (A2).
- **Opções:** (a) persistir em `sessionStorage` com TTL agora; (b) manter em memória e registrar o risco com dono;
  (c) persistir em `localStorage`.
- **Escolha:** (b). Registrado como **W12** no `THREAT-MODEL.md`, com dono **F1-T06/F1-T10** para avaliar
  `sessionStorage` com TTL. (a) contrariaria a W4 (nenhum valor/estado financeiro no storage) e ampliaria o escopo
  desta correção; (c) é pior (sobrevive ao logout). **A1** (fallback da chave) já é W11; **A4** foi fechado em D145;
  **A3/A5** (baixos/informativos) ficam registrados no threat model sem ação nesta parte.
- **Motivo:** a decisão de persistir a chave é de sessão/armazenamento e cruza tarefas (F1-T06/F1-T10); manter em
  memória é o comportamento já revisado nas telas anteriores e não cria regressão. O usuário vê a lista recarregada e
  pode conferir antes de reenviar.

## F1-T05-api (2026-11-30) — saldos realizado/previsto

### D149 — Escopo só `-api`, sem migration e com a tarefa 🟨
- **Contexto:** o roadmap marca F1-T05 com API ●, Web ● e Mobile ●; a regra é uma sub-tarefa por repositório. O
  cálculo é leitura sobre `contas_financeiras` e `lancamentos` (já criadas nas V009–V012).
- **Opções:** (a) só a API, deixando `-web`/`-mobile` pendentes; (b) adiantar a tela Angular; (c) criar tabela/view
  de saldo.
- **Escolha:** (a), **sem migration** (nenhuma tabela/índice/view) e com a tarefa 🟨 até as outras partes.
- **Motivo:** mesma regra das F0-T04/T08/T09 e F1-T01..T04; uma tabela de saldo materializado criaria segunda fonte
  da verdade e invalidação a cada escrita (a F1-T06/F1-T08 podem otimizar later com medição). O cálculo é derivado e
  autoritativo no backend (ADR-0003).

### D150 — Contrato: `GET /api/financas/saldos` com `data` e `incluirArquivadas`
- **Contexto:** RF-012 pede "saldo atual (realizado) e previsto (inclui pendentes até uma data)"; RF-060 (dashboard)
  consome total. O padrão do módulo é lista + `incluirArquivadas` (F1-T01) e ações explícitas.
- **Opções:** (a) rota por conta (`/contas/{id}/saldo`) + total; (b) uma leitura do espaço com a lista e os totais;
  (c) `GET /contas` ganhar os saldos (quebraria o contrato existente).
- **Escolha:** (b). `GET /api/financas/saldos?data=AAAA-MM-DD&incluirArquivadas=false` devolve `hoje`, `data`,
  `moeda`, `contas[]` e `totalRealizadoCentavos`/`totalPrevistoCentavos`; sem rota por conta, sem `versao` e sem
  `Location` (leitura pura, sem idempotência/trilha).
- **Motivo:** uma chamada atende a tela de contas e o dashboard; a rota por conta exigiria contrato/teste sem caso de
  uso (a lista já traz o id). `GET /contas` fica intacto (Tarefas/contratos existentes não regridem).

### D151 — RN-010/RN-011/RN-014 literais, com a âncora dupla do realizado
- **Contexto:** as regras definem realizado por `pagoEm ≤ D`, previsto ancorado no realizado **de hoje** e exclusão
  do que é anterior ao saldo inicial. Restavam bordas sem texto explícito.
- **Escolhas:**
  - `realizado(D) = saldoInicial + Σ pagos com data ≥ data inicial e pagoEm entre data inicial e D` (inclusive).
    O piso de `pagoEm` na data inicial evita contar duas vezes um pagamento que o saldo inicial já reflete; sem ele,
    um lançamento com competência depois da âncora e pagamento antes dela reduziria o saldo de novo.
  - `previsto(D) = realizado(hoje) + Σ pendentes com data entre a inicial e D` (inclusive). Pendente atrasada entra
    (é o literal); pendente depois de D não; D antes de hoje mantém a âncora no realizado de hoje.
  - Lançamento pago com `pagoEm > D` fica fora do realizado(D) e **não** entra no previsto(D) — a RN-011 projeta só
    pendentes. Registrado no contrato (§8.2).
- **Motivo:** seguir as RN ao pé da letra, inclusive nas bordas estranhas, evita inventar produto; as bordas ficam
  presas em testes determinísticos (CA-limite) para não mudarem por acidente.

### D152 — RN-012 no serviço; agregação por tipo/direção no SQL (sem `CASE`)
- **Contexto:** o sinal (receita/entrada soma; despesa/saída subtrai) poderia ir para o SQL (`CASE`) ou para o Java.
- **Escolha:** a consulta agrega `sum(valor_centavos)` **agrupada por tipo/direção**; `SinalLancamento` (pacote
  `service`, fechado e fail closed) aplica `+1/-1` e `Dinheiro.somar` acumula. O `switch` é exaustivo: tipo novo
  (F1-T07/F2) quebra a compilação e obriga a decidir o sinal — compra no cartão não entra no saldo de conta (RN-013).
- **Motivo:** `CASE` com enums varia entre H2/PostgreSQL e esconderia a regra no SQL; a agregação por grupo mantém a
  consulta portátil e o sinal testável em unidade (`SinalLancamentoTests`). Somas sempre em centavos inteiros, com
  estouro detectado (`Dinheiro`).

### D153 — RN-015: totais = exatamente as contas devolvidas
- **Contexto:** "arquivadas não somam no total do dashboard por padrão" admite ler o total como fixo (só ativas) ou
  como soma do que foi pedido.
- **Escolha:** `incluirArquivadas=false` (padrão) devolve só ativas e o total soma só elas; `incluirArquivadas=true`
  devolve também as arquivadas (com saldo calculado) e o total passa a somar exatamente as contas devolvidas.
- **Motivo:** o padrão cumpre a RN-015 e o dashboard (F1-T08) não precisa filtrar nada; quando o cliente pede
  explicitamente as arquivadas, um total que as ignore seria confuso e exigiria soma no cliente (proibido).

### D154 — RN-080: "hoje" no fuso do espaço, com `Clock` injetável
- **Contexto:** o cálculo depende do dia corrente; usar UTC ou o fuso do servidor erraria o dia para o usuário.
  `espacos.fuso` já existe (padrão `America/Sao_Paulo`).
- **Escolha:** `LocalDate.now(relogio.withZone(ZoneId.of(espaco.getFuso())))`, com o construtor público do serviço
  injetando `Clock.systemDefaultZone()` e um construtor package-private para teste com relógio fixo. Fuso
  ausente/inválido no banco → `IllegalStateException` (500 genérico), nunca um dia errado em silêncio.
- **Motivo:** a resposta devolve `hoje` e `data` para o cliente não recalcular fuso; o relógio controlado permite
  provar São Paulo × Tóquio no mesmo instante sem depender da hora da suíte.

### D155 — Performance: 2–3 consultas agregadas por conta, sem índice/migration novo
- **Contexto:** o dashboard vai chamar o endpoint com frequência; carregar todos os lançamentos na memória não escala.
- **Escolha:** por conta, no máximo três agregações (`pagos ≤ data`, `pagos ≤ hoje` quando difere, `pendentes ≤ data`),
  cobertas pelo índice `(espaco_id, conta_id, data)` da V011; sem `N+1` de linhas e sem migration. A consulta única
  por `join` com as contas e as medidas de p95 ficam com **F1-T08/F1-T10** se a medição pedir. A leitura roda em
  `READ COMMITTED` como o resto do módulo: cada conta é consistente, mas uma escrita concorrente entre duas
  consultas pode deixar o **total** de um snapshot levemente defasado — aceitável para leitura de tela (o cliente
  recarrega); se a F1-T08 exigir foto única, avaliar `REPEATABLE READ` só nessa leitura.
- **Motivo:** simplicidade e portabilidade agora; criar índice/migration para um ganho não medido contraria o "menor
  mudança" e o custo de deploy manual. O volume pessoal do MVP é compatível com poucas consultas indexadas.

### D156 — `data` como texto validado na borda (400 `VALOR_INVALIDO` + `errors[data]`)
- **Contexto:** `@RequestParam LocalDate` depende do formato configurado (ISO × localizado) e devolveria
  `REQUISICAO_INVALIDA` genérico, sem campo.
- **Escolha:** o controller recebe `String`, aceita `AAAA-MM-DD` estrito (ano 0001–9999), vazio/ausente = hoje e erro
  como `ValorInvalidoException` com `errors[data]` — o web já traduz por campo (F0-T08). O serviço repete a faixa
  (defesa em profundidade).
- **Motivo:** contrato determinístico independente de locale e mensagem por campo, sem depender de configuração
  global de conversão; `?data=` vazio não vira erro (mesma tolerância das listas).

### D157 — Domínio: `MovimentoSaldo` + `CalculadoraSaldo.calcular` (referência) e `compor` (produção)
- **Contexto:** a skill `organiza-financas-dominio` exige "função pura do domínio igual à consulta SQL, comparadas em
  teste"; o serviço precisa ser eficiente (D155).
- **Escolha:** `CalculadoraSaldo.calcular` implementa as RN sobre movimentos individuais (usada na comparação e em
  cálculos pontuais) e `CalculadoraSaldo.compor` concentra as fórmulas de realizado/previsto a partir das somas já
  filtradas — é o que o serviço chama. `MovimentoSaldo` carrega centavos **assinados**, data e `pagoEm`; o domínio
  não importa os enums do JPA (Java puro, `ArquiteturaModulosTests`).
- **Motivo:** a fórmula fica num único lugar, o caminho de produção não carrega lançamentos e a consulta agregada tem
  uma implementação de referência independente comparada em teste HTTP (15 movimentos aleatórios com semente fixa).

### D158 — Testes: 41 H2 novos, propriedades e cenários PostgreSQL
- **Contexto:** cálculo financeiro exige propriedades (AGENTS.md) e toda RN precisa de teste nomeado; a RLS/paridade
  depende de PostgreSQL.
- **Escolha:** `CalculadoraSaldoTests` (14), `CalculadoraSaldoPropriedadesTests` (6 propriedades × 200 casos),
  `SinalLancamentoTests` (4), `SaldoFinanceiroServiceTests` (8 — fuso, sinal/totais, RN-015, data, fuso inválido,
  moeda corrompida, espaço vazio), `SaldosFinanceirosApiTests` (7 HTTP) e `SaldosFinanceirosFlagDesligadaTests` (2); cenário de saldos
  no `PostgresIntegrationTests` (fluxo + isolamento) e `saldosAgregadosPorEspaco` no `PostgresRlsIsolationTests`
  (agregação sob RLS com o role restrito). `--postgres` fica como condição de merge no CI se o ambiente local não
  tiver Docker.
- **Motivo:** cobre as bordas (âncora, pago futuro, pendente atrasada, D antes de hoje, arquivadas, negativo, 1
  centavo, bissexto, 9999, data inválida), o contrato e a comparação função pura × SQL; propriedades protegem a
  soma de dezenas de movimentos aleatórios.

### D159 — Documentação e sem ADR nova
- **Contexto:** a tarefa introduz contrato novo e cálculo financeiro, mas não muda dependência, schema ou padrão
  arquitetural; segue ADR-0003 (dinheiro), ADR-0006 (RLS) e ADR-0007 (erros).
- **Escolha:** spec `docs/specs/F1-T05-saldos.md` com contrato §8 e entrega §12, roadmap 🟨, `PROGRESS.md` e estas
  decisões; **sem ADR** e sem tocar em `opencode.jsonc`/gate/CI.
- **Motivo:** ADR é para decisão arquitetural relevante (AI-GUIDELINES §1.5); aqui as escolhas são de contrato e
  semântica de regra, já registradas na spec e nas decisões do modo autônomo (D150–D157).

### D160 — Moeda corrompida no banco falha alto (500), não como 400 de entrada
- **Contexto:** `Moeda.de` lança `MoedaInvalidaException` (400), o que faz sentido para entrada do cliente. No
  cálculo de saldo, a moeda vem de `espacos.moeda_padrao`/`contas_financeiras.moeda` (dado gravado), não do request.
- **Opções:** (a) deixar vazar o 400; (b) converter para `IllegalStateException` (500 genérico) com contexto.
- **Escolha:** (b), num único helper `moeda(codigo, contexto)`; teste unitário cobre moeda inválida da conta e do
  espaço (`moedaInvalidaFalhaAlto`).
- **Motivo:** um 400 diria ao cliente "sua requisição está errada" quando o código inválido está no banco; falhar
  alto em 500 sem detalhe é o comportamento fail closed do projeto. A validação de entrada continua 400/422 nas
  escritas (D4).

### D161 — Moeda da conta ≠ moeda do espaço e data inicial nula falham alto antes da consulta
- **Contexto:** a soma de `Dinheiro` de moedas diferentes lança `MoedaIncompativelException` (422 de entrada), mas a
  moeda vem do banco; e o JPQL com `pagoEm >= :dataSaldoInicial` nulo devolve vazio, fazendo o saldo cair no inicial
  em silêncio. A referência (`CalculadoraSaldo.calcular`) lança nesses dois cenários.
- **Opções:** (a) deixar a soma/consulta decidirem; (b) validar no início de `saldoDaConta` e lançar
  `IllegalStateException` com contexto.
- **Escolha:** (b): a moeda da conta precisa ser igual à do espaço e `dataSaldoInicial` não pode ser nula; as duas
  guardas rodam **antes** de qualquer consulta a lançamentos. Unitários provam `verifyNoInteractions(lancamentos)` e
  um teste H2 corrompe `contas_financeiras.moeda` e confere 500 `ERRO_INTERNO` sem detalhe.
- **Motivo:** dado corrompido é falha de servidor (500), nunca 422 que culpa a requisição; e saldo silenciosamente
  errado contraria o fail closed do módulo (D160).

### D162 — DTO de saldo montado no serviço (`SaldosResponseMapper`)
- **Contexto:** `SaldosResponse`/`ContaSaldoResponse` importavam `SaldosDoEspaco` (pacote `service`), invertendo a
  direção `dto → service`.
- **Escolha:** os records ficam só com primitivos/`model`; a montagem vai para `SaldosResponseMapper`, público no
  pacote `service`, chamado pelo controller. `ArquiteturaModulosTests.dtoNaoDependeDoServico` proíbe o import
  `financas.service` em `dto`.
- **Motivo:** mantém a borda dependente de contrato, não de implementação, e impede regressão por teste de
  arquitetura; sem mudança no JSON.

### D163 — Relógio fixo no HTTP/PG, comparação com transferência e RLS em SQL equivalente
- **Contexto:** os valores de `previsto` embutem `realizado(hoje)`; a suíte dependia da data da máquina e um pendente
  em 2099 viraria bomba-relógio. A comparação agregada × função pura não exercitava o sinal de `TRANSFERENCIA`.
- **Escolha:** `Clock` virou bean (`RelogioConfig`), injetado no serviço; H2 e PG substituem por `RelogioAjustavel`
  (`@TestConfiguration` + `@Primary`) com o dia fixo 29/11/2026. O teste
  `previstoIndependenteDoRelogioDaMaquina` roda o endpoint com relógio em **2025** e **2027** e calcula o esperado com
  `CalculadoraSaldo.calcular` a partir do `hoje` devolvido. A comparação agregada ganhou uma transferência paga (uma
  perna por conta) e mapeia o sinal de `TRANSFERENCIA` de forma independente no teste. O cenário de RLS continua em
  SQL equivalente na conexão crua do role `organiza_ai_app` — usar o mesmo JPQL exigiria segundo
  datasource/repositório; registrado para a F1-T10.
- **Motivo:** testes determinísticos em qualquer data (passado/futuro), cobertura do sinal que a RN-012 acrescentou
  e registro explícito do que o teste de RLS prova (política no banco) versus o JPQL (filtro de espaço na aplicação).

### D164 — Borda do total com conta arquivada e fator de medição vão para a F1-T08
- **Contexto:** o total é a soma exatamente das contas devolvidas (D153). Com `incluirArquivadas=false`, uma
  transferência com uma perna em conta arquivada entra só pela perna ativa, então o total varia pelo valor da
  transferência mesmo sem criação/destruição de dinheiro (CA3 vale para as contas visíveis). A medição de p95 também
  precisa do custo real do endpoint.
- **Escolha:** não mudar o contrato agora; documentar a borda na spec §8.2/§12.5, no PROGRESS e no roadmap como item
  da **F1-T08**, junto da decisão de produto (total de todas as contas, arquivadas em bloco separado ou exclusão do
  par). A medição da F1-T08 passa a incluir o fator **nº de contas × 2–3 consultas por conta**; D155 confirmada
  (GET fora do rate limit de escritas, sem índice/migration novo).
- **Motivo:** o comportamento atual é o literal de D153/RN-015 e mudá-lo sem produto seria uma decisão nova; registrar
  a borda evita que o dashboard a descubra em produção.

### D165 — Estouro na leitura vira 500 (dado do banco); teto do saldo inicial fica com a F1-T10/owner
- **Contexto:** a F1-T01 aceita qualquer `long` em `saldoInicialCentavos` (o `@CentavosInteiros` só confere o
  intervalo de `long`: `Long.MAX_VALUE` passa) e o teto de R$ 100 bi da F1-T03 vale só para o valor do lançamento.
  Uma conta com `Long.MAX_VALUE` mais uma receita paga de 1 centavo estoura em `Dinheiro.somar`, e o
  `EstouroAritmeticoException` (422) vazava pelo `GET /api/financas/saldos`, culpando a requisição por um estado
  gravado no banco — contra D160/D161 (dado do banco = 500).
- **Opções:** (a) aplicar teto ao saldo inicial (ex.: `2^53-1`, limite de inteiro exato em JavaScript); (b) converter
  `EstouroAritmeticoException` em falha alta na leitura e manter o contrato da F1-T01; (c) os dois.
- **Escolha:** (b) nesta verificação. O serviço converte o estouro em `IllegalStateException` (`falhaAlta`), coberto
  por unitário (original preservado como suprimido) e HTTP (conta `Long.MAX_VALUE` + receita paga de 1 centavo →
  500 `ERRO_INTERNO` com `correlationId`, sem ecoar valores). O `falhaAlta` também fechou o mesmo vazamento da moeda
  corrompida (D160): o `ExceptionHandlerExceptionResolver` do Spring procura handler na **cadeia de causas**, então
  um `ErroDominio` como causa voltava 400/422; o original passa a ir como **suprimido** e o HTTP de `moeda` inválida
  ganhou teste. (a) fica como pendência com dono **F1-T10/owner**: decidir o teto (proposta `2^53-1`) para o saldo
  inicial, a migração de contas acima dele e o efeito nos clientes.
- **Efeito nos clientes (`> 2^53-1`):** os centavos vão no JSON como número; em JavaScript (web e mobile) um inteiro
  acima de `2^53-1` perde precisão ao ser lido (`9223372036854775807` chega como `9223372036854776000`), então o
  cliente pode exibir um valor diferente do gravado. A web já mostra `—` para valor não seguro na tela de contas
  (F1-T01-web); a conta com movimento que estoura agora falha em 500 em vez de 422, e a conta parada ainda devolve o
  número impreciso. O cálculo no servidor continua exato; o teto é decisão de contrato da F1-T10, não desta correção.
- **Motivo:** 422 numa leitura não descreve nada que o cliente possa corrigir e expõe um número interno; 500 mantém o
  fail closed sem mudar o contrato da F1-T01 no meio da fase. O teto mexe na criação (web/mobile) e exige decisão do
  dono do produto, por isso fica registrado com dono e **não** é aplicado aqui.

## F1-T05-web (2026-11-30) — saldos realizado/previsto na tela de contas

### D166 — Escopo só `-web`, na tela de contas, sem rota nova
- **Contexto:** o roadmap marca F1-T05 com API ●, Web ● e Mobile ●; a regra é uma sub-tarefa por repositório. A spec
  §9 diz "saldo por conta na tela de contas e/ou resumo" e a F1-T08 é a dona do dashboard (RF-060).
- **Opções:** (a) tela nova `/financas/saldos` com item na sub-navegação; (b) card de saldos na tela `/financas/contas`
  e valores nas linhas existentes; (c) um resumo só no topo, sem valor por conta.
- **Escolha:** (b). A tela de contas já lista as contas do espaço (inclusive arquivadas) e o contrato devolve o saldo
  por conta e os totais; o card novo no topo resume, e cada linha ganha realizado/previsto. Sem rota, sem item de
  navegação e sem tela duplicada.
- **Motivo:** é a opção que menos muda o que existe (D1/D26/D45), entrega o RF-012 junto da conta que o usuário já vê e
  deixa o dashboard (agregação visual, tendências e p95) com a F1-T08. (a) criaria navegação para uma leitura que cabe
  na tela de contas; (c) esconderia o saldo da conta que o usuário está olhando.

### D167 — Data explícita com "Ver saldo"/"Hoje" e `hoje` do servidor no campo
- **Contexto:** o contrato aceita `data` opcional (padrão = hoje no fuso do espaço, RN-080) e devolve `hoje` e
  `data`; o navegador pode estar em outro fuso. `app-campo-data` emite `null` a cada tecla incompleta, então aplicar
  por `valueChanges` dispararia consultas por tecla e poderia usar uma data parcial como "hoje".
- **Opções:** (a) aplicar automaticamente a cada mudança válida (com debounce); (b) botão "Ver saldo" aplica a data
  digitada e "Hoje" consulta sem `data`; a primeira carga também omite `data`; (c) inicializar o campo com
  `dataHojeApi()` do navegador.
- **Escolha:** (b). A primeira consulta não envia `data`; ao voltar, o campo exibe o `hoje` **devolvido pelo servidor**
  (não a data da máquina). "Hoje" consulta de novo sem `data` e atualiza o campo com a resposta. A data aplicada é
  guardada separada da digitação (D171).
- **Motivo:** elimina requisição por tecla, mantém o fuso autoritativo no servidor e deixa o `?data=` vazio como caso
  de "hoje" sem inventar uma data no cliente. O campo continua sendo o `app-campo-data` da F0-T08 (máscara e
  "Data inválida."), e o botão "Hoje" dá o caminho de volta sem obrigar o usuário a digitar.

### D168 — Totais e linhas exatamente como o servidor devolveu; zero soma no cliente
- **Contexto:** o contrato devolve `totalRealizadoCentavos`/`totalPrevistoCentavos` como soma exata das contas
  devolvidas (D153/RN-015), e a tela tem a tentação de conferir/somar as linhas.
- **Escolha:** exibir os totais e os valores por conta **literalmente**; o cliente não soma, não subtrai e não
  recalcula. `incluirArquivadas` é o único controle: desmarcado (padrão), a conta arquivada não recebe linha de saldo
  e não entra no total; marcado, entra na lista e no total (RN-015). A dica do card explica que o total soma as contas
  exibidas.
- **Motivo:** ADR-0003 e a skill `organiza-financas-dominio` proíbem cálculo de regra no cliente; o servidor é a
  fonte única. Assim o comportamento da borda de transferência com perna arquivada (D164) é o do contrato, sem a tela
  "corrigir" o total por conta própria.

### D169 — Saldos por conta na lista existente e resumo no topo
- **Contexto:** a lista já mostra "Saldo inicial ... em ..." e separa ativas/arquivadas; o card de saldos precisa
  conversar com essas linhas.
- **Escolha:** o card "Saldos" mostra a data de referência, os dois totais e a dica de RN-015/RN-011; cada linha da
  lista ganha "Realizado ... · Previsto ..." quando a conta está na resposta de saldos. Conta arquivada fora do saldo
  por padrão mantém só a linha de saldo inicial. O texto do topo ("o saldo inicial é a base dos saldos que chegam nas
  próximas versões") é atualizado para dizer que o cálculo já existe e é do servidor.
- **Motivo:** evita um segundo bloco de nomes/valores repetindo a lista e deixa claro por que uma arquivada pode não
  ter a linha de saldo. A data e os totais ficam no topo, onde o usuário escolhe o horizonte.

### D170 — Erros dos saldos independentes da lista; `errors[data]` no campo
- **Contexto:** a tela tem duas leituras (lista e saldos); uma falha de saldo não pode inutilizar a gestão de contas.
- **Escolha:** estados separados (`saldosCarregando`, `erroSaldos`): erro de saldo mostra "Não foi possível carregar
  os saldos" com "Tentar novamente os saldos" e mantém a lista; `400` com `errors[data]` marca o campo de data
  (mensagem do servidor), e data vazia/inválida no submit não chama a API (mensagem local + foco). `401` continua
  tratado pelo interceptor; nenhum valor/estado financeiro vai para storage (W4).
- **Motivo:** segue os estados obrigatórios do frontend e o contrato de erro por campo da F0-T08/ADR-0007, sem
  esconder a causa real nem esvaziar a tela por uma leitura secundária.

### D171 — Data aplicada × digitação e recarga após escrita de conta
- **Contexto:** criar/editar/arquivar/excluir conta muda os saldos; o botão "Atualizar" e as recargas pós-escrita
  precisam consultar de novo. Ao mesmo tempo, a recarga em segundo plano não pode usar uma data que o usuário está
  digitando (ainda inválida) nem sobrescrever o campo.
- **Escolha:** `dataAplicada` guarda a `data` da última resposta e é o que as recargas em segundo plano (Atualizar,
  pós-escrita, checkbox de arquivadas) enviam; o campo só é escrito pela primeira carga, por "Ver saldo" e por
  "Hoje". O "Atualizar" da página recarrega lista e saldos; as ações de escrita da conta também.
- **Motivo:** o saldo nunca fica defasado depois de uma escrita, e a digitação em andamento não vira consulta nem é
  apagada por uma recarga. A `data` da resposta é sempre a fonte para o rótulo "Realizado/Previsto em ...".

### D172 — Testes e evidência
- **Contexto:** a parte não tem cálculo (o backend calcula); a regra da tela é apresentação/contrato.
- **Escolha:** spec do serviço (GET, `data` omitida/enviada, `incluirArquivadas`, sem `Idempotency-Key`) e testes de
  componente para RN-010/011/015/080: valores e totais do servidor em pt-BR, data aplicada e previsto, arquivadas sob
  demanda, totais sem soma no cliente (`—` para valor não seguro), erro/retry sem esconder a lista, data
  inválida/"Hoje", recarga após escrita, moeda por conta e W4. Nenhum teste existente é afrouxado; os testes atuais
  só ganham o provider do serviço e fixtures de saldo.
- **Motivo:** toda RN tocada tem teste nomeado e os limites de dinheiro já provados em `dinheiro`/F0-T08 continuam
  valendo; a suíte nova cobre o que a tela acrescenta (parâmetros, estados e formatação) sem duplicar o teste da
  fórmula no backend.

### D173 — Documentação e sem ADR
- **Contexto:** a entrega consome contrato aprovado e não muda dependência, schema ou arquitetura.
- **Escolha:** spec §13 (entrega/critérios/decisões/pendências), roadmap com F1-T05 🟨 (`-mobile` pendente),
  `PROGRESS.md`, `LOG-F1.md` e estas decisões; **sem ADR**, sem tocar no gate/CI/`opencode.jsonc`, com o
  `--postgres` da F1-T05-api seguindo condição de merge no CI.
- **Motivo:** AI-GUIDELINES §1.5 (ADR só para decisão arquitetural relevante); a parte é de UI sobre contrato já
  documentado na spec §8.

## F1-T05-web — correções da revisão/auditoria (rodada 1, 2026-11-30)

### D174 — Data **pedida** no retry e nas recargas de fundo
- **Contexto:** `dataAplicada` guardava a `data` da última resposta com sucesso. Um "Ver saldo" em voo para
  31/12 podia ser substituído por uma recarga de fundo (checkbox de arquivadas, "Atualizar" ou pós-escrita) que
  ainda usava a data antiga (29/11) e vencia a consulta explícita pela geração; se o "Ver saldo" falhasse, o retry
  repetia a data antiga. A primeira carga também sobrescrevia a data digitada enquanto estava em voo.
- **Opções:** (a) desabilitar campo/checkbox/"Atualizar" enquanto `saldosCarregando`; (b) guardar a **data pedida**
  no início de cada consulta e usá-la no retry/recargas; a data da resposta fica só para o rótulo.
- **Escolha:** (b). `dataSolicitada` recebe o argumento no início de `carregarSaldos` (inclusive `null` = "Hoje"),
  é atualizada para a `data` efetiva após sucesso e é o que o checkbox, o "Atualizar", as recargas pós-escrita e o
  "Tentar novamente" enviam. `dataAplicada` continua recebendo `saldos.data` e alimenta apenas o rótulo
  "Realizado/Previsto em ...". A primeira resposta só preenche o campo quando ele está pristine.
- **Motivo:** a opção (a) travava controles que são atalhos legítimos e não resolvia o retry; a (b) mantém a
  consulta explícita no comando do card, não usa digitação parcial em segundo plano e preserva o que o usuário
  digitou antes da primeira resposta (D171 revisada).

### D175 — Resposta de saldos fora do contrato vira erro genérico com retry
- **Contexto:** o TypeScript não valida runtime. Uma resposta truncada (`contas` nulo) ou com centavos em texto
  estourava dentro do `next` ao montar o `Map`, e a exceção escapava com `saldosCarregando` preso em `true`.
- **Opções:** (a) confiar no contrato e deixar o erro global; (b) validar o shape mínimo (§8.1) antes de usar a
  resposta e cair no estado de erro do card.
- **Escolha:** (b). `respostaDeSaldosValida` confere lista de contas, `hoje`/`data`/`moeda`, totais e os campos que
  a tela lê (`contaId`, `moeda`, realizado e previsto como inteiros) e, se falhar, limpa `saldos`/mapa, encerra o
  carregamento e mostra "A resposta do servidor veio em um formato inesperado." no card com "Tentar novamente".
  O intervalo seguro continua com o `—` da F1-T01-web; nenhum detalhe interno é exibido.
- **Motivo:** o usuário consegue tentar de novo sem recarregar a página e a lista de contas segue utilizável; o
  contrato e o backend não mudam.

### D176 — `data` e `incluirArquivadas` não são persistidos na URL (dono F1-T06)
- **Contexto:** o card tem dois filtros locais; persistir em query string daria link compartilhável e sobreviveria
  ao reload, mas a F1-T06 é a dona dos filtros/lista e ainda não definiu o formato da URL.
- **Opções:** (a) adicionar `?data=`/`?incluirArquivadas=` agora; (b) manter o filtro só no estado do componente e
  registrar a decisão para a F1-T06.
- **Escolha:** (b). A URL de `/financas/contas` não muda; o card volta ao `hoje` do servidor a cada carga. A
  decisão fica registrada aqui, na spec §13.5 e no `PROGRESS.md` com dono **F1-T06**.
- **Motivo:** evita inventar contrato de URL que a tarefa de filtros terá de refazer e mantém a menor mudança
  possível (D26/D45) até existir requisito de link/reload.

### D177 — Moeda válida sem escala 2 exibe `—`, não BRL
- **Contexto:** `normalizarMoeda` troca moeda fora da escala de 2 por `BRL` para o campo de valor não quebrar; usar
  isso nos valores do servidor exibiria centavos de JPY/KWD como reais, um valor errado na tela.
- **Escolha:** `formatarValor` passa a exigir `moedaValida` (ISO de 3 letras **e** escala 2); moeda de outra escala
  (ex.: `JPY`) aparece como `—`, como já acontece com centavos fora do intervalo seguro.
- **Motivo:** ADR-0003/RN-001 (valor sempre com moeda); multi-moeda e escala por moeda são da F4-T03, e até lá a
  tela falha fechada em vez de converter/mostrar valor errado.

## F1-T06-api (2026-11-30) — consulta paginada, histórico e ações em lote

### D178 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F1-T06` com API ●, Web ● e Mobile ●; a regra é uma sub-tarefa por repositório e a
  spec cobre os três clientes.
- **Opções:** (a) entregar só a API; (b) adiantar a tela Angular; (c) tentar compartilhar com o app.
- **Escolha:** (a). `F1-T06-web`/`-mobile` ficam pendentes e consomem o contrato da spec §8; nenhuma rota/DTO de
  Tarefas/Admin muda.
- **Motivo:** mesma regra das F1-T01..T05; adiantar cliente sem a spec da parte criaria tela sem critério e
  ampliaria o diff; o app vive no `organiza-ai`.

### D179 — Rota nova `/consulta` em vez de quebrar a lista existente
- **Contexto:** `GET /api/financas/lancamentos` devolve um **array** e é consumido pela tela F1-T03-web; trocar a
  resposta para um envelope quebraria o contrato antes de a `F1-T06-web` existir. A D94 deixou a lista sem teto
  como risco aceito com dono F1-T06.
- **Opções:** (a) mudar a rota existente para o envelope e deixar a tela quebrada até a parte `-web`; (b) criar
  `GET /api/financas/lancamentos/consulta` com filtros/paginação e manter a antiga como compatibilidade; (c)
  acrescentar um parâmetro `pagina=true` que muda o formato da resposta.
- **Escolha:** (b), **com teto explícito de 1.000** na rota antiga (422 `CONSULTA_MUITO_AMPLA` acima; nunca
  truncar). A rota nova é a recomendada e a antiga fica documentada como depreciada, com remoção quando Web/Mobile
  migrarem (F1-T10).
- **Motivo:** preserva o contrato em uso (regra 3 do `AGENTS.md`) e, ao mesmo tempo, fecha o risco de leitura
  ilimitada da D94 com um erro honesto; (a) transformaria o desenvolvimento da fase numa janela de regressão da
  tela; (c) faz o formato depender de um parâmetro, o que é pior de documentar/testar que uma rota própria.

### D180 — Paginação por cursor `(data, id)`, sem `offset`/`total`
- **Contexto:** RF-032 pede paginação; a ordem da lista é `data desc, id desc` e o índice da V011 é exatamente
  `(espaco_id, data DESC, id DESC)`. O volume é pessoal, mas a lista de lançamentos cresce com o tempo e a tela
  quer "carregar mais".
- **Opções:** (a) `page`/`size` com `offset`; (b) cursor keyset com a última `data`+`id`, `limite` 1..100 e
  `temMais` por `limite + 1`; (c) cursor + `COUNT` para `total`.
- **Escolha:** (b). `limite` padrão 50, máximo 100; o cursor é `base64url("AAAA-MM-DD:id")`, opaco e devolvido
  como veio; `proximoCursor` só existe com `temMais=true`. Sem `COUNT` e sem `total`.
- **Motivo:** o keyset usa o índice existente, não pula/duplica com inserção/edição entre páginas e não paga uma
  contagem por página; `offset` fica mais caro quanto maior a página e a contagem não é requisito da RF-032. O
  cursor é opaco para o cliente não depender do formato se a ordenação mudar. Um cursor de página anterior vale
  para o mesmo conjunto de filtros (documentado).

### D181 — Filtros: período por `data`, categoria raiz inclui filhas e tags fora
- **Contexto:** RF-032 lista período, conta, categoria, status, tipo, texto e tags; a RN-070 diz que orçamento
  inclui subcategorias, mas a lista não define o mesmo para filtro; tags/centros de custo são F2-T11/F3-T06.
- **Opções:** (a) filtro de categoria exato; (b) id de raiz inclui as filhas diretas e id de filha é exato;
  (c) implementar tags junto.
- **Escolha:** (b). `de`/`ate` filtram a competência (`data`, inclusivos; `pagoEm` separado fica para tarefa
  futura), `status` = `PAGO`/`PENDENTE`, `tipo` = os valores de `TipoLancamento` e `texto` = descrição **ou**
  observação. Tags não entram (F2-T11).
- **Motivo:** selecionar "Alimentação" e não ver "Restaurante" seria uma surpresa ruim; a hierarquia máxima é 2
  níveis, então resolver as filhas é uma consulta barata. O filtro de status por `pagoEm` é o que a tela já usa
  (RF-031) e não duplica a data de competência. Tags não existem no modelo até F2-T11.

### D182 — Busca por `locate(lower(...))`, sem índice de texto e sem fold de acento
- **Contexto:** o `texto` pode conter `%`/`_` (curingas de `LIKE`) e acentos; a descrição é NFC e não aceita
  invisíveis; a observação aceita quebras de linha. O volume é pessoal, mas uma busca sem limite de página pode
  varrer tudo.
- **Opções:** (a) `LIKE '%texto%'` com escape manual; (b) `locate(:texto, lower(campo)) > 0` na descrição **ou**
  observação, com o texto normalizado/em minúsculas em Java; (c) `pg_trgm`/`unaccent` com migration.
- **Escolha:** (b). `texto` é NFC/`strip`, até 100 caracteres, vazio = sem filtro; `%`/`_` são literais; não faz
  *fold* de acento (`almoco` não acha `Almoço`, `almo` acha). Sem índice de texto nesta tarefa.
- **Motivo:** `locate` elimina a superfície de escape de `LIKE` e é JPQL padrão (H2/PG); a página é limitada, e o
  volume pessoal não justifica uma migration/índice de extensão antes de medir. O fold de acento seria uma regra
  nova de busca (e de dados) sem requisito; documentado para o cliente não prometer o que não faz.

### D183 — Erros de filtro com campo e 404 para conta/categoria alheia
- **Contexto:** o `ErrosApi` do núcleo transforma tipo inválido em 400 genérico; o usuário precisa saber qual
  filtro corrigir, e a resposta não pode revelar recurso de outro espaço.
- **Escolha:** a borda lê os filtros como texto e valida cada um com `ValorInvalidoException` +
  `errors[].campo` (`de`, `ate`, `contaId`, `categoriaId`, `status`, `tipo`, `texto`, `limite`, `cursor`); conta ou
  categoria inexistente/de outro espaço → 404 `NAO_ENCONTRADO` com a mensagem padrão, como no CRUD.
- **Motivo:** mantém o contrato do módulo (ADR-0007) e a indistinguibilidade do 404; um id de filtro de outro
  espaço não vira lista vazia (o cliente saberia que o id não existe no espaço) nem 500.

### D184 — Histórico lê a trilha sem IP/UA e só do lançamento existente
- **Contexto:** a RN-112 manda o usuário ver o histórico; a trilha guarda `antes`/`depois`, ator e IP/UA (DD-03).
  A leitura expondo IP/UA ampliaria PII sem necessidade; o lançamento excluído não tem mais `GET /{id}`.
- **Opções:** (a) devolver a linha inteira da trilha; (b) devolver só `id`, `ocorridoEm`, `autorUsuarioId`,
  `operacao`, `antes`/`depois`, filtrando `entidade = LANCAMENTO_FINANCEIRO`/`entidade_id`/espaço; (c) criar uma
  tabela de histórico própria.
- **Escolha:** (b), via `JdbcTemplate` (a trilha não é entidade JPA), em `id desc`, com `limite` 1..100 e cursor.
  Exige que o lançamento exista no espaço (404 para alheio/excluído); a leitura não grava trilha.
- **Motivo:** atende "quem, quando, antes/depois" sem ampliar PII; a trilha continua append-only e a retenção/IP
  seguem a F3-T07/DD-03. Após a exclusão do lançamento não há caminho de leitura — a trilha permanece no banco
  para auditoria/retenção. (c) duplicaria a fonte da verdade da ADR-0008.

### D185 — Ações em lote atômicas com `versao` por item e transferência recusada
- **Contexto:** RF-033 pede marcar pago, excluir e mudar categoria em lote; a RN-103 exige `versao`; a
  transferência é uma unidade de duas pernas (RN-021) e a rota individual já a recusa (422).
- **Opções:** (a) lote item a item com resposta parcial; (b) lote atômico com `{id, versao}` por item e recusa de
  transferência; (c) lote só para marcar pago, deixando o resto para a UI.
- **Escolha:** (b). `POST /acoes-em-lote` com `MARCAR_PAGO` (exige `pagoEm`), `MARCAR_PENDENTE`,
  `MUDAR_CATEGORIA` (exige `categoriaId` ativa/da natureza) e `EXCLUIR`; 1..100 itens, sem repetição; qualquer
  versão vencida/404/409/422 desfaz tudo; a resposta é `200 {afetados}` e o cliente recarrega. Transferência em
  qualquer item → `TRANSFERENCIA_EM_PAR` (422), com o caminho da rota própria.
- **Motivo:** (a) deixaria parte da seleção alterada e exigiria um contrato de resultados parciais/triagem no
  cliente; (c) não atende a RF-033. A versão por item preserva a RN-103 mesmo em lote; a atomicidade é o
  comportamento mais simples de explicar/testar (uma transação, uma trilha por item na mesma transação). A
  transferência continua sendo uma unidade e não é "meia editada" por um lote.

### D186 — Cota por item na ação em lote (sem furar o DD-02)
- **Contexto:** o DD-02 limita 60 **escritas** por minuto; a ação em lote pode alterar 100 lançamentos numa única
  requisição. Contar só a requisição multiplicaria a capacidade em até 100×.
- **Opções:** (a) contar 1 por requisição e aceitar o furo; (b) `LimiteEscritasFinancas.registrar(usuarioId, n)`
  e o controller consumir `n − 1` (o interceptor já consumiu 1), com 429 `Retry-After` antes de qualquer efeito;
  (c) limitar o lote a 1 item.
- **Escolha:** (b). A janela fixa soma `n` créditos na mesma chave; `MuitasRequisicoesException` (429, novo
  `ErroDominio` com `retryAfterSegundos`) é tratada pelo `ErrosFinancasApi`, que agora acrescenta `Retry-After`.
- **Motivo:** mantém a decisão do dono (60 escritas/min) fiel ao número de linhas alteradas, sem um segundo
  contador e sem depender de ler o corpo antes do controller; (a) deixaria a ação em lote como um caminho de
  amplificação; (c) anularia a RF-033. O contador continua em memória/por instância (R6).

### D187 — Sem migration, sem índice novo e sem dependência
- **Contexto:** a consulta usa `(espaco_id, data DESC, id DESC)` e os índices de conta/categoria da V011; o
  histórico usa `(espaco_id, entidade, entidade_id)` da V008; o lote escreve as mesmas colunas da V011.
- **Escolha:** nenhuma migration, entidade, coluna, índice ou dependência nova. A busca textual é full scan do
  espaço, limitada pela página; um índice de texto (`pg_trgm`/`unaccent`) fica para tarefa futura se a medição
  justificar. A rota legada usa `PageRequest(0, 1001)` na sobrecarga paginada do repositório: carrega no máximo
  1.001 linhas e responde 422 se a última vier — **sem `COUNT`** separado.
- **Motivo:** o schema atual cobre leitura/escrita; uma migration de índice sem medição seria otimização
  especulativa, e a de texto exigiria extensão/`CREATE INDEX` com decisão de produto. A regra "migration aditiva
  com tarefa dona" continua valendo.

### D188 — Teto da lista legada: 1.000 e 422 explícito
- **Contexto:** a D94 aceitou a lista sem paginação com dono F1-T06; manter a rota antiga ilimitada deixaria o
  risco aberto mesmo com a rota nova. Truncar em silêncio seria pior (o cliente perderia linhas sem saber).
- **Opções:** (a) manter ilimitada; (b) limitar a 1.000 e devolver 422 `CONSULTA_MUITO_AMPLA` acima, apontando
  `/consulta`; (c) retornar 413.
- **Escolha:** (b). O limite é uma constante do serviço (`LIMITE_LISTAGEM_LEGADA = 1.000`); a consulta legada
  carrega no máximo 1.001 linhas (o `PageRequest` limita o fetch) e responde 422 se houver mais — sem `COUNT`
  separado e sem corrida entre contar e carregar.
- **Motivo:** fecha o risco com resposta honesta e payload limitado (~1 MB), sem quebrar o cliente atual no
  volume normal do MVP; a rota nova atende qualquer volume. 413 é sobre corpo de requisição, não resposta; (a)
  mantém o risco que a tarefa deveria encerrar.

### D189 — Sem `Idempotency-Key` no lote; a versão é a barreira
- **Contexto:** a criação financeira usa `Idempotency-Key` (RN-100), mas o lote é edição/exclusão, como o `PUT` e
  o `DELETE`; a RN-103 já exige a versão lida.
- **Opções:** (a) exigir `Idempotency-Key` e reusar o envelope (o replay devolveria `afetados` sem reaplicar);
  (b) `versao` por item, sem chave, e documentar que a retentativa vira 409/404 após um sucesso.
- **Escolha:** (b). Um reenvio com as versões antigas é recusado (409) e não aplica de novo; um reenvio de
  exclusão é 404. O cliente recarrega após sucesso (a resposta não devolve os itens).
- **Motivo:** o mecanismo da F0-T07 foi desenhado para criações (chave única por espaço, hash do corpo e resposta
  original) e não acrescenta garantia a uma edição protegida por versão; exigir a chave aumentaria o contrato e o
  estado do cliente sem necessidade. A barreira da RN-103 é a mesma do `PUT`.

### D190 — Evidência e pendências de CI
- **Contexto:** o ambiente do modo Desktop não roda Testcontainers (Ryuk/Colima), como nas tarefas anteriores.
- **Escolha:** a suíte H2 e o gate completo são a evidência local; o teste PG novo (consulta/histórico/lote) fica
  escrito e é executado no job `web-postgres` do CI. `--postgres` é **condição de merge**, não critério concluído;
  CA13 fica pendente. Nenhum teste existente é enfraquecido.
- **Motivo:** rodar `--postgres` sem Docker produziria "tudo ignorado" e falsa evidência; o CI já está configurado
  (`STACK.md`) e é o lugar correto. A paridade `ddl-auto=validate` não muda (sem migration).

### D191 — Item nulo no lote: `@NotNull` no elemento e guarda no serviço
- **Contexto:** `@Valid` sozinho não valida um elemento nulo de `itens`; `[null]` chegava ao controller e virava
  500 no `findByIdAndEspacoId(null, ...)`, em vez de 400.
- **Opções:** (a) validar no controller com `if`; (b) `List<@NotNull @Valid ItemAcaoLoteRequest>` no DTO **e**
  guarda `item == null` no serviço (defesa em profundidade); (c) confiar só no serviço.
- **Escolha:** (b). O DTO produz `errors[itens[i]]` com 400 `DADOS_INVALIDOS`; o serviço, chamado direto, também
  responde 400 `VALOR_INVALIDO` (`errors[itens]`) para item nulo, lista nula/vazia e lista acima de 100, nunca NPE.
- **Motivo:** a borda precisa recusar antes de qualquer efeito, e o serviço não pode depender de o chamador ter
  passado pelo MVC. A cota continua consumindo só a requisição (o bean validation roda antes do controller).

### D192 — Código de erro do lote: `DADOS_INVALIDOS` (bean validation) × `VALOR_INVALIDO` (serviço)
- **Contexto:** o bean validation do lote saía `DADOS_INVALIDOS`, mas a spec/CA diziam `VALOR_INVALIDO` e o teste
  aceitava os dois; a F1-T03 já usa `DADOS_INVALIDOS` para `@Valid`.
- **Escolha:** alinhar o contrato à F1-T03: falha de bean validation do corpo → 400 `DADOS_INVALIDOS` com o campo
  (`itens[0].id`, `itens[0].versao`, `itens[0]`, `itens`, `acao`, `pagoEm` malformado); regra de campo do serviço
  (`pagoEm` ausente no `MARCAR_PAGO`, `categoriaId` ausente no `MUDAR_CATEGORIA`, ids repetidos) → 400
  `VALOR_INVALIDO` com o campo. Spec §3/CA3/§8.1/§8.4 e o teste passaram a fixar um único código por caso.
- **Motivo:** um contrato só, coerente com as rotas de criação/edição; o cliente trata os dois 400 pelo `errors[]`,
  mas os testes deixam de aceitar ambiguidade.

### D193 — Cursor: estabilidade real é keyset, não snapshot
- **Contexto:** o Javadoc prometia que edição não duplicava item, mas uma edição que muda a `data` (ou uma
  exclusão) pode mover a linha para antes/depois do cursor entre páginas.
- **Escolha:** documentar o limite no Javadoc e na spec §4/§8.2: inserir um lançamento mais recente não desloca a
  página; editar a `data` ou excluir entre páginas pode pular/duplicar, e o cliente recarrega a primeira página
  (sem cursor) depois de editar/excluir.
- **Motivo:** keyset não é snapshot; prometer mais que isso seria contrato falso. A recarga é a operação que o
  cliente já faz após escrita (o lote devolve só `afetados`).

### D194 — Rota legada: `Deprecation`, query ignorada e 422 até a migração
- **Contexto:** a rota antiga continua em array até `F1-T06-web`/`-mobile`; sem header, um cliente novo pode
  continuar usando a rota sem saber, e filtros enviados por engano eram silenciosamente ignorados.
- **Escolha:** a resposta 200 traz `Deprecation: true`; a rota **ignora qualquer query** (`limite`, `status`, ...)
  e a spec/controller dizem isso explicitamente. Acima de 1.000 lançamentos ela responde 422
  `CONSULTA_MUITO_AMPLA` até a migração dos clientes; a remoção fica com a F1-T10.
- **Motivo:** é um header observável e barato, sem mudar o corpo/contrato do array; o teto continua sendo a
  resposta honesta para não truncar. Filtros na rota antiga não podem parecer suportados.

### D195 — Aceitos e dívidas registrados na revisão da F1-T06-api
- **Contexto:** a revisão/auditoria da rodada 1 deixou itens informativos e riscos aceitos que não mudam código
  agora.
- **Escolha/registro:** (a) **N+1 do lote** — 1 SELECT por item (≤100) é aceitável; dívida da **F1-T08** avaliar
  `findByIdInAndEspacoId(ids, espacoId)`; (b) busca textual full scan do espaço **sem rate limit de leitura** —
  risco documentado, medir na F1-T10; (c) cursor forjável **sem vazamento** (só o próprio espaço) e ids globais do
  histórico a rever na **F4** (espaço compartilhado); (d) XFF herdado segue o **R5** (F1-T10); (e)
  `--postgres`/CA13 segue **condição de merge** no CI (D190); (f) o teto 100 e o padrão 50 **da paginação** foram
  unificados em `LimitesConsulta` e o `LIMITE_PADRAO` morto do histórico saiu; o teto de 100 **itens do lote** é
  outro contrato (DTO/serviço) e permanece separado.
- **Motivo:** registrar a dívida evita que ela vire surpresa de performance/segurança e mantém a rodada sem
  mudança de escopo; a constante única elimina divergência entre consulta, histórico e repositório.

## F1-T06-web (2026-11-30) — tela migrada para a consulta, filtros, lote e histórico

### D196 — Filtros na URL: só os estruturados; o texto de busca fica em memória
- **Contexto:** a spec §9 manda persistir os filtros na URL (D176). O `texto` busca em descrição/observação e é
  dado financeiro do usuário; uma URL com `?texto=almoço` entra no histórico do navegador, em bookmarks e no log
  de acesso do Nginx (a rota é servida pelo mesmo host do SPA em reload/link direto). O W4 já proíbe dado
  financeiro em `localStorage`/`sessionStorage`; a URL não é storage, mas tem o mesmo efeito de retenção.
- **Opções:** (a) persistir todos os filtros, inclusive `texto`; (b) persistir só `de`/`ate`/`contaId`/
  `categoriaId`/`status`/`tipo` e manter `texto` em memória; (c) persistir `texto` em `sessionStorage`.
- **Escolha:** (b). A URL usa os mesmos nomes da API, só com os filtros aplicados; `texto` continua no formulário
  e na consulta enquanto a tela está aberta, mas não é serializado. Valores inválidos de URL são ignorados e
  `de > ate` descarta o período. Voltam/avançam do navegador aplicam a URL; a navegação feita pela própria tela
  não recarrega duas vezes (chave normalizada).
- **Motivo:** (a) expõe a busca em log/histórico sem necessidade — a URL ainda compartilha o recorte
  período/conta/categoria/status/tipo; (c) contraria o W4. O recorte estruturado é o que dá link útil e
  reproduzível; a busca é transitória e o usuário a redigita. Registrado na spec §13 e no `THREAT-MODEL` (W4).
- **Correção da rodada 1 (A1):** o texto **não** vai para a URL/histórico do navegador, mas a chamada
  `GET /lancamentos/consulta?texto=...` continua sendo registrada pelo access log do Nginx. O contrato não muda
  nesta tarefa; o risco fica **aceito (R21)**, com dono de infraestrutura/F1-T10 para `log_format` sem query ou
  busca por POST (D204).

### D197 — "Carregar mais" keyset, sem total; recarga da primeira página depois de escrita
- **Contexto:** a consulta devolve `{itens, proximoCursor, temMais}` e a D193 já documenta que editar a `data`
  ou excluir entre páginas pode pular/duplicar. A tela anterior renderizava a lista inteira.
- **Escolha:** a primeira carga usa `limite=50`; "Carregar mais" envia o `proximoCursor` como veio e **anexa**
  os itens, deduplicando por id (defesa contra a repetição do keyset). `temMais=false`/`proximoCursor` nulo
  encerra o botão. Qualquer criação/edição/exclusão/lote recarrega a **primeira página sem cursor**. O título diz
  "N lançamentos carregados", nunca um total que a API não calcula.
- **Motivo:** cumpre RF-03/CA1 sem `COUNT`, mantém o DOM limitado ao que o usuário pediu e evita a linha duplicada
  no Angular. O resumo honesto e a recarga pós-escrita seguem a D193.

### D198 — Par de transferência parcial: aviso, nunca some nem entra no lote
- **Contexto:** a consulta pode devolver uma perna só (filtro por conta/período, corte de página) e
  `agruparLancamentos` classifica o par como `parcial`. A D134 já decide que a linha nunca some.
- **Escolha:** a linha `parcial` permanece visível, com o texto "a outra perna pode estar fora dos filtros ou da
  página carregada" e editar/excluir desabilitados. Transferência **não** tem checkbox e nunca entra na seleção;
  o lote só aceita lançamentos simples, e a autoridade final é o 422 `TRANSFERENCIA_EM_PAR` do servidor.
- **Motivo:** esconder a perna perderia dado; habilitar edição/exclusão quebraria a unidade (RN-021). O aviso
  explica a causa provável (filtro/página) sem afirmar que o dado está corrompido.

### D199 — Seleção em lote: 100 itens, natureza única para categoria e transferência fora
- **Contexto:** o lote é atômico, aceita 1..100 itens com `{id, versao}` e `MUDAR_CATEGORIA` exige a natureza de
  cada lançamento. Um lote com receita + despesa não tem categoria única possível.
- **Escolha:** "Selecionar todos" seleciona no máximo 100 lançamentos simples e avisa; checkboxes individuais
  bloqueiam além do teto. `MUDAR_CATEGORIA` só habilita com uma natureza na seleção e oferece as categorias
  **ativas** daquela natureza; com naturezas mistas, o controle fica desabilitado com explicação. O corpo envia
  a `versao` lida de cada item e nunca `Idempotency-Key` (D189).
- **Motivo:** evita um lote que nasce 400/422 e mantém o servidor como autoridade. A transferência fica fora
  porque é editada em par (D185); o teto protege o contrato e a cota por item (DD-02).

### D200 — Erros do lote: 409/404 limpam e recarregam; 429 preserva; 422 marca o campo
- **Contexto:** o lote pode vencer a versão (409), sumir (404), recusar categoria/natureza (409/422) ou estourar a
  cota (429). A seleção guarda versões lidas e não pode ser reutilizada depois de uma mudança de estado.
- **Escolha:** 409/404 → mensagem do servidor, seleção descartada e primeira página recarregada (preservando a
  mensagem); 429 → seleção mantida, mensagem com os segundos do `Retry-After` (exposto no CORS); 422
  `NATUREZA_INCOMPATIVEL`/`CATEGORIA_ARQUIVADA`/`409` de campo → `errors[categoriaId]` no select, foco nele; 400/5xx
  → aviso focável. Sucesso → `afetados` no feedback, seleção limpa, recarga e foco no título da lista.
- **Motivo:** falhar fechado e nunca reaplicar uma versão velha; o usuário vê a causa e o próximo passo. Foco e
  anúncio seguem o padrão das telas anteriores (WCAG 2.4.3/3.3.1).

### D201 — Histórico em diálogo, por perna, só campos conhecidos e sem IP/UA
- **Contexto:** a trilha da ADR-0008 é por lançamento; uma transferência tem uma linha por perna. O endpoint
  devolve `antes`/`depois` como JSON e nunca IP/UA.
- **Escolha:** "Histórico" abre um diálogo com `role="dialog"`, `aria-modal`, título focável, `Escape` e trap de
  Tab; a linha consolidada abre a perna `SAIDA` (ou a primeira) e, quando as duas estão carregadas, um seletor
  permite trocar. A tela mostra operação, `ocorridoEm` (instante no fuso do aparelho), autor ("Você"/`Usuário #id`/
  "Autor não disponível") e **só** os campos conhecidos que mudaram (criação/exclusão mostram o snapshot); campos
  desconhecidos/IP/UA do JSON são ignorados. Paginação com o cursor do histórico. A leitura não grava trilha.
- **Motivo:** atende a RN-112 sem ampliar PII e sem renderizar JSON cru. O seletor de perna evita esconder a
  trilha da entrada quando a tela abre pela saída.

### D202 — `listar()` legado sai do serviço; sem backend/migration/dependência; W12 fica em memória
- **Contexto:** a tela era o único consumidor de `GET /lancamentos` (array). A rota legada continua na API para o
  app até F1-T10, mas o web deve usar a consulta. W12 pergunta se a chave de idempotência deve ir para
  `sessionStorage`.
- **Escolha:** `LancamentoFinanceiroService` perde `listar()` e ganha `consultar`/`historico`/`acoesEmLote`; a
  tela não chama a rota depreciada. Nenhum arquivo de backend, migration, dependência, Tarefas ou Admin foi
  tocado. A chave de idempotência continua **só em memória** (reuso na retentativa, descarte no sucesso/401);
  persistir é decisão mantida fora do web e fica para o mobile/F1-T10 avaliar.
- **Motivo:** remover o método morto impede a tela de voltar à rota sem teto; não persistir a chave mantém o W4
  (nada de dado financeiro em storage) e é o comportamento já revisado. O app decide a própria política.

### D203 — Evidência da F1-T06-web
- **Contexto:** a parte `-api` tem 501 testes H2 e a tela anterior tinha 334 Karma.
- **Escolha:** a suíte frontend passou a **365 testes Karma** (334 + 31) com 0 falhas: 15 do componente
  (consulta/filtros/cursor/seleção/lote/histórico/W4), 3 do serviço, 6 do domínio de filtros, 5 do domínio de
  histórico, 2 de `data` (`formatarDataHoraApi`) e a atualização dos testes existentes de `listar` → `consultar`.
  O gate completo e o build são a evidência da entrega; `--postgres` não se aplica (sem backend/banco).
- **Motivo:** cada comportamento novo tem teste nomeado e nenhum teste existente foi enfraquecido; os cenários de
  moeda, RN-014, transferência, foco, 401/W4 e Problem Details continuam verdes.

## Correções da revisão/auditoria da F1-T06-web (rodada 1)

> Achados do `reviewer` (1 médio de trap de Tab + baixos 2–6) e do `security-auditor` (sem bloqueante/alto; A1
> médio de privacidade e A3/A4 baixos). A F1-T06-web é UI sobre contrato aprovado; nenhum arquivo de backend,
> migration, dependência, Tarefas ou Admin foi tocado.

### D204 — Texto de busca no access log: redação honesta e risco aceito (A1)
- **Contexto:** D196/W4 prometiam que a busca não iria para "log de acesso", mas a consulta usa
  `GET /api/financas/lancamentos/consulta?texto=...`; o Nginx registra a query string no `access.log`. Não há como
  mascarar no cliente sem mudar o contrato (o filtro é resolvido no servidor) e a tarefa não pode alterar a API.
- **Opções:** (a) mudar a busca para POST (contrato novo, fora do escopo); (b) sanitizar o `log_format` do Nginx
  agora (infra, fora do repositório); (c) manter o contrato, corrigir a redação e registrar o risco com dono.
- **Escolha:** (c). O texto continua fora da URL/bookmark/histórico do navegador, mas a consulta à API pode aparecer
  no access log. `THREAT-MODEL` ganha **R21** (baixo, dono infraestrutura/F1-T10: `log_format` sem query ou busca
  por POST) e D196, spec §13 e o comentário de `filtros-lancamentos.ts` passam a dizer isso.
- **Motivo:** documentação não pode afirmar uma mitigação que não existe; alterar o contrato ou o Nginx nesta
  sub-tarefa seria mudança de API/infra proibida pelo modo autônomo. O dado já é do próprio espaço e o log fica no
  servidor; a correção definitiva é a tarefa dona.

### D205 — Trap de Tab do histórico trata título e foco externo como "antes do primeiro"
- **Contexto:** o `<h2 tabindex="-1">` não entra em `focaveis`; `Shift+Tab` a partir dele escapava para a lista
  atrás. Se o foco caísse no `body`, o handler da `<section>` nem recebia o evento.
- **Escolha:** `aoTeclarHistorico` considera `ativo === título` **ou** `!dialogo.contains(ativo)` como "antes do
  primeiro": `Shift+Tab` vai ao último focável e `Tab` ao primeiro; o caso "no último" continua voltando ao
  primeiro. Um `@HostListener("document:keydown")` chama o mesmo handler quando o foco está fora do diálogo
  (evento não passa pela section). Sem `inert` para não quebrar o foco de retorno ao gatilho antes da detecção de
  mudanças.
- **Motivo:** menor mudança que fecha as duas portas (título e body) sem alterar markup/CSS. Teste novo usa
  `Shift+Tab` no título e `Tab` no último, com "Carregar mais eventos" no fim.

### D206 — Voltar/avançar preserva o texto em memória e a URL inválida é canonicalizada uma vez
- **Contexto:** `aplicarFiltrosAoFormulario(daUrl)` resetava o campo `texto` para vazio; uma URL com valor inválido
  ou `texto` permanecia no endereço, contrariando D196/W4.
- **Escolha:** o evento de `queryParamMap` faz `{ ...daUrl, texto: this.filtros.texto }` antes de aplicar ao
  formulário. `urlForaDaCanonica(params, filtros)` (domínio, testado) compara as chaves/valores brutos com
  `filtrosParaUrl`; só na abertura, se divergir, a tela chama `router.navigate` com `replaceUrl: true` uma vez,
  sem criar entrada no histórico nem recarregar em dobro (a chave já fica normalizada).
- **Motivo:** o texto é transitório e em memória; recarregar a lista por back/forward não é motivo para apagá-lo.
  A canonicalização remove `texto`, valores inválidos e chaves desconhecidas do link.

### D207 — 404 com conta/categoria do link: descarta o recorte e recarrega uma única vez
- **Contexto:** um link salvo com `contaId`/`categoriaId` de registro excluído (ou de outro espaço) devolvia 404 e
  deixava a tela presa no erro, sem explicar que o recorte veio da URL.
- **Escolha:** em 404 **da consulta** com `contaId`/`categoriaId`, o componente zera os dois, aplica ao formulário,
  atualiza a URL com `replaceUrl: true`, avisa qual recorte ("conta", "categoria" ou ambos) e chama
  `carregar(true, false)` — a recarga interna não tenta descartar de novo, então um segundo 404 é erro real. A
  mensagem da escrita que motivou uma recarga é preservada e o aviso é acrescentado.
- **Motivo:** o 404 só pode vir de filtro/conta/categoria/flag nessa rota; descartar os ids resolve o caso comum sem
  esconder erros reais nem criar laço. `status`/`tipo`/período continuam no link.

### D208 — Histórico de transferência sem `grupoId` fica desabilitado e com nome acessível próprio
- **Contexto:** uma perna `TRANSFERENCIA` sem `grupoTransferenciaId` vira linha parcial, mas o botão "Histórico"
  ficava vivo e `abrirHistoricoDaTransferencia` retornava sem efeito.
- **Escolha:** `podeVerHistoricoDaTransferencia` exige `grupoId` e ao menos uma perna carregada; o botão usa
  `[disabled]` e `rotuloHistoricoDaTransferencia`, que vira "Histórico indisponível: transferência sem grupo"
  quando não há grupo. Teste confere `disabled`, o `aria-label` e que nenhuma chamada ao histórico acontece.
- **Motivo:** um controle que não faz nada é falha de acessibilidade/estado; ocultar seria possível, mas o rótulo
  desabilitado explica o porquê sem sumir com a ação em caso de dado legado.

### D209 — `errosLote` é gravado depois da recarga que o zerava
- **Contexto:** em 409/404 do lote, `this.errosLote = problema.campos` vinha antes de `carregar(true)`, que zera
  `errosLote`; o `errors[categoriaId]` sumia antes da decisão de foco.
- **Escolha:** a recarga vem primeiro e o mapa é atribuído depois, mantendo o campo disponível para o foco e para
  o componente. O teste usa um 409 com `errors[categoriaId]` e confere `componente.errosLote` e a mensagem.
- **Motivo:** cumpre D200 sem mudar a ordem "recarrega e depois avisa"; a seleção continua sendo limpa em 409/404.

### D210 — `camposDoHistorico` calculado uma vez por evento na renderização
- **Contexto:** o template chamava `camposDoHistorico(evento)` para o `length` e de novo no `@for`, e
  `moedaDoEvento(evento)` duas vezes por campo.
- **Escolha:** `@let campos = camposDoHistorico(evento);` e `@let moedaDoEventoAtual = moedaDoEvento(evento);` no
  bloco do evento; o `@for` usa `campos` e as duas colunas usam a moeda já resolvida.
- **Motivo:** mesma saída com metade das chamadas por evento/CD; nenhum comportamento/contrato muda. A cobertura
  existente de antes/depois continua provando o conteúdo renderizado.

### D211 — 401 em leitura descarta lista, filtros, seleção e histórico e fecha o diálogo (A3)
- **Contexto:** o 401 das escritas já limpava formulário/chave, mas uma leitura 401 deixava listas, seleção e o
  diálogo de histórico montados até o interceptor navegar.
- **Escolha:** `tratarNaoAutenticado` incrementa as gerações, zera `lancamentos`/`contas`/`categorias`/
  `selecionados`/`historicoItens`/`historicoLancamento`, fecha o diálogo, cancela carregamentos e reseta
  formulário/chave; é chamado nos erros de `carregar`, `carregarMais` e `carregarHistorico`. Dois testes cobrem a
  consulta com o diálogo aberto e o próprio histórico.
- **Motivo:** defesa em profundidade do W4, independente da navegação do interceptor; nenhum dado financeiro fica
  em memória/tela depois do 401.

### D212 — `Retry-After` numérico, finito e limitado a 0–3600 antes de exibir (A4)
- **Contexto:** o header era interpolado cru; um valor não numérico/negativo/gigante virava texto arbitrário.
- **Escolha:** `Number`, `Number.isFinite` e `Math.trunc` com `clamp(0, 3600)`; não numérico não acrescenta o
  sufixo de segundos. Teste cobre `999999` → 3600, `-5` → 0, `12.9` → 12 e `abc` → texto padrão sem segundos.
- **Motivo:** o header é entrada externa e a tela só precisa de um número curto e estável; o servidor continua
  decidindo o bloqueio.

### D213 — Ids globais do histórico seguem para a F4 (A2/F4)
- **Contexto:** o histórico expõe `autorUsuarioId`/ids globais da trilha; na Fase 4 o espaço compartilhado exige
  nome/apelido do autor e revisão do escopo.
- **Escolha:** manter o comportamento atual (`Você`/`Usuário #id`/"Autor não disponível") e registrar a pendência
  em R20/spec/PROGRESS para a F4, sem mudar contrato agora.
- **Motivo:** resolver nomes exigiria junção com a tabela de usuários/privacidade e contrato novo; é decisão da F4
  (espaço compartilhado), fora desta correção.

### D214 — Evidência da rodada 1
- **Contexto:** a entrega tinha **365 Karma**; esta rodada acrescentou 11 testes de comportamento.
- **Escolha:** **376 testes Karma verdes** (365 + 11: trap de Tab, texto em back/forward, canonicalização válida e
  inválida, filtro morto, histórico sem grupo, `errosLote` no 409, `Retry-After`, 401 na lista e no histórico e a
  comparação de URL no domínio), sem alterar nenhum teste existente para baixo. Gate completo
  `bash scripts/verify-premium.sh` no HEAD desta rodada.
- **Motivo:** cada achado tem teste nomeado; o gate é a evidência, não uma afirmação.

## F1-T07-api (2026-11-30) — ajuste de saldo

### D215 — Escopo: só a parte `-api`, com V013 própria aditiva
- **Contexto:** o roadmap marca `F1-T07` com API ●, Web ● e Mobile ●; a regra é uma sub-tarefa por repositório. O
  ajuste é um novo tipo de `lancamentos` (V011/V012), não uma tabela nova.
- **Opções:** (a) só a API e deixar `-web`/`-mobile` pendentes; (b) adiantar a tela; (c) alterar a V011/V012 para
  caber a direção.
- **Escolha:** (a), com `V013__financas_ajustes.sql` aditiva (a V011/V012 ficam imutáveis — D117).
- **Motivo:** mesma regra das F1-T01..T06; uma migration publicada não é reescrita e o ajuste é uma coluna +
  constraints sobre `lancamentos`, coberta pela RLS/`GRANT` já existentes.

### D216 — Direção do ajuste: enum próprio `POSITIVO`/`NEGATIVO`, magnitude sempre positiva
- **Contexto:** RN-012 lista "ajuste positivo" (entrada) e "ajuste negativo" (saída); ADR-0003 proíbe valor negativo
  gravado (o sinal vem do tipo/direção). A transferência já usa `direcao_transferencia` (`SAIDA`/`ENTRADA`), mas essa
  coluna tem `CHECK` nulo fora de `TRANSFERENCIA` (V012).
- **Opções:** (a) reusar `direcao_transferencia`; (b) nova coluna `direcao_ajuste` com enum próprio; (c) permitir
  `valor_centavos` negativo no ajuste.
- **Escolha:** (b). `DirecaoAjuste` (`POSITIVO`/`NEGATIVO`), coluna `direcao_ajuste VARCHAR(8)` e o request usa
  `direcao` (o response/entidade/coluna usam `direcaoAjuste`). A magnitude continua `valor_centavos > 0`.
- **Motivo:** (a) violaria o CHECK da V012 e misturaria semântica; (c) quebraria o "sinal vem do tipo" (ADR-0003) e
  o `ck_lancamentos_valor_positivo`. O literal de RN-012 é "positivo/negativo".

### D217 — Sem categoria e com conta obrigatória (RF-014.2)
- **Contexto:** o ajuste corrige o saldo da conta, não é receita/despesa com categoria.
- **Escolha:** CHECK `tipo <> 'AJUSTE' OR (direcao_ajuste IS NOT NULL AND conta_id IS NOT NULL AND categoria_id IS
  NULL)` + o serviço grava `categoriaId = null`. A moeda vem da conta; conta arquivada recusa ajuste novo (409).
- **Motivo:** um ajuste com categoria poluiria relatórios por categoria (F3-T01) e a RN-022/RN-012 o definem como
  correção direta; mesma defesa de conta arquivada dos lançamentos/transferências (D77).

### D218 — Contrato: `POST/PUT/DELETE /api/financas/ajustes`, resposta = lançamento com `direcaoAjuste`
- **Contexto:** o ajuste é um lançamento; a leitura canônica é a lista (`GET /lancamentos` e `/consulta`).
- **Escolha:** sem `GET` próprio. `POST` (201 + `Location` + `Idempotency-Key`), `PUT /{id}` (com `versao`) e
  `DELETE /{id}`. A resposta é `LancamentoFinanceiroResponse` com o campo novo `direcaoAjuste` (aditivo, nulo nos
  demais tipos). `descricao`/`observacao` com a mesma defesa do lançamento; `moeda` opcional (igual à conta).
- **Motivo:** não duplica o contrato da lista; o `LancamentoFinanceiroResponse` já é a forma serializada do
  lançamento e ganhar um campo nulo é aditivo para os clientes existentes.
- **Nota de compatibilidade (D231):** `tipo=AJUSTE` **não** é aditivo para os clientes — a lista/consulta passam a
  devolver `AJUSTE`/`direcaoAjuste` e o web/app da F1-T03/T06 não sabem exibi-lo/editar/excluir/filtrar nem tirá-lo
  do lote. A flag **não** pode ser ligada em produção antes de `F1-T07-web`/`-mobile`.

### D219 — `pagoEm` opcional (nulo = pendente), como a transferência
- **Contexto:** RN-010/011 tratam pago e pendente; um ajuste pode ser imediato (pago) ou projetado (pendente).
- **Escolha:** `pagoEm` opcional; ausente/nulo = pendente. O cliente de ajuste imediato envia `pagoEm` = `data`.
- **Motivo:** mantém um único contrato de status (pago/pendente por `pagoEm`, D75) e evita inventar uma regra de
  "ajuste é sempre pago" que o modelo não exige.

### D220 — `AJUSTE` no mapa de sinal (RN-012) e no agrupamento do saldo
- **Contexto:** o saldo (F1-T05) agrupa por `tipo, direcao_transferencia`; sem a direção do ajuste, positivo e
  negativo cairiam no mesmo grupo e o sinal não seria distinguível.
- **Escolha:** `SinalLancamento.sinal(tipo, direcaoTransferencia, direcaoAjuste)` ganha o caso `AJUSTE`
  (`POSITIVO`→+1, `NEGATIVO`→−1, fail closed); as duas consultas de saldo passam a agrupar também por
  `direcao_ajuste` e a projeção expõe `direcaoAjuste`. A assinatura é package-private e só é usada no serviço de
  saldo e nos testes.
- **Motivo:** RN-012 exige o sinal do ajuste no saldo; o `switch` exaustivo obriga a decisão a cada tipo novo e o
  agrupamento por direção mantém a soma exata sem `CASE` no SQL (D152).

### D221 — A rota individual de lançamento recusa o ajuste (422 `AJUSTE_EM_ROTA_PROPRIA`)
- **Contexto:** `PUT/DELETE /api/financas/lancamentos/{id}` edita receita/despesa; um ajuste por ali teria dois
  caminhos de edição (o DTO não expressa a direção).
- **Escolha:** generalizar `exigirNaoTransferencia` → `exigirTipoIndividual`, recusando `TRANSFERENCIA` (422
  `TRANSFERENCIA_EM_PAR`, inalterado) **e** `AJUSTE` (422 `AJUSTE_EM_ROTA_PROPRIA`). O `PUT`/`DELETE` de ajuste por
  `/lancamentos/{id}` responde 422 antes de qualquer efeito.
- **Motivo:** mesma decisão da transferência (D123); um único caminho de edição/exclusão por recurso e o recurso
  existe (não é 404).

### D222 — Sem tabela/política/`GRANT`/índice novo
- **Contexto:** o ajuste é uma coluna aditiva em `lancamentos`; as 4 políticas da V011 e o `GRANT` de tabela já
  cobrem a linha inteira.
- **Escolha:** a V013 não cria tabela, política, `GRANT` nem índice; a guarda `AjustesSaldoBaseTests` prova isso e
  a lista de startup (`VerificacaoUsuarioRls`) continua com 7 tabelas. O initdb do `PostgresIntegrationTests` ganha
  a V013 como `13-v013.sql` e os privilégios viram `14-privilegios.sql`.
- **Motivo:** menor mudança possível e isolamento por espaço preservado sem novo privilégio; a `FORCE`/RLS herdada
  da V011 é a segunda camada.

### D223 — Testes: propriedades do sinal, HTTP, guarda e PostgreSQL (condição de merge)
- **Contexto:** cálculo financeiro exige propriedades (AGENTS.md); o ajuste toca o sinal do saldo (RN-012).
- **Escolha:** `SinalLancamentoTests` (+AJUSTE, count 4), `AjusteSaldoPropriedadesTests` (2 propriedades × 200
  magnitudes aleatórias), `SaldoFinanceiroServiceTests` (+ajuste no saldo), `AjustesSaldoApiTests` (CRUD, replay,
  bordas, saldo, isolamento), `AjustesSaldoFlagDesligadaTests`, `AjusteSaldoServiceTests` (defesa em profundidade) e
  `AjustesSaldoBaseTests` (guarda V013); cenários de ajuste em `PostgresIntegrationTests` (fluxo/constraints) e
  `PostgresRlsIsolationTests` (isolamento). `--postgres` segue **condição de merge** no CI (Ryuk/Colima no ambiente).
- **Motivo:** toda RN tocada com teste nomeado; a propriedade do sinal cobre o cálculo novo (magnitude × direção →
  saldo) e a paridade real fica no PostgreSQL.

### D224 — Documentação sem ADR nova
- **Contexto:** a tarefa segue ADR-0003 (dinheiro), ADR-0006 (RLS), ADR-0007 (erros) e ADR-0008 (trilha).
- **Escolha:** spec `docs/specs/F1-T07-ajuste-de-saldo.md`, `MODELO-DE-DADOS.md`, `database/migrations/README.md`,
  `docs/DEPLOY-VM-POSTGRESQL.md` §3.1, roadmap e PROGRESS; **sem ADR** e sem tocar em gate/CI/`opencode.jsonc`.
- **Motivo:** nenhuma decisão arquitetural relevante nova (sem dependência/serviço/infraestrutura); as escolhas são
  de contrato/regra registradas aqui e na spec.

## Pendências registradas para a Fase 1/release (F1-T07)

- **`-web`/`-mobile`:** consomem o contrato da spec §8 (formulário de ajuste com direção, valor, data, conta e
  descrição; `Idempotency-Key` por envio; edição/exclusão pela rota própria).
- **`--postgres`/CA-isolamento:** os cenários de ajuste em `PostgresIntegrationTests`/`PostgresRlsIsolationTests`
  (fluxo, constraints da V013 e isolamento por RLS) estão escritos e rodam no job `web-postgres`; `bash
  scripts/verify-premium.sh --postgres` é condição de merge, como nas tarefas anteriores.
- **Teto do saldo inicial (`> 2^53-1`)** continua com a F1-T10/owner (D165); o ajuste usa o teto de valor de
  lançamento (R$ 100 bi) já existente, dentro do inteiro seguro do JavaScript.

## Correções da revisão/auditoria da F1-T07-api (rodada 1, 2026-11-30)

> `reviewer`: **APROVADO COM RESSALVAS** (2 médios + baixos). `security-auditor`: **SEM ACHADO BLOQUEANTE/ALTO**
> (1 baixo de replay cross-space). Nenhum teste foi enfraquecido; nenhum contrato de sucesso mudou.

### D225 — Ordem da `versao` no `PUT`: conferida logo após carregar o ajuste
- **Contexto:** o `PUT` validava conta/moeda/arquivamento antes da `versao`; uma sessão velha podia receber
  `404`/`422`/`409` enganoso em vez do `CONFLITO_CONCORRENCIA` (mesma ressalva da `TransferenciaService`, D128).
- **Escolha:** `AjusteSaldoService.atualizar` compara a `versao` logo depois de `carregar`, antes de direção/conta/
  moeda/arquivamento. Novo teste `versaoVencidaVenceOutrosErros` prova 409 `CONFLITO_CONCORRENCIA` antes de
  `CONTA_ARQUIVADA` e de `MOEDA_INCOMPATIVEL`.
- **Motivo:** a versão vencida é o erro mais acionável (recarregar) e não deve ser mascarada por uma validação de
  entrada posterior; a validação de forma do DTO continua na borda (payload malformado é 400).

### D226 — `observacao` extraída para `CamposLancamento` (sem duplicação)
- **Contexto:** `LancamentoFinanceiroService` e `AjusteSaldoService` repetiam a mesma defesa de observação
  (`OBSERVACAO_INVALIDA` + normalização NFC + limite 2000).
- **Escolha:** `CamposLancamento.observacao(String)` concentra a regra (comportamento idêntico); os dois serviços
  delegam. `CamposLancamento` já era o helper compartilhado de descrição/centavos/data (D127).
- **Motivo:** uma única fonte para o texto devolvido cru aos clientes, sem divergência de mensagem/limite; nenhuma
  mensagem ou teste existente mudou.

### D227 — Testes de leitura (contrato): lista legada, consulta por tipo e GET individual
- **Contexto:** a leitura do ajuste não tinha teste de contrato.
- **Escolha:** `leituraDevolveAjuste` prova `GET /lancamentos`, `GET /lancamentos/consulta?tipo=AJUSTE` (filtro
  aceito) e `GET /lancamentos/{id}`, com `tipo=AJUSTE`/`direcaoAjuste`/`valorCentavos`/`moeda`.
- **Motivo:** fecha o contrato de leitura aditivo (`direcaoAjuste`) sem depender só da criação.

### D228 — Teste do lote: ajuste recusado sem efeito nem trilha parcial
- **Contexto:** o lote recusa o ajuste (D221), mas não havia prova.
- **Escolha:** `loteRecusaAjuste` envia `MARCAR_PAGO`, `EXCLUIR` e `MUDAR_CATEGORIA` sobre um ajuste → 422
  `AJUSTE_EM_ROTA_PROPRIA`, ajuste intacto (tipo/direção/valor) e nenhuma trilha `ALTERAR`/`EXCLUIR` gravada.
- **Motivo:** o lote é atômico (D185); o ajuste, como a transferência, é editado/excluído só pela rota própria.

### D229 — Teste PG: RLS com a conta do próprio espaço e replay cross-space
- **Contexto:** (baixo #3) o teste de RLS usava a conta do espaço A no insert do espaço B — a FK composta podia
  recusar antes da política, ambíguo; (baixo #12) a chave única por espaço não tinha prova de replay cross-space.
- **Escolha:** `ajustesPorEspaco` captura a conta do espaço B e a usa no insert — só a política (`42501`) pode
  recusar. No fluxo PG, B com a mesma chave K de A não recebe o id/resposta de A (mesmo corpo com a conta de A →
  404; corpo próprio → 201 com id próprio).
- **Motivo:** prova isolada de cada camada (FK satisfeita → só RLS) e que a idempotência não vaza resposta entre
  espaços (RN-100).

### D230 — Testes de bordas HTTP e edição em conta arquivada
- **Contexto:** bordas do ajuste sem teste HTTP e a regra D77 (conta arquivada editável) sem prova no ajuste.
- **Escolha:** `bordasDeValorEContaDeOutroEspaco` (conta de outro espaço → 404; `1`, ímpar e `TETO_CENTAVOS` aceitos;
  `TETO+1` e `Long.MAX_VALUE` → 400 `DADOS_INVALIDOS` com `errors[valorCentavos]`) e `edicaoEmContaArquivada` (`PUT`
  mantendo a conta arquivada → 200; trocando para outra arquivada → 409 `CONTA_ARQUIVADA`).
- **Motivo:** fecha os limites de representação e o contrato de arquivamento sem mudar o comportamento.

### D231 — Compatibilidade do Web: a flag não pode ser ligada antes de `-web`/`-mobile`
- **Contexto:** `tipo=AJUSTE`/`direcaoAjuste` **não** são aditivos para os clientes existentes: a lista/consulta
  passam a devolver `tipo=AJUSTE` e `direcaoAjuste`, e o web/app da F1-T03/T06 não sabem exibir o sinal, editar/
  excluir pela rota própria, filtrar `tipo=AJUSTE` nem excluí-lo do lote.
- **Escolha:** **não** ligar `MODULOS_FINANCAS_HABILITADO` em produção até a `F1-T07-web` (e a `-mobile`) tratarem
  `AJUSTE`/`direcaoAjuste`. Registrado em D218 (nota), spec §12.5/§13.4, PROGRESS e roadmap. A correção funcional é
  da `F1-T07-web`, próxima parte.
- **Motivo:** a parte `-api` é uma sub-tarefa; habilitar a flag sem o cliente correspondente quebraria a exibição/
  edição dos ajustes que a própria API passa a entregar.

### D232 — Lock dos `ADD CONSTRAINT ... CHECK` da V013 (documentação operacional)
- **Contexto:** os três `ADD CONSTRAINT ... CHECK` da V013 (mais o `DROP`/`ADD` do CHECK do tipo) fazem varredura
  da tabela sob lock exclusivo — janela curta hoje (MVP), mas proporcional ao volume de `lancamentos`.
- **Escolha:** **manter** a migration já revisada (sem `NOT VALID`) e registrar no `database/migrations/README.md`
  e no `docs/DEPLOY-VM-POSTGRESQL.md` que, se o volume crescer, aplicar `NOT VALID` + `VALIDATE CONSTRAINT` com
  `lock_timeout` em janela própria. Não é alteração da V013 agora.
- **Motivo:** para o volume pessoal do MVP a validação imediata é mais simples e já garante a invariante; o guia
  fica pronto para quando a tabela crescer, sem reescrever migration publicada.

## F1-T07-web (2026-11-30) — ajuste de saldo no web

### D233 — Formulário no modo “Ajuste de saldo” da tela de lançamentos (sem rota nova)
- **Contexto:** a spec §9 aceita o formulário “na tela de contas ou na de lançamentos”; a lista em que o ajuste deve
  ser exibido/editado/excluído é `/financas/lancamentos`.
- **Opções:** (a) quarto modo do formulário existente na tela de lançamentos; (b) card/componente novo na tela de
  contas com navegação para editar na lista; (c) página própria `/financas/ajustes`.
- **Escolha:** (a). O tipo `AJUSTE` é a quarta opção do formulário, com os campos comuns (valor, data, conta,
  descrição, observação, `pagoEm`) e o select de direção.
- **Motivo:** a lista onde o ajuste é editado/excluído já está na tela; (b) duplicaria formulário/estado e (c) criaria
  rota sem ganho. Reaproveita `campo-dinheiro`/`campo-data`, idempotência, `versao`, erros por campo e foco — os
  mesmos comportamentos já provados na F1-T03/T04/T06.

### D234 — Request `direcao`/response `direcaoAjuste`, `moeda` omitida e `pagoEm` pelo mesmo checkbox
- **Contexto:** o contrato §8 usa `direcao` na criação/edição e `direcaoAjuste` na resposta; `moeda` é opcional e
  a conta já a define; `pagoEm` nulo = pendente (D219).
- **Escolha:** `AjusteSaldoCriacao`/`AjusteSaldoAtualizacao` enviam `direcao`, sem `moeda` (ausente = moeda da
  conta) e sem categoria; o formulário reusa o checkbox “Já foi pago” para preencher `pagoEm`.
- **Motivo:** mesma regra do lançamento (D76) e nenhum cálculo/conversão no cliente; o servidor continua sendo a
  autoridade da moeda e do status.

### D235 — Ajuste fora da seleção e das ações em lote
- **Contexto:** a API recusa `MARCAR_PAGO`/`MARCAR_PENDENTE`/`MUDAR_CATEGORIA`/`EXCLUIR` sobre ajuste com 422
  `AJUSTE_EM_ROTA_PROPRIA` (D221); a tela oferecia checkbox a todo tipo diferente de transferência.
- **Escolha:** o ajuste não renderiza checkbox, fica fora de `lancamentosSelecionaveis`, de “Selecionar todos” e de
  `itensSelecionados`; o lote nunca o envia.
- **Motivo:** um 422 previsível não deve ser alcançável pela interface; a edição/exclusão do ajuste tem caminho
  próprio e a API continua validando (defesa em profundidade).

### D236 — Edição/exclusão pela rota própria, com `versao` e tipo travado
- **Contexto:** `PUT/DELETE /lancamentos/{id}` recusa ajuste (422); a rota própria é `/ajustes/{id}`.
- **Escolha:** `editar()`/`excluir()` desviam por `tipo === "AJUSTE"` para `AjusteSaldoService`; o `PUT` leva a
  versão lida no item e o tipo fica `disabled` com só `AJUSTE` nas opções. 409/404 seguem o comportamento da tela
  (sai da edição/fecha confirmação, recarrega e preserva a mensagem).
- **Motivo:** um único caminho de edição/exclusão por recurso (mesma decisão da transferência, D123/D136) e nenhuma
  conversão acidental de ajuste em receita/despesa.

### D237 — Sinal pela direção, “Sem categoria”, filtro `tipo=AJUSTE` e direção no histórico
- **Contexto:** `AJUSTE`/`direcaoAjuste` passam a vir na lista e no histórico (D218/D231); sem tratamento, a tela
  exibiria o ajuste com o sinal de despesa e “—”.
- **Escolha:** valor com `+`/`-` pela direção, badge “Ajuste de entrada/saída”, meta “Sem categoria”, `AJUSTE` no
  select de tipo e em `TIPOS_VALIDOS` da URL, e o campo `direcaoAjuste` no diálogo de histórico
  (“Direção do ajuste”, “Entrada”/“Saída”).
- **Motivo:** o ajuste é neutro em relação a receita/despesa; exibir o sinal correto e a direção evita leitura
  errada do realizado e mantém o filtro/trilha coerentes com a API.

### D238 — Direção com rótulos de entrada/saída e sem default de pagamento
- **Contexto:** RN-012/§8.2 usam `POSITIVO` (entrada) e `NEGATIVO` (saída); D219 deixa `pagoEm` opcional.
- **Escolha:** o select mostra “Entrada (soma ao saldo)”/“Saída (subtrai do saldo)” com dica de que a magnitude é
  sempre positiva; o checkbox “Já foi pago” continua desmarcado por padrão (pendente) e o usuário escolhe.
- **Motivo:** o rótulo técnico não é autoexplicativo; não se inventa “ajuste é sempre pago” — o status é um dado do
  usuário e o pendente entra no previsto (RN-010/RN-011), como no lançamento.

### D239 — Sem ADR, backend ou dependência nesta parte
- **Contexto:** a tarefa é só cliente Angular sobre contrato aprovado; segue ADR-0003/0007/0008 e a spec §8.
- **Escolha:** apenas `frontend/src/app/financas/**` e documentação; nenhum arquivo de `backend/`, `database/`,
  Tarefas/Admin, `opencode.jsonc` ou gate. Nenhuma dependência nova.
- **Motivo:** nenhuma decisão arquitetural nova; a parte não muda contrato, schema nem infraestrutura.

### D240 — Evidência de testes e gate da parte
- **Contexto:** a tela toca dinheiro, exibição e edição; a evidência precisa ser verificável.
- **Escolha:** 21 testes novos (3 de `AjusteSaldoService`, 1 do domínio de filtros, 1 do domínio de histórico, 1 de
  `agruparLancamentos` e 15 do componente — 11 da entrega: exibição/sinal, criação positiva/negativa pendente,
  idempotência, edição, 409, exclusão, lote, filtro, 400 da direção e W4; 4 da rodada 1: validação local/dica da
  direção, direção nula neutra + histórico por nome do registro, “data do ajuste” e 401 em ação) e **397 Karma
  verdes**; gate completo `bash scripts/verify-premium.sh` verde (backend H2 inalterado + `package` +
  `tsc`/build/Karma); `--postgres` não se aplica (sem backend/banco).
- **Motivo:** cada comportamento novo tem teste nomeado e nenhum teste existente foi alterado para baixo.

### D241 — A D231 fecha para o web; a flag continua desligada até a `-mobile`
- **Contexto:** a D231 condicionou a flag de produção ao tratamento de `AJUSTE`/`direcaoAjuste` pelas telas; a parte
  `-web` agora exibe, edita/exclui pela rota própria, filtra e mantém o ajuste fora do lote.
- **Escolha:** a exigência da D231 está atendida para o **web**; `app.modulos.financas.habilitado` continua `false` por
  padrão e só pode ser ligada em produção depois da `F1-T07-mobile` (mesma regra dos clientes).
- **Motivo:** manter as duas superfícies (web e app) coerentes antes de expor o tipo novo em produção.

### D242 — Correções da revisão/auditoria da F1-T07-web (rodada 1)
- **Contexto:** `reviewer` APROVADO COM RESSALVAS e `security-auditor` SEM ACHADO BLOQUEANTE/ALTO; as ressalvas foram
  status do erro da direção, referência de decisão, fonte única da direção, acessibilidade do histórico/dica, direção
  nula na exibição, predicado do lote, alinhamento do placeholder, texto da data, 401 nas ações e documentação.
- **Escolha:** o 400 (não 422) da direção ficou provado com `problema(400, …)` no componente e corrigido em §14.3/D240;
  o teste de `historico-lancamento.spec.ts` cita D237; o template renderiza as opções a partir de `direcoesAjuste`
  (fonte única) e o controle ganhou validador `POSITIVO|NEGATIVO` com **mensagem local** em `erroDirecao`; o
  `aria-label` do histórico usa `nomeDoRegistro`; a dica da direção tem `id` e entra no `aria-describedby` quando não
  há erro (o erro tem prioridade); `direcaoAjuste` nulo exibe valor neutro, badge sem classe de receita/despesa e
  “Ajuste de saldo”; `podeEntrarNoLote` é o predicado único do lote; `.selecao-vazia` tem a largura do checkbox;
  `erroData` diz “data do ajuste”; `tratarErroDeAcao`/`tratarErroDeAcaoTransferencia`/`tratarErroDoLote` chamam
  `tratarNaoAutenticado` no 401, que zera também filtros/busca/`urlAtual`, confirmações e focos pendentes. Threat
  model (W4/W12/§9.1), PROGRESS e a spec §8.2/§14.3 foram atualizados. **397 Karma verdes** (393 + 4).
- **Motivo:** fechar as ressalvas com comportamento testado e documentação coerente, sem mudar contrato, backend,
  migration, gating ou dependência.

## F1-T08-api (2026-11-30) — resumo financeiro (RF-060)

### D243 — Total do dashboard: ativas no total e arquivadas em bloco separado (fecha D164)
- **Contexto:** a RN-015 diz que conta arquivada não soma no "saldo total" do dashboard por padrão; a F1-T05 fixou o
  total de `/saldos` como a soma exatamente das contas devolvidas (D153) e deixou a borda da transferência com uma
  perna arquivada para a F1-T08 (D164). As opções eram: total de todas as contas (inclui arquivadas), arquivadas em
  bloco separado ou exclusão do par inteiro.
- **Escolha:** `saldoTotalCentavos` = realizado de hoje das **contas ativas**, exatamente o total padrão de
  `/api/financas/saldos`; `saldoArquivadasCentavos` = realizado de hoje das **arquivadas**, em bloco separado e fora do
  total. Uma transferência ativa→arquivada reduz o total ativo pela perna `SAIDA` e aparece pelo valor da perna
  `ENTRADA` no bloco das arquivadas; o par **não** é excluído e o cliente não soma os blocos. `/saldos` não muda.
- **Motivo:** é o literal da RN-015 e a menor mudança possível no contrato da F1-T05; "total de todas as contas"
  contradiria o "por padrão" da regra e "excluir o par inteiro" faria o saldo da conta ativa divergir do saldo real
  dela. Os dois números do servidor deixam a borda transparente sem cálculo no cliente (D153/D164).

### D244 — `GET /api/financas/resumo`, sem parâmetros e no mês civil do `hoje`
- **Contexto:** o dashboard precisa de uma leitura única e autoritativa; a F1-T05 já devolve `hoje`/`data` e o
  `espacos.dia_inicio_mes`/RN-061 define o mês financeiro do orçamento (F2-T07).
- **Escolha:** rota **aditiva** `GET /api/financas/resumo`, sem query e sem corpo; `hoje` no fuso do espaço (RN-080);
  `mesInicio`/`mesFim` são o primeiro/último dia do **mês civil** do `hoje`. Não há escolha de data/período nesta
  versão (relatórios por período são F3). Flag, Bearer e `no-store` já valem pelo guard/filtro.
- **Motivo:** "resumo" é o hoje do espaço; aceitar data criaria um contrato de relatório sem produto definido e
  duplicaria a responsabilidade da F3. RN-061 é do orçamento, não do fluxo do dashboard.

### D245 — Fluxos do mês por competência, pagos + pendentes, só receita/despesa; resultado no domínio
- **Contexto:** "receitas × despesas do mês" admite caixa (`pagoEm`) ou competência (`data`), só pagos ou pagos +
  pendentes, e a transferência/ajuste não são receita nem despesa (RN-012/RN-022). A RN-060 (orçamento) já usa
  despesas pagas **e** pendentes da categoria e filhas no mês.
- **Escolha:** `receitasMesCentavos`/`despesasMesCentavos` somam `data` dentro do mês, **pagas e pendentes**, somente
  `RECEITA`/`DESPESA`; `resultadoMesCentavos = receitas − despesas` em `ResumoFinanceiro.resultadoDoMes` (pode ser
  negativo). Transferência, ajuste, mês anterior/seguinte ficam fora. Conta arquivada e lançamento anterior à
  `data_saldo_inicial` entram no **fluxo** (RN-014/RN-015 são regras de saldo, não de competência), documentado no §8.2.
- **Motivo:** é a leitura do mês que o usuário vê na lista e a mesma base do orçamento (RN-060); o caixa já está no
  saldo realizado/previsto. O resultado é fórmula financeira e fica no domínio, nunca no cliente.

### D246 — Despesas por categoria raiz, com conservação da soma
- **Contexto:** a RF-060 pede "despesas por categoria"; a RN-060 conta a categoria **e suas subcategorias** e a RN-070
  limita a dois níveis. Mostrar cada filha separada fragmenta o gráfico e não conversa com o orçamento.
- **Escolha:** agrupar a despesa do mês na **raiz** (raiz + filhas), com nome/cor da raiz, ordenado por valor
  decrescente e id da raiz no empate; a soma das linhas é exatamente `despesasMesCentavos`. A resolução/soma fica em
  `ResumoFinanceiro.agruparDespesasPorRaiz` (domínio puro), que falha alto em árvore/dado incoerente.
- **Motivo:** o gráfico do dashboard é macro (igual ao orçamento) e a raiz tem uma linha estável; a conservação da soma
  é testada por propriedade e evita centavo perdido/duplicado entre níveis.

### D247 — "Próximas contas": pendentes futuras de receita/despesa, limite 10, sem invadir a F2-T09
- **Contexto:** a RF-060 não define "próximas contas"; a F2-T09 é a dona de contas a pagar/receber, vencidos e
  lembretes. A F1 não tem entidade de conta a pagar nem recorrência.
- **Escolha:** `proximasContas` = lançamentos com `pagoEm` nulo e `data >= hoje` (o `hoje` do espaço), somente
  `RECEITA`/`DESPESA`, em `data asc, id asc`, no máximo **10**. Vencido pendente **não** é "próxima" (entra no
  `saldoPrevistoFimMes`); transferência e ajuste ficam fora; a lista é uma consulta única, com nome de conta/categoria
  já carregados (sem N+1). O dashboard não cria entidade, recorrência, job ou notificação.
- **Motivo:** responde "o que vence agora" no escopo do MVP sem antecipar o contrato da F2-T09; o limite evita payload
  grande e a ordem de vencimento é a útil para a tela.

### D248 — Reuso do cálculo de saldos duas vezes (hoje/fim do mês), com o custo registrado
- **Contexto:** a F1-T05 calcula realizado/previsto por conta com 2–3 agregações indexadas e deixou o fator
  "nº de contas × consultas" e a medição de p95 para a F1-T08 (D155/D164). O dashboard precisa do realizado de hoje
  (total) e do previsto do fim do mês.
- **Escolha:** chamar `SaldoFinanceiroService.calcular(..., incluirArquivadas=true)` **duas vezes** — `data=null`
  (hoje do fuso) e `data=fimMes` — e separar ativas/arquivadas em Java; quando `fimMes == hoje`, reaproveitar a
  primeira chamada (uma só). Somar em `Dinheiro` e converter estouro em falha alta. **Sem** consulta única, índice ou
  migration agora. Custo documentado: 2 × (2–3 consultas por conta) + 3 agregações fixas + 1 leitura de categorias +
  1 leitura de contas; as duas leituras são feitas **depois** das três consultas de lançamento (D256). p95 com 10
  mil lançamentos e eventual consulta única por `join`/índice ficam com a **F1-T10** (RNF-02); leitura em
  `READ COMMITTED` como o módulo.
- **Motivo:** reusa a fórmula e o `Clock`/fuso já testados (não duplica RN-010/011/014), mantém `/saldos` intacto e não
  cria índice sem medição real. A borda de dois blocos (D243) exige saber a conta, o que a chamada com
  `incluirArquivadas=true` já entrega.

### D249 — O N+1 do lote da F1-T06 não é usado nem corrigido aqui
- **Contexto:** a F1-T06 anotou o lote com 1 SELECT por item (até 100) e deixou `findByIdInAndEspacoId` para a F1-T08
  avaliar quando o dashboard medisse o p95 (D195). O dashboard não executa o lote.
- **Escolha:** o resumo não usa `LancamentoFinanceiroLoteService` nem carrega item por id; as próximas contas são uma
  consulta com `Pageable(0, 10)`. Nenhum `findByIdInAndEspacoId` é adicionado nesta parte; o N+1 do lote continua com
  a **F1-T10** (D195).
- **Motivo:** otimizar um caminho que o dashboard não percorre seria mudança fora do escopo, sem medição.

### D250 — Fórmulas no `financas.dominio` e propriedades de 200 casos
- **Contexto:** a skill do domínio exige função pura e comparação/teste de propriedades para cálculo financeiro;
  o dashboard tem duas fórmulas próprias (resultado do mês e agrupamento por raiz).
- **Escolha:** `ResumoFinanceiro` (Java puro) expõe `resultadoDoMes` e `agruparDespesasPorRaiz`; somas com `Dinheiro`,
  sem `float`, com estouro detectado e falha alta em árvore/dado incoerente. `ResumoFinanceiroPropriedadesTests`
  roda 200 casos para conservação da soma, ordenação e `resultado + despesas = receitas`; `ResumoFinanceiroTests`
  cobre bordas e incompatibilidade de moeda. Saldo/previsto continuam cobertos pelas propriedades da F1-T05.
- **Motivo:** mantém a fórmula num único lugar previsível e protege as agregações contra erro de centavo, que é o
  risco central do módulo (RN-001/ADR-0003).

### D251 — DTO na borda, montagem no serviço, moeda no topo e nenhum dado interno
- **Contexto:** a F1-T05 colocou o `SaldosResponseMapper` no pacote `service` (D162) e o teste de arquitetura proíbe
  `dto → service`; o dashboard tem três DTOs novos.
- **Escolha:** `ResumoFinanceiroResponse`, `DespesaCategoriaResponse` e `ProximaContaResponse` no `dto`, montados por
  `ResumoFinanceiroResponseMapper` no `service`; `ResumoDoEspaco` interno carrega `Dinheiro`/primitivos, nunca entidade.
  `moeda` no topo cobre todos os valores (uma moeda por espaço até F4-T03); o item de próxima conta repete `moeda`
  porque é um lançamento. Datas ISO, centavos inteiros, sem `espacoId`/dono/IP/UA/`versao`/`Location`/trilha.
- **Motivo:** mantém a direção `controller → service → dto` e o padrão das F1-T03/T05/T06; o cliente não precisa de
  uma segunda chamada para nome de conta/categoria.

### D252 — Sem entrada a validar; dado gravado/estouro vira 500 genérico
- **Contexto:** a rota não tem query/body; os únicos erros possíveis são autenticação/flag e dado do banco.
- **Escolha:** moeda/agregado/categoria/lançamento de próxima conta incoerente e estouro de `long` viram
  `IllegalStateException` com o original **suprimido** (500 `ERRO_INTERNO` com `correlationId`, sem detalhe/valor),
  como D160/D161/D165; nenhum 400/422 de entrada é inventado. 401 sem token e 404 com a flag desligada seguem o
  guard. O `GET` não consome o rate limit de escritas (DD-02).
- **Motivo:** fail closed e Problem Details sem detalhe interno (ADR-0007); um 4xx diria ao cliente para corrigir uma
  requisição que não tem campo errado.

### D253 — Sem migration/índice/entidade/dependência e sem ADR; threat model ganha R22
- **Contexto:** o dashboard é leitura sobre `contas_financeiras`, `categorias_financeiras` e `lancamentos`, que já
  têm RLS/GRANT e índices (V009/V010/V011). A tarefa não muda schema nem arquitetura, mas cria uma agregação nova
  sem rate limit de leitura.
- **Escolha:** nenhuma migration, tabela, view, índice, entidade ou dependência; nenhum arquivo de Tarefas/Admin/
  núcleo. **Sem ADR** — as escolhas são de contrato/consulta e estão na spec §8 e nestas decisões (AI-GUIDELINES §1.5/
  ADR-0002). O `THREAT-MODEL.md` ganhou **R22** (resumo agregado sem rate limit de leitura, dono F1-T10).
- **Motivo:** os índices atuais cobrem as consultas (período por `espaco_id/data`, categoria + data, conta + data) e
  criar índice/migration sem medição contraria o "menor mudança" e o processo manual de migrations; ADR não é
  necessário para leitura aditiva.

### D254 — Evidência: 26 testes H2 novos, gate do backend e PostgreSQL no CI
- **Contexto:** a parte toca dinheiro/leitura e a condição de merge inclui PostgreSQL; o ambiente local não tem
  Docker funcional (Ryuk/Colima).
- **Escolha:** **26 testes H2 novos na entrega** — 6 `ResumoFinanceiroTests`, 3 `ResumoFinanceiroPropriedadesTests`
  (200 casos cada), 7 `ResumoFinanceiroServiceTests`, 9 `ResumoFinanceiroApiTests` e 1 no
  `SaldosFinanceirosFlagDesligadaTests` —, total **557 H2, 0 falhas/erros/skips**; `bash
  scripts/verify-premium.sh --backend` verde. A rodada 1 da revisão acrescentou **2 testes** (1 de serviço para a
  corrida benigna e 1 de domínio para a mensagem de log), levando a **28 novos / 559 H2** (D256).
  Dois cenários PostgreSQL escritos (`resumoFinanceiroNoPostgreSQL` no
  fluxo e `resumoAgregadosPorEspaco` sob RLS); `bash scripts/verify-premium.sh --postgres` executou **45 testes e
  ignorou todos** pelo Ryuk/Colima — **condição de merge no CI** (`web-postgres`), como nas tarefas anteriores.
- **Motivo:** cobre contrato, bordas, isolamento, flag, fuso/mês, estouro/dado incoerente e as propriedades exigidas
  para cálculo financeiro; o `--postgres` local não pode ser declarado verde quando o relatório marca `skipped`.

### D255 — Handoff: clientes, F1-T10 e a flag
- **Contexto:** a API está pronta, mas `-web`/`-mobile` ainda não consomem o resumo; a performance real e a
  representação de valores enormes nos clientes têm dono posterior; a flag de Finanças continua desligada até a
  `F1-T07-mobile` (D231/D241).
- **Escolha/registro:** `-web`/`-mobile` implementam a tela sobre a §8 (só formatação, sem somar blocos); p95 com 10
  mil lançamentos, consulta única/índice novo, `REPEATABLE READ` e o teto `2^53-1` ficam com a **F1-T10/owner**
  (D155/D165/D248); o N+1 do lote da F1-T06 não foi usado nem corrigido aqui (D249) e segue com a F1-T10; os cenários
  PG são condição de merge no CI. A API é aditiva: `/saldos` e os demais contratos não mudaram.
- **Motivo:** entregar a leitura autoritativa agora sem antecipar decisões de produto/performance que exigem dados
  reais e sem mudar o gating dos clientes.

### D256 — Mapas de conta/categoria lidos depois das consultas de lançamento (correção da rodada 1)
- **Contexto:** a rodada 1 do `reviewer` apontou que `ResumoFinanceiroService` montava `contasPorId` (do cálculo de
  saldos de hoje) e `categoriasPorId` **antes** de `proximasPendentes`. Uma conta/categoria criada por outra
  requisição com um lançamento pendente entre as consultas não estaria nesses mapas e `proximaConta`/
  `agruparDespesasPorRaiz` falhariam com 500 — uma corrida benigna, não dado corrompido.
- **Escolha:** executar primeiro as três consultas de lançamentos (somas por tipo, somas por categoria e
  `proximasPendentes`) e só então ler as categorias (`findByEspacoId`) e as contas
  (`ContaFinanceiraRepository.findByEspacoIdOrderByNomeAsc`). Os totais/lista da RN-015 continuam vindo de
  `hojeSaldos`; a leitura de contas serve só para resolver `contaId → nome` das próximas. As FKs `RESTRICT` de
  `lancamentos` impedem apagar conta/categoria **em uso**, então todo id retornado pelas consultas de lançamento
  existe quando o mapa é lido. A garantia vale **enquanto o lançamento existe**: apagar o lançamento e, em seguida,
  a conta/categoria antes das leituras 6/7 é a corrida **destrutiva**, que o snapshot/`REPEATABLE READ` da
  **F1-T10** cobre (D255/spec §12.5), não esta ordem. Custo fixo passa a 3 agregações + 1 leitura de categorias +
  1 leitura de contas (D248).
- **Recontagem após a rodada 1:** **559 H2** (531 antes da entrega + 26 da entrega + 2 desta rodada: 1 de serviço
  para a corrida benigna e 1 de domínio para a mensagem de log), conforme D254; 0 falhas/erros/skips.
- **Motivo:** elimina o 500 de concorrência normal sem mudar o contrato de sucesso nem a semântica dos totais, e
  mantém o caminho sem N+1. Alternativas (ignorar ids ausentes, consultar por id no laço ou tratar a corrida como
  dado corrompido) esconderiam dado legítimo ou criariam N+1/falha falsa. O teste de serviço novo cobre o caso com
  `InOrder`, e o teste H2 de isolamento passou a incluir uma pendente futura no espaço A.

## F1-T08-web (2026-11-30) — tela de resumo financeiro (dashboard)

### D257 — Resumo em `/financas/resumo`, com a entrada do módulo preservada e Resumo no nav
- **Contexto:** `/financas` redireciona para `contas` desde a F1-T01 (D27) e o seletor de módulo/bottom nav do
  shell apontam para `/financas`; a sub-navegação era Contas · Lançamentos · Categorias. O dashboard precisa ser
  alcançável sem tocar no shell.
- **Opções:** (a) `/financas` passar a abrir o resumo, mantendo `contas` na URL; (b) rota nova
  `/financas/resumo` com o redirect atual intacto; (c) mudar o seletor de módulo para apontar ao resumo.
- **Escolha:** (b): `{ path: "resumo", component: ResumoFinanceiroComponent }` em `financas.routes.ts`,
  `{ path: "", pathMatch: "full", redirectTo: "contas" }` **inalterado** e o item **Resumo** como primeiro link do
  `app-financas-nav` (Resumo · Contas · Lançamentos · Categorias). `/financas/contas`, `/lancamentos` e
  `/categorias` continuam nas mesmas URLs; seletor de módulo e bottom nav do shell não mudam.
- **Motivo:** é a opção que menos muda o que existe (critério do modo autônomo): não altera o alvo do redirect, o
  teste de `/financas` → `contas` nem a decisão D27, e o dashboard fica a um clique de qualquer tela do módulo pelo
  mesmo padrão de sub-navegação da D66. (a) mudaria a entrada do módulo e o teste existente sem uma decisão de
  produto de que o dashboard é a tela inicial; (c) mexeria no shell (risco de regressão em Tarefas). Tornar o
  resumo a entrada é uma mudança de uma linha no redirect, a decidir com a F1-T10/owner (D261).

### D258 — Composição da tela: valores literais, blocos separados e nenhuma soma no cliente
- **Contexto:** o §8 devolve `saldoTotalCentavos`, `saldoArquivadasCentavos`, `saldoPrevistoFimMesCentavos`,
  `receitasMesCentavos`, `despesasMesCentavos`, `resultadoMesCentavos`, `despesasPorCategoria[].centavos` e
  `proximasContas[]`. A RN-015 manda as arquivadas fora do total; a ADR-0003 proíbe cálculo financeiro no cliente.
- **Escolha:** quatro blocos — saldos (ativas + previsto), bloco de arquivadas separado com o aviso de "fora do
  total", fluxos do mês (receitas/despesas/resultado) e o par de listas (despesas por raiz e próximas contas).
  Todos os números são exibidos **exatamente** como o servidor devolveu: nenhuma soma de blocos, nenhum total
  geral, nenhuma porcentagem/divisão, nenhum recálculo do resultado (que aceita negativo e zero). A única
  transformação de exibição é o sinal das próximas contas (`+` receita/− despesa, RN-012), a mesma convenção da
  lista da F1-T03, e a cor `#RRGGBB` validada antes de virar estilo.
- **Motivo:** o contrato já entrega o dashboard pronto; somar/porcentuar no cliente violaria a RN-001/ADR-0003 e a
  skill do domínio, além de divergir do servidor na borda da RN-015/D243. O teste de componente usa fixture
  incoerente (resultado e totais literais) para provar que nada é recalculado.

### D259 — Links do resumo para a lista filtrada da F1-T06
- **Contexto:** a spec pede "próximas contas com link para a lista filtrada (F1-T06)"; a lista aceita
  `de`/`ate`/`contaId`/`categoriaId`/`status`/`tipo` na URL (o texto de busca fica em memória) e o filtro
  `categoriaId` de raiz inclui as filhas (RF-02).
- **Escolha:** despesa por categoria → `/financas/lancamentos?de=<mesInicio>&ate=<mesFim>&tipo=DESPESA&categoriaId=<id>`;
  próxima conta → `?de=<data>&ate=<data>&tipo=<tipo>&contaId=<id>&categoriaId=<id>` (conta/categoria só quando não
  nulas); card de fluxos → `?de=<mesInicio>&ate=<mesFim>`. Sem `status` (o item pode ter sido pago até o clique) e
  sem `texto`/descrição na URL (W4/D196).
- **Motivo:** o link do mês reproduz o número da categoria raiz (com as filhas) e o da próxima conta mostra o
  lançamento no próprio dia sem esconder o que já foi pago. Filtros estruturados são o que a F1-T06 persiste; levar
  busca para a URL reintroduziria o risco R21 sem necessidade.

### D260 — Leitura pura, W4 e resposta fora do contrato
- **Contexto:** o dashboard é só leitura e a tela não tem formulário; a resposta pode chegar truncada/corrompida
  (API/versão) e a sessão pode cair.
- **Escolha:** serviço apenas `GET` (sem `Idempotency-Key`, corpo ou parâmetro); nenhum valor em
  `localStorage`/`sessionStorage`; 401 descarta o resumo da memória e mostra a mensagem de sessão (W4); erro comum
  oferece "Tentar novamente"; resposta fora do §8 vira "A resposta do servidor veio em um formato inesperado." com
  retry, em vez de quebrar o template (defesa A4 da F1-T01); moeda fora da escala 2 e centavos fora do intervalo
  seguro viram `—`; a geração descarta resposta de carga antiga quando "Atualizar"/retry dispara outra.
- **Motivo:** mantém a leitura sem efeito colateral e sem PII em storage (security-core/W4), fecha a tela para dado
  inesperado sem inventar número e repete o comportamento já testado em Contas/Saldos; nada disso muda o contrato
  do servidor.

### D261 — Evidência: 22 testes novos, gate frontend e pendências
- **Contexto:** a parte toca só o cliente Angular sobre um contrato já entregue; `--postgres` não se aplica e o
  ambiente local não deve ser declarado verde para banco.
- **Escolha/registro:** **22 testes novos** — 17 do `ResumoFinanceiroComponent`, 2 do
  `ResumoFinanceiroService`, 2 do `financas.routes.spec` (`/financas/resumo` e flag desligada) e 1 do
  `FinancasNavComponent` (`/financas/resumo` ativo) —, **419 Karma** (397 + 22) e `bash
  scripts/verify-premium.sh` **full verde** (backend **559 H2** inalterado + `package` + `tsc`/build + 419 Karma).
  Sem backend/migration/dependência e sem arquivo de Tarefas/Admin/shell. Pendências: `-mobile` na aba Resumo;
  tornar o resumo a entrada de `/financas` fica com a F1-T10/owner (D257); p95/índice/`REPEATABLE READ`/teto
  `2^53-1` seguem com a F1-T10 (D155/D165/D248); a flag continua `false` até a `F1-T07-mobile` (D231/D241).
- **Motivo:** cobre contrato, estados, W4, acessibilidade, links, negativo/zero e a prova de que a tela não soma;
  o gate completo é o do repositório e nenhum teste existente foi alterado para baixo (as únicas mudanças em
  testes existentes foram a contagem/ordem do nav e o novo cenário de rota).

## Correções da revisão/auditoria da F1-T08-web (rodada 1, 2026-11-30)

### D262 — Shape do resumo: omitidos × nulos, datas do domínio, tetos e label in name
- **Contexto:** a revisão aprovou com ressalvas e a auditoria não teve achado bloqueante/alto/médio; restaram
  baixos: (i) o `aria-label` do link "Ver na lista" não continha o texto visível (WCAG 2.5.3); (ii) o validador
  só aceitava `null` explícito para `cor`/`contaId`/`contaNome`/`categoriaId`/`categoriaNome`, embora o modelo
  permita nulo — uma resposta que omite a chave caía em "formato inesperado"; (iii) `hoje`/`mesInicio`/`mesFim`
  e `item.data` não eram validados pelo calendário e as listas não tinham teto; (iv) o caso único de shape era
  raso; (v) os títulos não citavam as RNs; (vi) o hint do previsto não dizia "só contas ativas".
- **Opções:** para os opcionais, (a) manter `=== null` e exigir a chave sempre no JSON; (b) aceitar `null` e
  omitido (`== null`/`!= null`), mantendo os fallbacks; (c) remover a validação do shape. Para datas/tetos,
  (a) confiar na API; (b) validar `hoje`/mês/`item.data` com `dataApiValida` (domínio, sem `Date`) e impor
  10/1.000; (c) só formatar com fallback.
- **Escolha:** (b) nos dois. Campos opcionais usam `== null`/`!= null` no validador e em `filtrosDaProxima`,
  mantendo "Conta não informada"/"Sem categoria" e sem filtro vazio; datas passam por `dataApiValida` e lista
  acima de 10 (contrato) ou 1.000 (teto defensivo) é rejeitada; `formatarData` devolve `—` para inválido. O
  link usa `aria-label` = `Ver na lista: {descrição}`, com o texto visível "Ver na lista" no início (WCAG
  2.5.3). O copy do previsto ganhou "só contas ativas".
- **Motivo:** (a) rejeitaria uma resposta JSON legítima (Jackson pode omitir nulos) e derrubaria a tela por
  diferença de serialização; (c) tiraria a defesa A4 contra resposta truncada. Validar o calendário na borda
  impede que `2026-11-31`, bidi ou controle virem data na tela; os tetos limitam o custo de uma resposta
  corrompida (10 é o contrato; 1.000 é folga sobre o volume real). O label in name é requisito de
  acessibilidade e o teste novo fixa a relação. **Dívidas conscientes para a F1-T10 (baixas):** foco após
  erro/retry (o elemento focado sai do DOM e o foco cai no `body`) e `[queryParams]` chamando método (objeto
  novo a cada CD) — a correção exige decisão de alvo de foco/memoização e revisão de performance junto do p95,
  sem impacto de segurança/dado/contrato.
- **Evidência:** **434 Karma** (419 + 15 líquidos), `bash scripts/verify-premium.sh` full verde e backend
  **559 H2** inalterado; nenhum teste existente enfraquecido.

## F1-T09-web (2026-12-01) — lançamento rápido

### D263 — Forma: atalho `Alt+N` + `?novo=1` reusando o formulário existente
- **Contexto:** o roadmap pede "lançamento rápido (≤ 15 s; botão '+' no app, atalho no web)" e a coluna de API é
  "—". A tela `/financas/lancamentos` já tem o formulário completo da F1-T03. Opções: (a) atalho + `?novo=1` na
  tela, com foco e defaults; (b) diálogo compacto aberto pela sub-navegação/atalho; (c) botão flutuante.
- **Escolha:** (a). O rápido **é** o formulário existente preparado: sem modal, sem segundo formulário, sem botão
  flutuante, sem rota, serviço, endpoint ou mudança no shell/seletor/bottom nav. `Alt+N` e `?novo=1` preparam;
  transferência/ajuste continuam no formulário completo (D265).
- **Motivo:** é a opção que menos muda o existente e a que menos risco de regressão cria: reusa validação, foco de
  erro, idempotência, 401/W4 e o `ngSubmit` (Enter) já provados. Um modal exigiria duplicar formulário, validação,
  chave, foco/trap e tratamento de 401 — mais código e mais chance de divergir do contrato. O roadmap fala em
  "atalho no web", não em modal/quarto botão.

### D264 — Defaults, memória e pago/pendente
- **Contexto:** o rápido precisa reduzir campos sem inventar dado. A tela usa `dataHojeApi`, despesa por padrão e
  checkbox "Já foi pago" desmarcado; conta/categoria são escolhidas a cada envio.
- **Opções:** (a) rápido pendente (`pago=false`), data de hoje do dispositivo, conta/categoria da última criação
  simples bem-sucedida (só ativas/compatíveis), fallback para a única conta ativa, sem autoescolher categoria;
  (b) marcar "pago hoje" por padrão; (c) escolher a categoria "Outros" automaticamente.
- **Escolha:** (a). O padrão é **pendente**, igual ao checkbox desmarcado da tela: o rápido não move o saldo
  realizado sem a pessoa confirmar o pagamento. A data é a mesma `dataHojeApi` do formulário (sem segunda fonte);
  a conta/categoria lembradas ficam **só em campos do componente**, atualizadas apenas no sucesso de uma criação
  simples, e são descartadas se a conta/categoria estiver arquivada ou a categoria for de outra natureza
  (RN-070/RN-071). Sem memória válida, a conta cai para a única ativa (quando existe) e a categoria fica vazia.
- **Motivo:** (b) presumiria pagamento e alteraria o saldo realizado sem confirmação; (c) adivinharia categoria e
  pioraria a qualidade dos relatórios. A memória na tela (não em storage) atende ao W4 e torna o segundo lançamento
  do dia mais rápido; recarregar a página perde os padrões e a lista do servidor continua sendo a fonte da verdade.
  Alinhar a data ao `hoje` do fuso do espaço fica com a F1-T10/owner (o formulário completo tem o mesmo
  comportamento hoje).

### D265 — Escopo do rápido: só receita/despesa, com saída para o formulário completo
- **Contexto:** "sem transferência/ajuste no rápido (ficam na tela completa)". O seletor de tipo da tela oferece
  os quatro tipos.
- **Opções:** (a) enquanto o rápido está ativo, o seletor oferece só Receita/Despesa e um botão "Usar formulário
  completo" restaura os quatro; (b) deixar os quatro tipos sempre; (c) criar um formulário separado só com dois
  tipos.
- **Escolha:** (a). `entradaRapida` restringe `tiposDisponiveis` a `TIPOS_LANCAMENTO`; "Usar formulário completo"
  desliga o rápido, restaura transferência/ajuste e leva o foco ao seletor, sem perder o que foi digitado. Um
  salvamento ou um reset também saem do rápido.
- **Motivo:** cumpre o escopo sem duplicar formulário; (b) não cumpriria o "sem transferência/ajuste no rápido";
  (c) recairia no custo/risco do modal. A saída explícita evita prender a pessoa no modo rápido.

### D266 — Atalho, link e acessibilidade
- **Contexto:** o atalho não pode capturar a digitação normal — no macOS `Option+N` é tecla morta para "ã" — e
  precisa ser descoberto e testável.
- **Opções:** (a) `Alt+N` na tecla física `N`, ignorando campos editáveis e outros modificadores, com dica e
  `?novo=1`; (b) atalho de uma letra (`n`); (c) só um botão na tela.
- **Escolha:** (a). O handler é registrado no `ngOnInit`/removido no `ngOnDestroy` (listener explícito), exige
  `altKey` e ausência de `ctrl`/`meta`/`shift`, usa `event.code === "KeyN"` (independente do layout), ignora
  `input`/`textarea`/`select`/`contenteditable`, a **edição** e o **rascunho de transferência/ajuste** no formulário,
  operação em voo e o diálogo de histórico aberto — e só consome o evento quando prepara o rápido (D269).
  `?novo=1` lê o snapshot antes da canonicalização dos filtros (a chave `novo` é
  removida pela normalização da F1-T06) e o preparo é aplicado depois da primeira carga (contas/categorias), só se o
  formulário ainda estiver pristine. A dica fica em `role="status"` (texto) com o botão "Usar formulário completo"
  fora da região viva; o texto da página anuncia o atalho e há um botão "Lançamento rápido" no cabeçalho. Fora de
  edição e sem rascunho de transferência/ajuste, o atalho substitui o rascunho do formulário de criação simples como
  um "novo"; como só dispara fora de campos editáveis, a substituição é uma ação explícita (o `?novo=1` também é).
- **Motivo:** (b) colidiria com a navegação por letras de leitores de tela e com a digitação; (c) não atenderia ao
  "atalho no web" e seria menos eficiente. Ignorar campos editáveis preserva "ã" e "õ" no macOS; a tecla física
  funciona em ABNT2/US. O listener explícito com remoção documenta o ciclo de vida e é o caminho que o teste
  exercita. O diálogo de histórico continua com `@HostListener`; os dois listeners coexistem.

### D267 — Idempotência, 401/W4 e erros reusados
- **Contexto:** o rápido é uma criação normal e não pode ganhar um segundo caminho de escrita.
- **Escolha:** reusa `LancamentoFinanceiroService.criar` + `chaveDoEnvio` (mesma `Idempotency-Key` na retentativa
  do mesmo payload, nova após sucesso/alteração), validação local/borda, foco do primeiro inválido,
  `traduzirErroApi`, 409/404/422/429 e o 401 da tela. O 401 limpa formulário, chave **e a memória de
  conta/categoria** e desliga o rápido; nada vai para `localStorage`/`sessionStorage`. O corpo continua sem
  `moeda`, `versao`, `espacoId` ou usuário, e nenhum valor financeiro entra na URL (`novo=1` é o único parâmetro).
- **Motivo:** RN-100/W4/ADR-0003/ADR-0007 já provados na tela; repetir a lógica criaria divergência. A memória é
  dado financeiro derivado (ids de conta/categoria) e não sobrevive à sessão/401.

### D268 — Evidência: 10 testes novos, gate full e pendências
- **Contexto:** a parte toca só o cliente Angular sobre um contrato já entregue; `--postgres` não se aplica e a
  meta de 15 s não deve ser "medida" em teste de unidade nem por telemetria nova.
- **Escolha/registro:** **10 testes novos** no describe `lançamento rápido (F1-T09-web)` — link `?novo=1` + URL
  canonicalizada, `novo` diferente de 1, atalho com defaults/foco/dica, atalho ignorado em campo
  editável/modificador/edição/histórico, memória + fallback + arquivada, restrição de tipos + saída, validação/foco
  e envio com os padrões, idempotência na retentativa, 401/W4 e pós-salvamento sem regressão —, **444 Karma**
  (434 + 10) e `bash scripts/verify-premium.sh` **full verde** (backend **559 H2** inalterado + `package` +
  `tsc`/build + 444 Karma). Nenhum teste existente enfraquecido. Pendências: `-mobile` (botão "+" na aba de
  Finanças); atalho global de Finanças via `app-financas-nav` (F1-T10/owner); data do servidor no rápido
  (F1-T10/owner); flag continua `false` até a `F1-T07-mobile` (D231/D241).
- **Motivo:** cobre a abertura, os defaults, a memória, o escopo, o Enter/validação, a idempotência, o W4 e a não
  regressão sem inventar cronômetro. A meta ≤ 15 s é verificável pelo fluxo documentado (atalho + 2 campos +
  Enter), não por medição artificial.

### D269 — Rodada 1: categoria por natureza, rascunho preservado, evento e `?novo=1`
- **Contexto:** o `reviewer` apontou (médios) que a categoria de **receita** lembrada nunca era aplicada — o handler
  de `tipo` só limpava a de despesa — e que o atalho descartava rascunho de transferência/ajuste, embora
  spec/RF-090.1/CA-web-4/PROGRESS/ROADMAP/D266 digam "ignorado durante transferência/ajuste". O `security-auditor`
  apontou (baixos) `preventDefault` antes dos guards e o `?novo=1` aplicado por cima do que a pessoa digitou durante
  carga/erro+retry. Opções para o rascunho: (a) manter o descarte e ajustar a documentação; (b) preservar o rascunho
  e alinhar a documentação ao texto já aprovado.
- **Escolha:**
  - **(a) Categoria por natureza:** em `aplicarCategoriaDoTipo`, depois de limpar a categoria incompatível, o rápido
    (sem edição) aplica a lembrada **da nova natureza** quando o campo ficou vazio; o formulário completo continua
    sem reaplicar padrão.
  - **(b) Rascunho preservado:** `iniciarLancamentoRapido` recusa quando `ehTransferencia`/`ehAjuste` (além de
    edição/operação/histórico) e devolve `boolean`; o atalho só chama `preventDefault` quando ele prepara o rápido.
    O botão "Lançamento rápido" em `page-actions` é o mesmo caminho e fica desabilitado quando a ação seria recusada.
  - **(c) `?novo=1` sem apagar rascunho:** o preparo pendente é aplicado só com o formulário pristine/fora de edição;
    se já houve digitação, é descartado sem reset e sem foco; também é limpo no `concluirSalvamento`. O parâmetro é
    lido só no `ngOnInit` — navegar para a mesma rota não reaplica, e o botão cobre a descoberta.
- **Motivo:** preservar o rascunho é a opção que **menos muda o que existe** e a que cumpre o texto já aprovado
  (RF-090.1/CA-web-4 "ignorado na edição e em rascunho de transferência/ajuste"); manter o descarte exigiria reescrever
  requisito, CA, spec e roadmap aprovados, contra a regra do modo autônomo. Aplicar a categoria da nova natureza é o
  que a RF-090.5 e o cenário do Carlos já prometem, sem inventar categoria nem mudar o formulário completo.
  `preventDefault` condicional e o `?novo=1` sem reset fecham os dois achados baixos sem nova superfície: o evento
  deixa de ser bloqueado quando o rápido não age, e nenhum rascunho é descartado por um parâmetro de UI.

### D270 — Rodada 1: evidência (6 testes novos, 450 Karma, gate full)
- **Contexto:** a rodada de correções precisa provar cada achado sem enfraquecer teste e sem tocar backend.
- **Escolha/registro:** **6 testes novos** no describe `lançamento rápido (F1-T09-web)` — troca de natureza
  reaplicando a categoria de cada uma; memória de categoria de outra natureza não aplicada; rascunho de
  transferência/ajuste preservado com o evento **não** consumido; botão "Lançamento rápido" (clique/estado);
  `?novo=1` descartado sobre rascunho depois de carga com erro; chave mantida no 5xx e renovada depois do 401 —,
  o teste do atalho ampliado (`Meta`/`Shift`/repique/`defaultPrevented` e alvos `select`/`textarea`/`contenteditable`)
  e o cenário do atalho que fixava o descarte do rascunho **reescrito** para o comportamento correto (rascunho de
  criação simples substituído; o de transferência/ajuste tem teste próprio). **450 Karma** (444 + 6) e
  `bash scripts/verify-premium.sh` **full verde** (backend **559 H2** inalterado + `package` + `tsc`/build +
  450 Karma). O W4 do `THREAT-MODEL.md` ganhou a evidência da F1-T09.
- **Motivo:** cada achado tem um teste nomeado (comportamento, não implementação), a contagem cresce só pelo que foi
  adicionado e nenhum teste existente perdeu asserção — o único alterado passou a provar o comportamento aprovado.

## F1-T10-api (2026-12-01) — E2E do MVP, isolamento geral e checklist de release 4.0

### D271 — Escopo: esta parte entrega testes e checklist; `-web`/`-mobile` ficam nas próprias partes
- **Contexto:** a F1-T10 é a última da Fase 1 e tem três colunas (API ●, Web ●, Mobile ●). O repositório mobile é
  outro (`organiza-ai`) e os testes de tela/build do web não cabem numa parte `-api`.
- **Opções:** (a) fazer só o backend (E2E HTTP, isolamento geral e checklist) e deixar `-web`/`-mobile` para as
  próprias partes; (b) tentar antecipar tudo no web/API; (c) marcar a tarefa como concluída sem as outras partes.
- **Escolha:** (a). A spec `F1-T10-e2e-e-release.md` delimita a parte: E2E do MVP por HTTP no H2, isolamento geral,
  cenário PG sob RLS e o checklist; a F1-T10 fica 🟨 até `-web`/`-mobile`.
- **Motivo:** é o escopo que o roadmap e o repositório permitem; (b) tocaria telas/builds sem aparelho/navegador e
  duplicaria as partes; (c) falsearia o status. A parte `-api` é a que fecha os contratos e o roteiro de release.

### D272 — Forma dos testes: HTTP real no H2 + aplicação secundária no PG, sem dependência nova
- **Contexto:** as suítes existentes provam cada rota isoladamente; falta um fluxo único. O gate roda H2 rápido e
  `PostgresIntegrationTests` por filtro; o projeto não usa MockMvc nos testes financeiros e não quer dependência nova.
- **Opções:** (a) classes novas com `@SpringBootTest(RANDOM_PORT)` + `HttpClient` (como
  `ResumoFinanceiroApiTests`/`PremiumApiTests`) e um `@Test` no `PostgresIntegrationTests` que inicia a aplicação
  secundária com `organiza_ai_app`; (b) MockMvc; (c) teste de navegador/Selenium.
- **Escolha:** (a). `FinanceiroE2EApiTests` e `FinanceiroIsolamentoApiTests` usam `HttpClient`, `@Sql` do espelho H2
  da V008 e `RelogioAjustavel` fixo (2026-11-29T12:00Z). No PG, o `fluxoE2EIsolamentoSobRlsNoPostgreSQL` reusa o
  padrão da F0-T06 (`SpringApplicationBuilder` + aplicação secundária como `organiza_ai_app`), valida `current_user`
  e prova a RLS com `emTransacao`; as datas do cenário ficam em **2020** (pagamentos) e **2999** (pendência), então
  saldos/resumo são iguais em qualquer data e a aplicação secundária não precisa de um relógio de teste próprio.
  Nenhuma biblioteca, driver ou helper novo.
- **Motivo:** o caminho HTTP real cobre filtros, CORS, Problem Details, rate limit e serialização, que MockMvc não
  exercita por inteiro; (c) exigiria infraestrutura/dependência e não roda no gate atual. O relógio fixo no H2 remove
  a dependência da data da máquina (RN-080); no PG, as datas de 2020/2999 fazem o mesmo sem tocar no contexto
  secundário, e a RLS com o role restrito é a única prova real de isolamento.

### D273 — Isolamento: 404 idêntico ao inexistente, sem vazar valores, com estado/trilha intactos
- **Contexto:** cada tarefa já tinha um teste de isolamento para o próprio recurso; falta a varredura de todas as
  rotas por um segundo espaço e o critério objetivo de "indistinguível".
- **Opções:** comparar (a) `status` + `code` + `message` com o 404 de um id inexistente da mesma rota; (b) só o
  status; (c) o corpo inteiro (impossível: `instance` carrega o path pedido).
- **Escolha:** (a). O teste compara status/code/message com o inexistente, procura nomes/descrições/valores de A no
  corpo e confere o estado (nome, versão, `pagoEm`, pernas da transferência, ajuste) e a trilha de A/B depois. Cobre
  conta (`GET/PUT/DELETE`, arquivar/desarquivar), categoria raiz/filha (idem), lançamento (`GET/PUT/DELETE`), perna
  de transferência, histórico, lote (item isolado e **misto**, atômico), grupo de transferência (`PUT/DELETE`) e
  ajuste (`PUT/DELETE`), além de listas, consulta, saldos e resumo.
- **Achados de comportamento (não bugs):** (i) `/saldos` sem `data` devolve o **previsto de hoje** (RN-011 ancora no
  hoje), não o do fim do mês — o E2E passou a pedir `data=2026-11-30` onde o número é o do fechamento; (ii)
  `consulta?contaId=`/`categoriaId=` de outro espaço responde **404** (o filtro resolve o registro no espaço), e não
  200 vazio — é mais forte para não enumerar e foi fixado no teste. Nenhum código de produção mudou.
- **Motivo:** é o critério verificável e o que o cliente vê; comparar só o status deixaria passar mensagem que revela
  existência. O 404 do filtro é o contrato da F1-T06 (conta/categoria inexistente no espaço) e foi mantido.

### D274 — Checklist de release 4.0 como documento verificável (bloqueador × dívida)
- **Contexto:** o release junta versão, migrations, RLS/roles, flag, LGPD, CI e dívidas, mas não havia um roteiro
  único; a ordem da janela está espalhada entre `DEPLOY-VM-POSTGRESQL.md`, `database/migrations/README.md` e o
  `THREAT-MODEL.md`.
- **Opções:** (a) criar `CHECKLIST-RELEASE-4.0.md` com itens `[ ]` + comando/evidência, separando bloqueadores de
  dívidas aceitas e com dono/gatilho; (b) só apontar para os documentos existentes; (c) um checklist só técnico de
  banco.
- **Escolha:** (a), em 11 seções: versão/3.3.1; banco/migrations (role/`GRANT` antes, V006–V013 na ordem, V007 depois
  do backend, `ddl-auto=validate`, backup); RLS/`FORCE`/roles; flag (`false`, só ligar após F1-T07-mobile e o app
  novo — D231/D241); segurança/LGPD (DD-03, R16/F3-T07, privacidade/termos, tokens/CSP, R5/R13/R15/R17/R21/R3/R6);
  CI (`--release` e `--postgres` obrigatório); dívidas/decisões P1–P11 com dono e gatilho; web; mobile; R14/gaps do
  threat model; assinaturas.
- **Motivo:** um item sem evidência não pode ser marcado, e a separação deixa claro o que **bloqueia** (versão, banco,
  RLS, flag, LGPD, CI) e o que é dívida consciente. (b) mantém a informação dispersa e não rastreável; (c) deixaria
  flag/LGPD/CI fora do roteiro.

### D275 — R14/pinning e gaps do threat model mobile: revisão registrada, ação no `organiza-ai`
- **Contexto:** R14 foi ratificado pelo dono em 2026-11-29 como aceito até o 4.0, com revisão obrigatória na F1-T10;
  a assinatura mobile deixou gaps (401 em chamadas diretas, backup do token, caches locais/LGPD, guarda de build,
  falha ao limpar sessão) e o upgrade do Expo (P0 do 3.4). Esta parte é no `organiza-ai-web` e não pode alterar o app.
- **Opções:** (a) manter o aceite e cobrar as ações no checklist com dono/data no repositório `organiza-ai`; (b)
  implementar pinning aqui (impossível, outro repositório); (c) declarar R14 mitigado sem prova.
- **Escolha:** (a). R14 continua **aceito até o 4.0**, com a decisão final (manter sem pinning × implementar com
  backup pin/rotação e teste de renovação) no **build 4.0 do app**; o checklist §10 lista ATS/HTTPS, token/backup,
  caches, escrita online, deep link, tela sensível/notificação, guarda de build e a revisão humana antes do 4.0, com
  evidência no `THREAT-MODEL-MOBILE.md`. O `THREAT-MODEL.md` (R14 e §8) aponta para o checklist.
- **Motivo:** o pinning é decisão de operação/plataforma do app e mexer nele sem teste de rotação derrubaria o app na
  renovação do Let's Encrypt; (c) violaria a regra de "Mitigado só com prova". Manter o dono no repositório certo e o
  gatilho explícito é o que o modo autônomo permite sem quebrar a hierarquia.

### D276 — Decisões do dono abertas (P1–P11): opções/recomendação, sem implementação
- **Contexto:** a F1-T10 recebeu decisões de produto que não devem ser tomadas pelo agente (rota legada, teto
  `2^53-1`, entrada do módulo, p95/índice/`REPEATABLE READ`, N+1 do lote, R21, rate limit por instância, CSP,
  Expo/P0 3.4, rota individual, ids/cursor do histórico).
- **Opções:** (a) implementar as que parecem óbvias; (b) registrar opções, recomendação, dono e gatilho no checklist
  (§7) e aqui, sem tocar código; (c) ignorar e deixar fora do release.
- **Escolha:** (b). P1 rota legada só sai depois da última parte `-mobile`; P2 recomenda validar o teto na borda em
  4.0.x sem trocar o JSON numérico; P3 mantém `/financas` em contas (o resumo já é o 1º item do nav); P4 mede p95 em
  staging antes do flag; P5 consolida o lote se a medição pedir; P6 `log_format` sem query; P7 mantém 60/min por
  instância no 4.0; P8 CSP versionada antes do flag; P9 upgrade do Expo no build 4.0 do app; P10 mantém a recusa do
  ajuste/transferência na rota individual; P11 aceita o cursor/ids até a F4.
- **Motivo:** (a) contrariaria ADR/regra de negócio/spec aprovada e o critério de escalonamento; (c) esconderia
  decisão que o release precisa. O checklist e esta decisão dão ao dono o contexto para decidir com evidência.

### D277 — Evidência, gate e pendências
- **Contexto:** a parte não muda contrato nem schema; o valor está em cobrir o fluxo e o isolamento e em deixar o
  release verificável.
- **Escolha/registro:** **3 testes H2 novos** (1 E2E + 2 de isolamento) e **1 teste PG** novo. `--backend`/full:
  **562 H2** (559 + 3), 0 falhas/erros/skips; `--postgres` compila e roda no job `web-postgres` (46 testes), mas no
  ambiente local o Testcontainers fica **ignorado** (Ryuk/Colima) — condição de merge no CI. Nenhum teste existente
  alterado ou enfraquecido; nenhum arquivo de Tarefas/Admin/frontend/tarefas de produção.
- **Pendências:** `F1-T10-web` (E2E de tela/build) e `F1-T10-mobile` (app/aparelho) nas próprias partes; `--postgres`
  no CI com relatório `skipped="0"`; decisões P1–P15; R14/ATS/token/caches/guarda de build/revisão humana do threat
  model mobile com dono `organiza-ai`; flag continua `false` até a F1-T07-mobile e o app novo (D231/D241).
- **Motivo:** a contagem cresce só pelo que foi adicionado e o release fica com uma lista explícita do que falta,
  sem apresentar dívida como concluída.

### D278 — Contagem H2: **562** é o número real; a contagem estática de `@Test` não serve de proxy
- **Contexto:** a revisão da F1-T10-api levantou dúvida entre **562** (evidência do executor) e **560** (contagem
  estática de `@Test`). Era preciso decidir o número antes de publicar spec/PROGRESS/roadmap.
- **Opções:** (a) manter 562 com a linha do Maven como evidência e explicar a diferença; (b) baixar para 560 por
  precaução; (c) trocar a evidência por "contagem por classe".
- **Escolha:** (a). `cd backend && ./mvnw test -Dspring.profiles.active=local` imprime
  `Tests run: 608, Failures: 0, Errors: 0, Skipped: 46`; descontados os **46** do `PostgresIntegrationTests`
  (`skipped` por Ryuk/Colima), **562 executaram no H2**, 0 falhas. Os 3 testes novos seguem sendo 1 E2E + 2 de
  isolamento (562 = 559 + 3).
- **Motivo:** a linha do Maven é a evidência autoritativa; a contagem estática de `@Test` não é um proxy
  confiável (há anotações na mesma linha do método e execuções herdadas da base abstrata, que a soma por arquivo
  não reproduz). (b) reduziria um número provado por precaução sem base; (c) perderia a série histórica que o
  roadmap usa desde a F1-T01.

### D279 — Rodada 1: 404 indistinguível mais rigoroso, referências no corpo, trilha por operação e valores ímpares
- **Contexto:** `reviewer` (APROVADO COM RESSALVAS) e `security-auditor` (SEM ACHADO BLOQUEANTE/ALTO) apontaram
  fragilidades de evidência: 404 comparado só por status em algumas rotas, valores de A fora da lista de vazamento,
  `PUT` de transferência com payload que seria inválido no próprio espaço, `> 0` na trilha, ausência de valores
  ímpares e itens de operação/segurança do checklist sem dono.
- **Opções:** (a) corrigir tudo nos testes/docs, sem tocar em contrato/schema/gate/CI; (b) abrir tarefa nova para o
  que exige CI (supply chain, branch protection); (c) declarar as ressalvas como dívida.
- **Escolha:** (a) + (b) para o que é CI. `mesmo404` passa a exigir `code` **`NAO_ENCONTRADO`** e a comparar
  status/`code`/`message` com o id inexistente, checando nomes **e valores** (`100000`/`7000`/`1000`/`500`) nos
  campos do Problem Details; as rotas cujo sucesso não é provado em outro teste (`PUT` de
  categoria/lançamento/transferência/ajuste) ganham uma chamada do dono com **200** antes do par de 404; o `PUT` da
  transferência usa `contaB1 → contaB2` e o mesmo corpo é criado com 201 no espaço de B; criações com ids de A no
  corpo (`categoriaPaiId`, `contaId`, `categoriaId`, `contaOrigemId`/`contaDestinoId`) respondem 404 e **não criam
  nada em B**; a **mesma `Idempotency-Key`** cria 201 em A e em B; o E2E ganha o bloco de **centavos ímpares**
  (`123457`) e a trilha passa a ser conferida por `entidade`/`operacao` (CRIAR/ALTERAR/EXCLUIR, 2 pernas); no PG o
  404 alheio é comparado por `code`/`message` e o e-mail vira `@postgres.invalid`; o login não leva o token para a
  mensagem de falha; o checklist ganha **P12–P15** (R17/R18/R10/W10), o item §6.6 de supply chain, o print da branch
  protection e a nota de que o `--postgres` valida o **estado final**, não a janela; o threat model corrige a
  contagem (23 `@Test`/46 no gate) e lista os testes novos; o Javadoc da rota legada passa a refletir a P1.
- **Motivo:** cada item vira uma asserção verificável sem mudar contrato, schema, dependência ou CI; o que exige
  CI/credencial (supply chain, branch protection, relatório `skipped="0"`) fica como item com dono e gatilho, que é o
  limite do modo autônomo. Nenhum teste existente foi enfraquecido: só ganharam asserções.

### D280 — E2E de tela: Karma integrado (rotas/componentes reais + `HttpTestingController`) **e** roteiro manual
- **Contexto:** a `-web` precisa de E2E de tela sem dependência nova (nada de Playwright/Cypress). O Jasmine/Karma
  existente roda componentes isolados; nenhum teste percorria o fluxo inteiro pelas rotas reais.
- **Opções:** (a) spec Karma integrada com `RouterTestingHarness`, rotas lazy reais e `HttpTestingController`; (b)
  roteiro manual no navegador/leitor de tela; (c) ambos.
- **Escolha:** (c). A spec integrada (`financas-mvp.e2e.spec.ts`, 8 cenários) prova navegação, contrato HTTP
  (corpo/`Idempotency-Key`), estados, teclado, W4, 401 e valores na tela; o roteiro (`E2E-WEB.md`, W1–W22) cobre o que
  só o navegador prova (renderização, foco visível, leitor de tela, 401 real com o interceptor, CORS/headers,
  `Storage` do DevTools).
- **Motivo:** (a) sozinho daria uma falsa sensação de E2E de navegador; (b) sozinho não entra no gate e não protege
  contra regressão. O custo foi razoável (sem dependência, ~8 testes) e a §13.2 lista explicitamente o que **não** foi
  automatizado.

### D281 — Dívidas da F1-T08 fechadas: foco no resumo e `[queryParams]` estável
- **Contexto:** a spec F1-T08 §13.5 deixou como dívida baixa o foco após erro/retry (o botão/card saía do DOM e o foco
  caía no `body`) e o `[queryParams]` recriando objetos a cada detecção de mudanças. A F1-T10 é a dona registrada.
- **Opções:** (a) manter como dívida; (b) corrigir com `ViewChild`/`tabindex="-1"` e materialização dos filtros; (c)
  esperar uma revisão de performance/UX futura.
- **Escolha:** (b). O `h1` e os títulos de erro/carregando são focáveis; o foco segue erro → carregando (retry) →
  título (sucesso) e também volta ao título numa atualização; os filtros são calculados uma vez na resposta válida em
  mapas/objeto estável (com objeto vazio congelado no 401). Testes de regressão no `resumo.component.spec.ts`.
- **Motivo:** cabe na parte, não muda contrato/API/storage, corrige WCAG 2.4.3 e evita trabalho de rede
  desnecessário no dashboard; adiar exigiria manter a dívida aberta sem motivo.

### D282 — Data do lançamento rápido no fuso do espaço: **não** nesta parte
- **Contexto:** o rápido usa `dataHojeApi` (relógio do dispositivo), como o formulário completo da F1-T03; o "hoje" do
  espaço (RN-080) vem do servidor em saldos/resumo, mas não há um endpoint/`Clock` exposto para preencher o formulário.
- **Opções:** (a) manter `dataHojeApi`; (b) criar endpoint/campo novo ou injetar `Clock`; (c) tentar deduzir do
  `GET /saldos` com uma chamada extra na abertura do rápido.
- **Escolha:** (a) nesta parte; (b) fica com API/produto na F4 ou na primeira reclamação. (c) foi descartada por somar
  uma leitura e acoplar a tela de lançamentos a `saldos` para um default, sem decisão de contrato.
- **Motivo:** (b) muda contrato/backend e é decisão de produto já registrada na F1-T09; (c) aumenta a complexidade e o
  número de requisições sem ganho garantido. A dívida está no checklist §8.11 e no PROGRESS.

### D283 — Checklist §8: evidência agora × execução manual, sem implementar P1–P15
- **Contexto:** a §8 era um resumo de três linhas; o release precisa de itens verificáveis e a parte `-web` não pode
  implementar as decisões do dono (rota legada, entrada do módulo, CSP, rate limit etc.).
- **Opções:** (a) deixar a §8 como estava; (b) reescrever em itens com evidência e separar o que é manual;
  (c) já implementar as decisões que parecem óbvias.
- **Escolha:** (b). 8.1–8.12; marca-se com `[x]` só o que tem evidência nesta entrega (E2E, rotas/flag, `?novo=1`,
  teclado/ARIA/foco, build, dívidas da F1-T08) e deixa-se aberto o que depende de ensaio/leitor de tela/assinatura;
  8.11 lista as dívidas com dono/gatilho (data do rápido, P3, atalho global, `financas-placeholder`, R21, CSP/token,
  `normalizeServer`).
- **Motivo:** (a) não dá ao operador um roteiro verificável; (c) violaria o critério de escalonamento e a RF-100.9.
  O modo autônomo pode documentar, não decidir produto/segurança.

### D284 — Evidência da `-web`
- **Contexto:** fechar a parte com números reais e sem tocar em backend/banco.
- **Registro:** `npm test -- --watch=false --browsers=ChromeHeadless` → **461 SUCCESS** (450 + 11: 8 E2E + 3 do
  resumo); focados `financas-mvp.e2e.spec.ts` 8/8 e `resumo.component.spec.ts` 35/35; `bash
  scripts/verify-premium.sh` full verde (`OK: gate Web/Admin concluído (full)`), com `tsc`, build e `package`;
  nenhum arquivo de backend/banco, então `--postgres` não se aplica e a contagem H2 segue a da `-api` (562).
  Nenhuma dependência nova e nenhum teste existente enfraquecido.
- **Motivo:** a contagem cresce só pelo que foi adicionado e o release fica com a evidência separada do que é
  manual/do dono.

### D285 — Rodada 1 da revisão/auditoria da `-web`: previsto com data, foco de Contas e wiring real das rotas
- **Contexto:** o `reviewer` (APROVADO COM RESSALVAS: 2 médios + baixos) e o `security-auditor` (SEM ACHADO
  BLOQUEANTE/ALTO/MÉDIO: 6 baixos de evidência/doc) mostraram que o roteiro manual e o E2E provavam menos do que
  diziam: a tabela do previsto só fechava com `data=30/11`; o W4 exigia um foco que a tela de Contas não tem; o W5
  contradizia a RN-015 e o §4 (arquivar muda o total, o cartão fica arquivado até o W15 e excluir a Corrente quebra
  o W7); `toContain("Pendente")` e "Corrente"/"Poupança" eram satisfeitos pelos `<option>` dos filtros; o trap de
  `Tab` não é do cenário 4; o 8.11 estava `[ ]` sendo item de registro; o regex do `Idempotency-Key` era frouxo; o
  §13.8 apontava para um `.auto/revisao.md` inexistente; e o E2E montava a própria árvore de rotas, sem provar
  `app.routes.ts`.
- **Opções:** (a) corrigir só os textos; (b) corrigir os textos **e** as asserções vacuosas, com a spec de wiring e
  o spy de storage antes da navegação; (c) registrar tudo como dívida.
- **Escolha:** (b), sem tocar em backend, contrato, schema, dependência, gate ou CI.
  - **Previsto (`E2E-WEB.md` §4):** a tabela passa a dizer **`data=30/11`** (como no W13 e no card "Previsto no fim
    do mês" do resumo) e mostra os valores de hoje entre parênteses — Corrente `R$ 2.995,00`, total ativas
    `R$ 3.495,00`, com arquivadas `R$ 3.510,00` — com a fórmula (`307500 − 8000`) e a nota de que os dois recortes
    vêm do servidor (RN-011), para o operador não abrir bug falso de contrato.
  - **Foco de Contas (W4):** deixa de exigir foco no `body` e vira dívida registrada no §8.11 (dono web/UX, gatilho
    8.8); o resumo segue como o único com foco corrigido (D281).
  - **W5:** arquivar o Cartão **muda** o total padrão (RN-015) e ele permanece arquivado até o W15; a exclusão
    `204` usa uma conta **nova e descartável** ("Carteira") e a Corrente não é excluída antes do W7/§4.
  - **E2E:** `toContain("Pendente")` passa a ser conferido **dentro** de `li.lancamento-item.transferencia`, com o
    par devolvido **pendente** (`pagoEm: null`) no cenário 5; "Corrente → Poupança" e o valor neutro são conferidos
    na mesma linha (os `<option>` não contam).
  - **Wiring:** `financas.routes.spec.ts` ganha **1 teste** que importa `app.routes.ts` e exige `loadChildren` +
    `canActivate: [financasGuard]` na entrada `financas` (sem `bootstrapApplication`/navegação).
  - **Storage:** o spy de `Storage.prototype.setItem` é instalado **antes** do `RouterTestingHarness`/navegação nos
    cenários 3, 7 e 8 (com `calls.reset()` depois do seed da sessão), então a carga inicial entra na prova de W4.
  - **Doc/segurança:** §1/§7 do roteiro e 8.2 dizem que o build de produção roda **no ensaio** (mesma origem
    `/api`), nunca contra a API de produção, e que o W19 é inspeção de configuração/somente leitura; 8.5 lista
    `/financas/contas`, `/financas/resumo`, `/financas/lancamentos` e `/financas/categorias` e cita
    `financas.guard.spec.ts`/`modulos.service.spec.ts`; `§3.6`→`§6`, budget `§8.3`→`§8.9` e `P8/§6.5`→§6.5 do
    `THREAT-MODEL.md`; `localStorage.usuario` (nome/e-mail) é PII vinculada a R1/P8; 8.11 vira item de registro
    `[x]` e o trap de `Tab` cita `lancamentos.component.spec.ts`; o regex do `Idempotency-Key` vira UUID canônico
    com alternância explícita de 32 hex; a §13.8 registra os dois vereditos.
- **Motivo:** nenhuma asserção existente foi enfraquecida — as vacuosas foram trocadas por asserções no elemento
  certo e o resto ganhou 1 teste; o que a tela não faz virou dívida com dono/gatilho em vez de exigência falsa.
  **462 Karma** (461 + 1) e gate full verde; nenhum arquivo de backend/banco/dependência/CI e a flag segue `false`.

## F1 — paridade PostgreSQL (2026-12-01) — investigação das 4 falhas do gate `--postgres`

### D286 — Ajuste NEGATIVO pago: o `PUT` de substituição completa precisa receber `pagoEm`
- **Contexto:** `ajustesPersistemComDirecaoIdempotenciaEIsolamentoNoPostgreSQL` esperava realizado `98000` e recebeu
  `100000`. O `POST` criava o ajuste pago, mas o `PUT` do cenário enviava só direção/descrição/valor/data/conta/
  `versao`; o DTO de atualização documenta substituição completa (RF-014/RC-06 da F1-T03) e `pagoEm` nulo **volta
  para pendente**. O serviço faz exatamente isso (`AjusteSaldoService.aplicar` → `CamposLancamento.dataOpcional`), e o
  H2 prova o contrato em `AjustesSaldoApiTests` ("pagoEm nulo volta para pendente"). Um ajuste pendente entra no
  previsto (RN-011), não no realizado (RN-010).
- **Opções:** (a) mudar a produção para preservar `pagoEm` quando omitido; (b) completar o corpo do `PUT` no teste
  com `pagoEm`; (c) trocar a asserção para o previsto.
- **Escolha:** (b). O cenário diz "ajuste NEGATIVO **pago**" e o contrato de substituição completa é intencional.
- **Motivo:** (a) mudaria a semântica de `PUT` de todos os lançamentos/ajustes e contradiria a spec/RC-06; (c)
  esvaziaria a prova do realizado. Nenhuma linha de produção foi alterada; o teste passou a exercitar o contrato
  real.

### D287 — E2E sob RLS: a âncora do saldo inicial é a RN-014, não a data da máquina
- **Contexto:** `fluxoE2EIsolamentoSobRlsNoPostgreSQL` esperava `130500` e recebeu `100000` (só o saldo inicial).
  As contas de A nasceram com `dataSaldoInicial=2026-01-01`, mas todos os lançamentos do cenário são de **2020**
  (receita 05/01, transferência 10/01, ajuste 20/01) e a poupança recebe a perna de 2020. A RN-014 determina que
  lançamento com `data`/`pagoEm` anterior ao saldo inicial **não entra** em nenhum saldo; os lançamentos de B já
  usavam `dataSaldoInicial=2020-01-01` e por isso B passava.
- **Opções:** (a) remover a âncora `data >= dataSaldoInicial` da consulta; (b) mudar as contas de A para
  `2020-01-01`; (c) mudar as datas dos lançamentos para 2026.
- **Escolha:** (b), com comentário no teste apontando a RN-014.
- **Motivo:** (a) quebraria a RN-014, o CA4 da F1-T05 e a comparação com `CalculadoraSaldo`; (c) reintroduziria a
  dependência da data da máquina que o cenário PG quer evitar. O comportamento de produção está correto e coberto
  pelo H2 (`FinanceiroE2EApiTests` usa datas posteriores à âncora).

### D288 — Categoria com filhas e lançamentos: a RC-05 vem antes da RC-07
- **Contexto:** `lancamentosFinanceirosPersistemComAuditoriaECascadeNoPostgreSQL` esperava
  `CATEGORIA_COM_LANCAMENTOS` e recebeu `CATEGORIA_COM_SUBCATEGORIAS`. O teste escolhia a primeira raiz `DESPESA`
  semeada (`Moradia`, com 5 filhas) e criava o lançamento nela. O serviço confere subcategorias antes de lançamentos
  porque a RC-05 proíbe exclusão em cascata silenciosa; a spec F1-T02 fixa `CATEGORIA_COM_SUBCATEGORIAS` para raiz
  com qualquer filha (ativa ou arquivada). O H2 usa categoria criada na hora, sem filhas, por isso passa. O cenário
  agora cria a categoria sem filhas **e** reafirma a RC-05 e o `RESTRICT` da FK autorreferente da V010 por SQL
  direto, para a paridade PG não perder essa guarda.
- **Opções:** (a) inverter a ordem das checagens na produção; (b) criar no teste uma categoria própria sem filhas;
  (c) escolher a raiz `Outros`, que não tem filhas.
- **Escolha:** (b). O cenário quer provar o bloqueio por **lançamento**; uma categoria recém-criada isola a regra.
- **Motivo:** (a) mudaria a mensagem de um caso que continua bloqueado e contrariaria a RC-05; (c) dependeria da
  posição da raiz no catálogo semeado. Nenhuma linha de produção foi alterada.

### D289 — Posse transferida na exclusão de conta: um espaço por dono (`uk_espacos_dono_usuario`)
- **Contexto:** `exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito` quebrava com `duplicate key
  uk_espacos_dono_usuario` ao transferir a posse do espaço de A para B. As fixtures criam B já como dono do próprio
  espaço (`espacos.dono_usuario_id UNIQUE`, V006: "um usuário tem um espaço pessoal"), então a segunda posse é
  impossível por schema. As fixtures também criam C, sem espaço, que é o caso válido para "outro DONO".
- **Opções:** (a) remover a constraint única; (b) usar C como novo dono no cenário; (c) apagar o espaço de B antes.
- **Escolha:** (b), com comentário no teste. O cenário continua provando o que a A1/LGPD quer: o espaço sobrevive,
  a autoria vira `NULL` pela FK e o espaço de B não é tocado.
- **Motivo:** (a) é mudança de schema/ADR e quebraria a regra de um espaço pessoal por usuário; (c) destruiria o
  isolamento do cenário. **Risco registrado para a F4:** `ExclusaoContaFinancas` escolhe o `DONO` mais antigo; se
  esse DONO já tiver espaço próprio, o `UPDATE` violará a mesma constraint. Compartilhamento de espaço precisa de
  decisão de produto/ADR (posse compartilhada ou mais de um espaço por dono) antes da F4-T01. Não é alcançável na
  F1 porque não há convite/compartilhamento exposto.

### D290 — Evidência: flag de Finanças no perfil `postgres-it` e gate PostgreSQL executado
- **Contexto:** os testes PG de Finanças ficavam 404 porque a flag `app.modulos.financas.habilitado` estava
  desligada no perfil. A mudança local do dono (`backend/src/test/resources/application-postgres-it.properties`,
  `app.modulos.financas.habilitado=true`) foi incluída no commit; é perfil de teste, não produção.
- **Registro:** `DOCKER_HOST=unix://$HOME/.colima/default/docker.sock TESTCONTAINERS_RYUK_DISABLED=true bash
  scripts/verify-premium.sh --postgres` (máquina local; no CI o job `web-postgres` usa o Docker do runner) →
  `Tests run: 46, Failures: 0, Errors: 0, Skipped: 0`, `PostgreSQL 17 validado em container isolado`;
  `bash scripts/verify-premium.sh --backend` → **562 H2**, 0 falhas/erros/ignorados. Nenhum teste foi
  enfraquecido: só dados/expectativas dos quatro cenários mudaram, e a produção não foi tocada.
- **Motivo:** com a flag ligada o gate PG passou a executar o contrato financeiro inteiro e revelou as quatro
  inconsistências de dados dos testes; a execução local fecha a evidência que estava pendente por ambiente e o CI
  (`web-postgres`) continua sendo a condição de merge.

## F1-T11-api (2026-12-02) — teto `2^53-1` nos valores em centavos

### D291 — Escopo: só a parte `-api`
- **Contexto:** o roadmap marca `F1-T11` com **API ●** e `—` em Web/Mobile; a decisão do dono (DD-05) manda
  recusar na API. A regra é uma sub-tarefa por repositório, mas aqui não há partes nos clientes.
- **Opções:** (a) só a API; (b) adiantar validação/tela no Angular; (c) mandar tarefa para o app.
- **Escolha:** (a). O roadmap vai a ✅ com a nota "somente API"; Web/Mobile não têm sub-tarefa.
- **Motivo:** é o alcance da decisão (DD-05) — o valor aceito continua representável e os clientes não precisam
  mudar (o web já exibe `—` para valor não seguro; o app valida a resposta). Criar parte `-web` artificial ampliaria
  o escopo sem contrato novo.

### D292 — Teto seguro como padrão de `@CentavosInteiros` (com `minimo` simétrico)
- **Contexto:** `@CentavosInteiros` aceitava todo `long` por padrão (`maximo = Long.MAX_VALUE`) e não tinha piso;
  só o saldo inicial de conta usa o padrão (lançamento, transferência e ajuste já passam `maximo` de R$ 100 bi e
  `positivo = true`).
- **Opções:** (a) declarar `minimo`/`maximo` explícitos só nos DTOs de conta; (b) tornar o teto seguro o padrão
  da anotação, mantendo os tetos de negócio menores explícitos; (c) validar só no serviço.
- **Escolha:** (b). `LimiteCentavos.TETO_SEGURO = 9_007_199_254_740_991` (2^53-1); `minimo()` com padrão
  `-TETO_SEGURO` e `maximo()` com padrão `TETO_SEGURO`. Os campos de lançamento/transferência/ajuste continuam com
  `maximo = LimiteValorLancamento.TETO_CENTAVOS` e `positivo = true` (comportamento idêntico: 10^13 < 2^53-1).
- **Motivo:** a DD-05 é regra **da API** ("todo valor/saldo inicial"), não de um campo; o padrão protege campo
  futuro de esquecer o teto. (a) funcionaria hoje, mas repetiria o vazamento no próximo campo monetário; (c)
  perderia o 400 por campo na borda, que a decisão do dono exige explicitamente.

### D293 — 400 `DADOS_INVALIDOS` no campo, sem status/código novo
- **Contexto:** ADR-0007 (Problem Details com `message`/`code`/`errors`); a F1-T01 já responde 400
  `DADOS_INVALIDOS` para centavos decimais/strings no campo `saldoInicialCentavos`, e o serviço responde 400
  `VALOR_INVALIDO` com `errors[]` (D25).
- **Escolha:** a borda mantém **400 `DADOS_INVALIDOS`** e o serviço **400 `VALOR_INVALIDO`**, com
  `errors[].campo = "saldoInicialCentavos"` e a mesma mensagem de faixa. Nenhum código, título ou status existente
  muda; não há código novo.
- **Motivo:** um código novo (`VALOR_ACIMA_DO_TETO`) não ajudaria o cliente (o campo e a mensagem já dizem o que
  corrigir) e ampliaria o contrato sem necessidade. A mensagem foi trocada para explicar a faixa —
  "Saldo inicial em centavos inteiros, entre -R$ 90.071.992.547.409,91 e R$ 90.071.992.547.409,91." — em vez de
  dizer apenas "sem casas decimais" para um inteiro grande; o texto dos demais campos não muda.

### D294 — Defesa em profundidade no serviço com a mesma mensagem
- **Contexto:** `ContaFinanceiraService.centavos` já refazia a validação de inteiro para chamadas internas
  (D18/D25); sem a regra ali, uma importação futura poderia gravar valor que a borda recusa.
- **Escolha:** o helper recusa `< -TETO_SEGURO` e `> TETO_SEGURO` com `ValorInvalidoException` +
  `ErroCampo("saldoInicialCentavos", ...)`, usando a mesma mensagem da borda. O teste HTTP atravessa o serviço;
  a constante é a única fonte do número.
- **Motivo:** mantém o contrato único do módulo (§4 da spec) e evita duas mensagens/limites divergentes.

### D295 — Sem backfill ou migration; dado legado continua legível
- **Contexto:** uma conta gravada acima do teto só existe em ambiente de desenvolvimento (a 4.0 não foi
  publicada); a leitura de saldo já foi endurecida na F1-T05 (dado do banco que estoura = 500 genérico, D161/D165).
- **Opções:** (a) migration que corta/limpa contas acima do teto; (b) nenhuma migration e a próxima edição da
  conta exige valor na faixa; (c) bloquear a leitura dessas contas.
- **Escolha:** (b). Nenhuma migration: a coluna `BIGINT` já comporta o teto e migrations não são aplicadas pelo
  agente. O dado legado continua lido como hoje (conta parada devolve o número; com movimento que estoura, 500
  genérico) e a edição passa a ser a oportunidade de corrigir.
- **Motivo:** (a) destruiria dado sem necessidade e exigiria migration de módulo em tarefa de validação; (c)
  mudaria leitura/contrato sem decisão. O `SaldosFinanceirosApiTests` passou a semear o valor por SQL justamente
  para provar que esse estado **não é mais criável pela API**, mas continua tratado na leitura.

### D296 — Expectativas de `Long.MAX_VALUE` mudaram pela regra do dono; nenhum teste enfraquecido
- **Contexto:** `ContasFinanceirasApiTests.saldoLongMaxMinPreservados` afirmava que `Long.MAX_VALUE`/`MIN_VALUE`
  eram aceitos (contrato da F1-T01), e `SaldosFinanceirosApiTests` criava a conta no limite **pela API** para o
  cenário de estouro na leitura.
- **Opções:** (a) apagar os dois cenários; (b) inverter o primeiro (400) e semear o segundo por SQL; (c) manter
  as expectativas antigas e só adicionar o teto em outro campo.
- **Escolha:** (b). O primeiro virou `saldoAcimaDoTetoSeguroEh400` (limites aceitos, 4 recusados com campo e
  mensagem, `PUT` sem efeito e sem incrementar `versao`) e o serviço ganhou `servicoRecusaSaldoForaDoTetoSeguro`
  (chamada direta, `VALOR_INVALIDO` com o campo e nada gravado); o segundo mantém exatamente o cenário de estouro,
  com o valor gravado por `jdbc.update` (dado legado — o único jeito de existir depois da DD-05). O teste de
  propriedades ganhou 1.000 casos e a fronteira dos dois sentidos.
- **Motivo:** (a) perderia a cobertura dos limites e do 500 legado; (c) deixaria a suíte afirmando o contrário da
  decisão do dono e falharia no gate. A mudança é **de contrato**, não de rigor: nenhum caso foi removido e a
  cobertura de borda aumentou.

### D297 — Teste de propriedades se aplica: a regra é de representação, não de cálculo
- **Contexto:** a salvaguarda do modo autônomo exige teste baseado em propriedades em cálculo financeiro. A
  F1-T11 não soma/divide/parcela nada (o cálculo é F1-T05/F2-T04), mas a **fronteira** `[-2^53+1, 2^53-1]` é uma
  regra de representação com infinitos casos.
- **Escolha:** estender `LancamentoValorPropriedadesTests` com 1.000 `long` (fixos nos extremos; metade aleatória
  livre e metade aleatória dentro do teto) provando "aceita **se e somente se** está na faixa", o JSON idêntico de
  volta e o caminho do campo no erro; teste próprio para o limite inclusivo e para `teto ± 1`/`Long.MIN/MAX`.
  `DinheiroTests` (3.000 casos) continua sendo a prova do cálculo financeiro no mesmo gate.
- **Motivo:** a propriedade é a forma natural de provar um intervalo e pega regressão de off-by-one (`<` × `<=`,
  sinal do piso) que um teste de exemplo não pega; não inventa fórmula nem muda o domínio.

### D298 — Documentação e evidência: sem número inventado
- **Escolha:** spec `docs/specs/F1-T11-teto-centavos.md` (contrato, CAs, §12 com a entrega); roadmap com a nota
  de entrega; `REGRAS-DE-NEGOCIO.md` (RN-001 ganha a frase do teto de representação); `CHECKLIST-RELEASE-4.0.md`
  P2 marcada como decidida (DD-05)/implementada; `THREAT-MODEL.md` T5 cita a recusa de valor não representável;
  `docs/PROGRESS.md` com a entrega e o gate real. **Sem migration, dependência, CI ou mudança de cliente.**
- **Motivo:** a decisão do dono precisa de rastreabilidade e a evidência só afirma o que o gate executou;
  `--postgres` continua condição de merge no CI (backend) e foi tentado localmente, com o resultado registrado.

## Pendências registradas para a F1-T11-api

- **Agregados de saída (`> 2^53-1`):** a DD-05 limita a **entrada**. Uma soma de várias contas no teto pode, em
  tese, passar do inteiro seguro e o cliente exibir `—` (a leitura já falha em 500 se o `long` estourar). Volume
  irreal no espaço pessoal; revisar na **F3-T03 (exportação)** ou na primeira conta acima de ~R$ 90 trilhões.
- **Exclusão de conta/blocos de saldo legados:** não há backfill (D295). Ambientes de desenvolvimento com conta
  acima do teto só corrigem pela edição (que passa a exigir a faixa) ou por SQL manual do dono.
- **Clientes:** nenhuma mudança necessária; se o produto quiser mensagem amigável para 400 por teto, o web/app já
  exibem `errors[].mensagem` (não implementado nesta tarefa porque não há parte `-web`/`-mobile`).
- **`--postgres` no CI:** a regra é de tipo `BIGINT`/validação Java e não muda schema; a paridade continua provada
  pelo job `web-postgres` (condição de merge da fase), não por este diff.

## Correções da revisão/auditoria da F1-T11-api (rodada 1)

> Nenhum achado bloqueante/alto. Rodada curta: documentação honesta, mensagem padrão e cobertura; a regra não foi
> reimplementada.

### D299 — Exemplo de Problem Details com o `type`/`detail` canônicos (M1)
- **Contexto:** o exemplo da spec usava `"type": "about:blank"` e `detail`/`message` = "Dados inválidos"; a API
  devolve `type = https://organizaai.evox.net.br/erros/<code>` e, na validação, `detail`/`message` =
  "Confira os campos informados." (`ProblemasApi`/`ErrosApi`, spec F0-T02 §8.2).
- **Escolha:** exemplo corrigido para os valores reais, mantendo `status`, `code` e `errors[saldoInicialCentavos]`.
- **Motivo:** contrato documentado não pode divergir do corpo real; o cliente/QA usaria o exemplo como verdade.

### D300 — T5 qualifica o alcance do teto (B1)
- **Contexto:** o threat model dizia que o cliente "nunca recebe número não representável"; a DD-05 limita a
  **entrada**. Agregados de saída (`/saldos`, `/resumo`) e dado legado acima do teto continuam como pendência
  registrada (F3-T03), com o cliente exibindo `—`.
- **Escolha:** a célula de T5 passou a dizer "valores **de entrada**" e a citar a pendência dos agregados/dado
  legado, incluindo o teste novo de idempotência na lista de evidências.
- **Motivo:** evidência não pode afirmar mais do que o teste/código cobre; a mitigação é de entrada, não de saída.

### D301 — Notas de revogação nas specs antigas (B2)
- **Contexto:** a F1-T01 (CA-limite) afirma que `Long.MAX_VALUE`/`MIN_VALUE` são preservados em
  `saldoInicialCentavos`, e a F1-T03 diz que "contas mantêm o padrão `long`" ao introduzir `maximo()`.
- **Escolha:** nota curta de revogação em cada spec, apontando F1-T11/DD-05 e preservando o histórico (o texto
  original fica; o que mudou é registrado ao lado). O resto do CA da F1-T01 (negativo/zero) continua válido.
- **Motivo:** specs antigas são histórico aprovado; reescrevê-las perderia a rastreabilidade. A nota evita que um
  leitor futuro implemente o contrato revogado.

### D302 — Mensagem padrão de `@CentavosInteiros` com a faixa segura (B3)
- **Contexto:** um DTO futuro sem `message` receberia "Informe o valor em centavos inteiros (sem casas decimais)"
  para um inteiro apenas fora do teto — mensagem enganosa. O texto da faixa já existia em `MENSAGEM_SALDO_INICIAL`.
- **Opções:** (a) deixar o texto genérico; (b) pôr a faixa na mensagem padrão, derivada de `LimiteCentavos`;
  (c) criar uma constraint nova.
- **Escolha:** (b). `LimiteCentavos.FAIXA_EM_REAIS` é o único ponto do texto; `MENSAGEM_PADRAO` ("Informe o valor em
  centavos inteiros, entre …") é o `default` de `message()` e `MENSAGEM_SALDO_INICIAL` deriva da mesma faixa. Teste
  novo (`mensagemPadraoTrazFaixaSegura`) prova que um record sem `message` recebe a faixa e não a frase de decimal.
- **Motivo:** (a) mantém a armadilha para o próximo campo; (c) duplicaria validação por um problema de texto. Os
  DTOs que já declaram `message` (lançamento/transferência/ajuste) não mudam.

### D303 — `CA-postgres` honesto na spec (B4)
- **Contexto:** o CA-postgres estava `[x]`/"executado no CI", mas o Docker não está disponível neste ambiente; o job
  `web-postgres` é condição de merge da fase.
- **Escolha:** o CA fica **desmarcado**, com o texto "coberto pelo job `web-postgres` na condição de merge; não
  executado localmente", coerente com o §12/`PROGRESS.md`.
- **Motivo:** evidência só pode afirmar execução que aconteceu; a regra não muda schema, então não há exigência
  própria de `--postgres` para este diff.

### D304 — Cobertura da rodada: os dois lados do serviço, JSON inteiro, idempotência e remoção da tautologia (B5/I1/A4)
- **Contexto:** o teste do serviço só exercia `teto + 1`; o HTTP não provava o tipo JSON; o teste de propriedades
  comparava `no.longValue()` com o valor que gerou o nó (tautológico); a chave de idempotência não era observada
  depois de um 400.
- **Escolha:**
  - serviço: laço com `teto + 1`, `-teto - 1`, `Long.MAX_VALUE` e `Long.MIN_VALUE`, todos `VALOR_INVALIDO` com o
    campo e a mesma mensagem, sem gravar conta;
  - HTTP: nos limites aceitos, `saldoInicialCentavos.isIntegralNumber()` (continua número, não string);
  - propriedades: removida a comparação tautológica; no lugar, um teste da mensagem padrão (D302);
  - idempotência: `chaveIdempotenciaNaoEhConsumidaPeloSaldoInvalido` prova `count(*)=0` para a chave após o 400,
    que a conta não foi criada e que a **mesma** chave com corpo válido responde 201 e grava a chave.
- **Motivo:** fecha os buracos de cobertura sem mudar a regra; nenhum teste existente foi enfraquecido e a suíte
  passou de 564 para **566 H2**.

### D305 — Modelo de dados e Javadoc do setter (A5/I2)
- **Contexto:** o `MODELO-DE-DADOS.md` ainda dizia que `saldo_inicial_centavos` aceita "inteiro dentro de `long`";
  o setter da entidade não avisava que a validação vive no serviço.
- **Escolha:** a linha de borda passou a citar `[-(2^53-1), 2^53-1]`/`LimiteCentavos.TETO_SEGURO` (DD-05/F1-T11);
  o Javadoc de `ContaFinanceira.setSaldoInicialCentavos` registra que o único caminho de escrita é o serviço (o
  setter direto não valida). **Sem mudança de comportamento.**
- **Motivo:** o modelo é a fonte de dados para novos serviços/importações; um comentário correto evita repetir o
  furo antigo.

## F1-T12-api (2026-12-02) — carga de 10 mil lançamentos por SQL e medição de p95 (P4/DD-06)

### D306 — Escopo: só a parte `-api` (scripts + teste + docs), sem otimização e sem clientes
- **Contexto:** o roadmap marca `F1-T12` com **API ●** e `—` em Web/Mobile; a decisão do dono (DD-06) manda
  **medir** no ensaio e só otimizar se o p95 passar de 300 ms. A execução no ensaio é do dono.
- **Opções:** (a) entregar os scripts e o teste PG; (b) adiantar índice de busca/consulta única "por garantia";
  (c) rodar a carga/medição no ambiente do agente.
- **Escolha:** (a). Nenhum arquivo de produção do backend, nenhuma migration, nenhum cliente e nenhum índice.
- **Motivo:** (b) contraria a DD-06 (otimização só com medição) e muda schema/consulta sem evidência; (c) exige
  credenciais/banco do ensaio, que o agente não tem e não deve acessar.

### D307 — Carga por SQL em transação única, com marcador `CARGA4.0` e conta/categorias próprias
- **Contexto:** a API tem rate limit de 60 escritas/min (DD-02); criar 10 mil lançamentos por HTTP levaria horas.
  A carga precisa exercitar as consultas reais (lista, busca, saldos, resumo) sem se misturar com dado do dono.
- **Opções:** (a) 10 mil `POST` na API; (b) `INSERT` único por SQL com `generate_series` e um marcador na
  `descricao`; (c) `COPY` de um CSV gerado.
- **Escolha:** (b): `INSERT … SELECT` de 10 mil linhas numa transação, com conta `CARGA4.0 Conta` (saldo inicial 0,
  `data_saldo_inicial` 01/01/2000 para a RN-014), 6 categorias raiz `CARGA4.0 *` (4 despesa/2 receita), 80%
  despesa/20% receita, 80% pagas, valores de R$ 1,00 a R$ 500,99 em centavos, datas nos últimos dois anos e o
  marcador `CARGA4.0 ` como prefixo de toda `descricao`. `COPY` exigiria arquivo intermediário e não traz
  vantagem nesse volume.
- **Motivo:** (b) é uma instrução (rápida), determinística, revisável e escopada pelo marcador; (a) é inviável pelo
  rate limit; (c) acrescenta um artefato para transportar e um passo a mais para errar.

### D308 — Contexto de RLS explícito + guarda de dono (falha fechada)
- **Contexto:** as tabelas financeiras têm `FORCE ROW LEVEL SECURITY` e as políticas dependem de
  `app.usuario_id`/`app.espaco_id` na transação (ADR-0006). Sem contexto, `INSERT` falha com 42501 e `SELECT` não
  devolve linha.
- **Escolha:** o script faz `SET LOCAL app.usuario_id`/`app.espaco_id` (o mesmo que `ContextoEspacoRls`) e o
  `DO` inicial exige `espaco_id`/`usuario_id` positivos, `quantidade` em 1..20000, espaço existente e
  `dono_usuario_id = usuario_id`. A recusa é a mesma para "não existe" e "não é seu" (`Espaco % inexistente ou nao
  pertencente ao usuario %`). O teste executa como `organiza_ai_app` (sem `BYPASSRLS`).
- **Motivo:** o role da aplicação no ensaio faz da RLS a autoridade; a guarda de dono protege também quem rodar
  como administrador (superusuário ignora RLS) e evita semear espaço alheio por id trocado.

### D309 — Carga não idempotente por design; a limpeza é um script separado
- **Contexto:** semear 10 mil linhas duas vezes dobraria o volume e falsearia a medição (20 mil); um
  `ON CONFLICT`/upsert não faz sentido para linhas de volume.
- **Escolha:** a segunda execução **aborta** com "Ja existe carga no espaco %; rode scripts/carga-financas-limpar.sql
  antes de semear de novo." e não grava nenhuma linha (a guarda roda antes do primeiro `INSERT`). A limpeza é um
  arquivo próprio (`carga-financas-limpar.sql`), não um `modo` no mesmo arquivo.
- **Motivo:** um fixture de medição precisa ser explícito e repetível; recusar é melhor que duplicar em silêncio, e
  um script de limpeza separado não pode ser disparado por engano no mesmo comando.

### D310 — Limpeza escopada pelo marcador e pelo espaço, na ordem lançamentos → categorias → conta
- **Contexto:** `lancamentos` têm FKs `RESTRICT` para conta/categoria e a trilha/auditoria é `append-only`; a
  limpeza não pode apagar dado real nem o de outro espaço.
- **Escolha:** `DELETE` de `lancamentos` com `espaco_id` + `descricao LIKE 'CARGA4.0 %'`; `DELETE` das categorias
  `CARGA4.0 %` raízes com `NOT EXISTS` de lançamento; `DELETE` da conta `CARGA4.0 Conta` com `NOT EXISTS` de
  lançamento; tudo na transação com o contexto de RLS e a guarda de dono. A saída conta removidos e confere 0.
- **Motivo:** o marcador é a única coisa que a carga cria; a ordem respeita as FKs e o `NOT EXISTS` é a segunda
  barreira para nunca apagar uma conta/categoria que voltou a ter lançamento. Rodar de novo remove 0 e não falha.

### D311 — Medição sequencial, com aquecimento, p95 por posto mais próximo
- **Contexto:** o RNF-02 é latência de **resposta** com volume; rodar em paralelo mediria contenção e não a
  resposta que o usuário espera. O primeiro acesso de cada rota paga conexão/JIT e não representa a leitura.
- **Escolha:** um login e, por rota, `aquecimento` (padrão 3) requisições descartadas + `repeticoes` (padrão 30)
  medidas do início ao fim do corpo (`performance.now()`); p50/p95/p99 por posto mais próximo
  (`ceil(p·n) − 1`), mínimo, máximo, média e bytes. Relatório JSON opcional com os mesmos números. Limiar padrão
  300 ms, configurável; `exit 1` quando qualquer rota passa.
- **Motivo:** reproduz a leitura real do cliente (uma requisição por vez), e o posto mais próximo é o critério
  simples e auditável do p95 (sem interpolação inventada).

### D312 — Recusas de segurança do script: produção, HTTP remoto, caminho/credenciais, PII
- **Contexto:** a medição pode ser copiada/executada sem atenção; um alvo errado (produção) ou log com token
  seria pior que não medir.
- **Escolha:** `validarAlvo` recusa `organizaai.evox.net.br` e subdomínios, recusa `http://` fora de
  `localhost`/`127.0.0.1`/`::1`, recusa URL com caminho/query/fragmento e com credenciais embutidas; o login não
  imprime e-mail/senha/token; erro só cita o **caminho** da rota; o relatório não guarda token/e-mail/corpo (modo
  `0600`). `FINANCAS_TEXTO` é limitado a 100 e o padrão é o marcador sintético `CARGA4.0` (R21).
- **Motivo:** nenhum dado pessoal ou segredo precisa sair para medir latência; a recusa é explícita e testada no
  `--autoteste`, e a medição nunca escreve (GETs não entram no rate limit).

### D313 — Rotas medidas: as seis leituras principais do 4.0; a rota legada fica fora
- **Contexto:** a rota `GET /api/financas/lancamentos` (array, teto 1.000) está `Deprecation: true` e será
  removida depois da publicação dos clientes (P1/DD-04); medir a rota que sai distorceria o critério do P4.
- **Escolha:** `contas`, `categorias`, `consulta` (1ª página, `limite=50`), `consulta?texto=CARGA4.0` (pior caso
  da busca textual, R19), `saldos` (com `FINANCAS_DATA` opcional, RN-080) e `resumo` (R22). A rota legada fica
  documentada como fora.
- **Motivo:** são as rotas que o web/app 4.0 usam e onde R19/R22 se materializam; incluir uma rota fadada a sair
  poderia bloquear a flag por um caminho que não existirá.

### D314 — Teste no PostgreSQL exercita o mesmo arquivo SQL; `--autoteste` cobre a lógica offline
- **Contexto:** `--postgres` não roda no ambiente do agente (Docker/Colima fora), então o cenário novo precisa ser
  simples e determinístico para não quebrar o job `web-postgres`. Rodar `psql` dentro do container seria mais
  fiel ao comando, mas adiciona dependência do cliente/imagem ao teste.
- **Escolha:** `PostgresIntegrationTests.cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` lê o **mesmo** arquivo de
  `scripts/`, substitui somente `:'parametro'` por literais (o que o `psql -v` faz), exige que não haja
  meta-comando `psql`, executa a string no protocolo **simples** do driver (uma conexão `organiza_ai_app`) e
  prova carga, recusa da repetição, dono errado, limpeza, isolamento por espaço e o consumo por `/consulta`,
  `/saldos` e `/resumo`. O `medir-p95-financas.mjs` tem `--autoteste` offline (percentis, veredito, datas,
  validação de alvo e rotas). **O `--autoteste` não foi executado nesta sessão:** `node` não está nas permissões
  de shell do agente autônomo; as mesmas funções puras (percentil, resumo, data e `validarAlvo`) foram conferidas no
  runtime JavaScript do agente, sem rede — o script em si (login/rotas) só o dono/no ensaio executa. O comando está
  no runbook e não depende de credencial.
- **Motivo:** o arquivo SQL é a parte arriscada (RLS, constraints, corte por marcador) e agora é testado no banco
  real do CI; a lógica de medição é pequena, pura e tem autoteste executável pelo dono/CI de front-end.

### D315 — Evidência honesta: `--postgres` aborta por ambiente (CI é a condição de merge) e a medição no ensaio é do dono
- **Escolha:** rodar `--backend` e o gate full; registrar que o `--postgres` **abortou em `skipped="0"`** porque
  `Docker/Colima` não está disponível nesta sessão (os **47** testes PG ficaram ignorados; `Tests run: 47,
  Skipped: 47`) e que o script `verify-premium.sh` falha nesse caso de propósito — o cenário novo roda no job
  `web-postgres` do CI, **condição de merge**, e **ainda não rodou em ambiente algum** (será a primeira execução);
  registrar que a carga e a medição **não foram executadas** (DD-06: o dono roda no ensaio) e atualizar o
  checklist §7/P4, o roadmap, o `PROGRESS.md`, o threat model (R19/R22) e o runbook `CARGA-E-P95.md`.
- **Motivo:** a evidência de desempenho só existe com número medido no ensaio; inventar p95 ou marcar P4 como
  cumprido sem execução contrariaria o `DEFINITION-OF-DONE.md` e a própria DD-06. Dizer "47 ignorados" sem dizer
  que o gate **aborta** daria a impressão de gate verde, o que não é o caso.

## Correções da revisão da F1-T12-api (rodada 1)

> Um bloqueante (RN-071 na carga) e itens de honestidade/robustez; nenhum teste existente foi enfraquecido.

### D316 — [BLOQUEANTE] Distribuição da carga respeita a RN-071 (20% receita nas categorias de receita)
- **Contexto:** o `tipo` era `RECEITA` só em `n % 10 = 0`, mas a categoria de `n % 10 = 1` é `CARGA4.0 Reembolso`
  (**RECEITA**) — 1.000 linhas ficavam `DESPESA` em categoria de receita. Contrariava a RN-071, a proporção
  documentada (80/20) e faria o cenário PG falhar no CI (ele asserta `c.natureza = tipo`), derrubando o
  `web-postgres` (condição de merge).
- **Opções:** (a) manter o `tipo` e trocar a categoria de `n % 10 = 1` para uma de despesa; (b) tornar `n % 10 IN
  (0, 1)` receita e manter as categorias `Salario`/`Reembolso`; (c) remover a asserção de natureza.
- **Escolha:** (b). As duas categorias de receita continuam no conjunto (dão volume a `despesasPorCategoria` e aos
  filtros) e a proporção documentada passa a ser verdadeira; o teste ganhou as contagens exatas **2.000 receitas /
  8.000 despesas** (antes só havia a de 2.000 pendentes, que não pegava a troca de categoria). (c) seria
  enfraquecer o teste.
- **Motivo:** a natureza da categoria faz parte do contrato do dado (RN-071) e o desequilíbrio enviesaria o resumo
  e o saldo.

### D317 — Evidência do `--postgres`: o gate aborta em `skipped="0"` (não é "47 ignorados")
- **Contexto:** `scripts/verify-premium.sh` falha quando o relatório PG não tem `skipped="0"`; dizer só "executou
  47 ignorados" sugeria gate verde.
- **Escolha:** PROGRESS, spec (§6/§12) e D315 passam a dizer que o `--postgres` **abortou em `skipped="0"`** por
  Docker/Colima indisponível (`Tests run: 47, Skipped: 47`, contagem corrigida de 46 para 47) e que o job
  `web-postgres` do CI é a condição de merge. Spec e runbook registram que **o cenário PG ainda não rodou em
  ambiente algum** — a primeira execução será no CI.
- **Motivo:** evidência honesta; "gate verde" no `--postgres` nunca foi o caso.

### D318 — Script de medição: veredito por rota, host com ponto final e `chmod` do relatório
- **Contexto:** a coluna por rota diria `OK` com `p95` nulo (amostra vazia), a comparação de produção não cobria
  `organizaai.evox.net.br.` (ponto final) e o `mode: 0o600` do `writeFileSync` só vale na criação do arquivo.
- **Escolha:** `vereditoDaRota(p95, limiar)` devolve `ACIMA` quando `p95` é nulo (a coluna usa a função);
  `validarAlvo` normaliza o host removendo o ponto final antes das comparações (produção e local); após gravar, o
  relatório recebe `chmodSync(caminho, 0o600)`. O `--autoteste` ganhou 3 casos (p95 nulo, limiar exato e produção
  com ponto final) e passa a **29 asserções** (runbook atualizado).
- **Motivo:** nenhuma rota pode aparecer como aprovada sem amostra; o ponto final é o mesmo host e não pode burlar
  a recusa; o relatório precisa ficar `0600` também quando o arquivo já existia.

### D319 — Cenário PG: dono errado antes da limpeza, busca pelo conjunto e prova do 42501
- **Contexto:** o caso de dono errado rodava depois da limpeza (com 0 linhas, virava no-op), a asserção de
  `itens[0]` dependia da data da máquina e a spec afirmava o 42501 sem prova.
- **Escolha:** o bloco de dono errado passou para **antes** da limpeza e compara com as **10.000** linhas ainda
  presentes ("nada foi gravado nem removido"); a busca é asserida sobre **as 50 descrições** (todas com o marcador),
  sem depender da ordem/data; um `INSERT` direto como `organiza_ai_app` **sem `set_config`** espera `SQLState`
  **42501** e confirma que a linha recusada não existe (prova da §4). Nenhum teste anterior foi removido.
- **Motivo:** os três itens eram cobertura fraca ou afirmação sem evidência; o custo é só mais asserções no mesmo
  cenário.

### D320 — Atualização dos números e das pendências da entrega
- **Escolha:** spec (§6/§10/§12), runbook, PROGRESS, roadmap/checklist e threat model mantêm a mesma estrutura;
  CA1/CA2 ganham as proporções exatas e o "não grava nem remove"; a tabela de testes da §10 ganhou o caso do 42501.
  A medição no ensaio e o `--autoteste` (Node) continuam **pendentes** e registrados. **Gate da rodada:** `bash
  scripts/verify-premium.sh --backend` verde na árvore corrigida (H2 inalterado; o cenário PG compila e a primeira
  execução é no CI).
- **Motivo:** o documento precisa descrever o que o teste prova de fato; nada de número inventado.

## Rodada final de segurança da F1-T12-api (2026-12-02)

> `security-auditor`: **SEM ACHADO BLOQUEANTE/ALTO**; itens S1–S11 aplicados aqui (o alto de correção já foi
> fechado em `60c2862`). Nenhum teste enfraquecido; sem dependência nova e sem tocar produção.

### D321 — [S1] Guarda de ambiente em SQL puro nos scripts destrutivos
- **Contexto:** carga e limpeza só conferiam o dono do espaço; apontar o comando para a produção (ou para outro
  banco) executaria o DML sem barreira. O cenário PG executa o **mesmo arquivo** por JDBC, então a guarda não pode
  depender de meta-comando do `psql` nem de uma checagem externa.
- **Opções:** (a) validar o banco por `current_database()`/host (frágil e específico de ambiente); (b) exigir
  `current_setting('carga.ambiente', true) = 'ENSAIO'` (GUC definido pelo operador); (c) só documentar.
- **Escolha:** (b). Os dois scripts têm a checagem **como primeira instrução do `DO`**, antes de qualquer
  escrita/remoção, com `RAISE EXCEPTION 'Ambiente nao autorizado: …'`. O comando documentado usa
  `psql -c "SET carga.ambiente = 'ENSAIO'"` antes do `-f`; o teste PG faz o mesmo na conexão (`SET` antes do
  script) e tem os **negativos** (carga sem a variável não cria linha/conta; limpeza sem ela mantém as 10.000).
- **Motivo:** (a) inventa heurística de ambiente e quebra em nomes/hosts diferentes; (c) não impede nada. A GUC é
  explícita, barata e testável; **limite residual S11:** quem tem a credencial do role ainda pode definir a
  variável e mirar o banco errado — é trava de operação, não de segurança (o controle real é o acesso ao banco de
  ensaio). Registrado no runbook §3 e na spec §4.

### D322 — [S5] Marcador comparado com `starts_with`, não `LIKE`
- **Contexto:** `LIKE 'CARGA4.0 %'` trata o `.` como curinga de um caractere; o marcador é literal.
- **Escolha:** `starts_with(descricao, 'CARGA4.0 ')` (lançamentos) e `starts_with(nome, 'CARGA4.0')` (categorias)
  nos dois arquivos, no resumo e nas consultas do cenário PG (PostgreSQL 17). Nenhum `LIKE 'CARGA4.0…'` restante.
- **Motivo:** elimina o curinga sem `ESCAPE`/regex na consulta e mantém o marcador reservado documentado.

### D323 — [S10] Limpeza preserva raiz `CARGA4.0` que tenha filha
- **Contexto:** a FK do pai é `RESTRICT`; se uma raiz da carga tivesse subcategoria, o `DELETE` abortaria a
  limpeza inteira (mesmo com os lançamentos já removidos na transação).
- **Escolha:** `NOT EXISTS` de filha no `DELETE` das categorias (além do `NOT EXISTS` de lançamento). A raiz e a
  filha permanecem e o restante da carga sai; o runbook §5 explica o comportamento. O cenário PG re-semeia uma
  carga pequena, cria uma filha sob `CARGA4.0 Moradia`, roda a limpeza e prova que só a raiz com filha fica.
- **Motivo:** limpeza de fixture não pode abortar por um estado legítimo nem apagar a raiz de uma subcategoria; o
  operador remove a raiz depois de resolver a filha.

### D324 — [S3] `redirect: 'error'` no login e nos GETs
- **Contexto:** um 3xx no login poderia reenviar e-mail/senha para outro host; o mesmo vale para o token nos GETs.
- **Escolha:** `opcoesLogin`/`opcoesGet` (helpers usados por login, medição e logout) com `redirect: 'error'`. O
  `--autoteste` confere o valor nos dois e que o GET não tem corpo.
- **Motivo:** falhar em vez de seguir é o comportamento mais seguro e não custa nada ao ensaio (a API não
  redireciona).

### D325 — [S4] Teto de bytes por resposta e prazo total da execução
- **Contexto:** um servidor defeituoso/hostil poderia devolver um corpo enorme ou nunca terminar; o padrão era ler
  o corpo inteiro sem limite e sem prazo global.
- **Escolha:** `lerComLimite` usa `Content-Length` quando declarado e, senão, lê o **fluxo** interrompendo acima de
  `FINANCAS_LIMITE_RESPOSTA_KB` (padrão 2 MiB; 64..16384); `FINANCAS_DEADLINE_MS` (padrão 10 min) é checado antes
  de cada requisição e aborta com erro claro. O `--autoteste` cobre resposta pequena, estouro declarado e estouro
  em fluxo (leitor sintético) e o predicado de prazo.
- **Motivo:** limites determinísticos, sem dependência nova (`AbortSignal.timeout`/`getReader` nativos) e sem
  afetar a semântica do p95 (o corpo é lido por inteiro quando cabe no teto).

### D326 — [S7/S8] Logout best-effort e texto sintético documentado
- **Contexto:** o login cria sessão (a API grava IP/user-agent do operador) — o runbook dizia "nenhum dado é
  criado", o que era impreciso; o `FINANCAS_TEXTO` vai para o `access.log`.
- **Escolha:** `encerrarSessao` faz `POST /api/usuarios/logout` **best-effort** em `finally` (falha não derruba a
  medição; o token expira sozinho). O runbook passa a dizer que a medição **não cria/edita dado financeiro**, mas o
  login cria a sessão e o logout deixa um evento de auditoria do núcleo, e exige `FINANCAS_TEXTO` **sintético**
  (padrão `CARGA4.0`; R21/S8).
- **Motivo:** reduzir a janela da sessão aberta sem transformar uma indisponibilidade do logout em falha da
  medição; e manter a documentação honesta sobre o único efeito colateral.

### D327 — Evidência da rodada
- **Escolha:** o `--autoteste` (37 casos, offline) e os negativos de ambiente/filha do cenário PG entram nesta
  rodada; o cenário PG **continua sem rodar em ambiente algum** (primeira execução no CI). `--backend` foi rodado
  na árvore desta rodada (H2 inalterado; o cenário PG compila) e o `--postgres` local **aborta em `skipped="0"`**
  por Docker/Colima. `.auto/resultado.json` segue `concluida`.
- **Motivo:** evidência honesta; nada de afirmar execução que não ocorreu.

### D328 — Política da CSP da SPA: `script-src 'self'` e `style-src 'unsafe-inline'`
- **Contexto:** a DD-08 exige uma política adequada ao Angular (scripts só do próprio domínio, `connect-src` só da
  API, `frame-ancestors 'none'`, `object-src 'none'`, `base-uri 'self'`). O CLI 19.2 deste projeto **não** tem
  `autoCsp`, e os estilos de componente do Angular são injetados em `<style>` em runtime.
- **Opções:** (a) `style-src 'self'` e quebrar os estilos de componente; (b) `style-src 'self' 'unsafe-inline'`
  (sem nonce); (c) reescrever o HTML na borda com nonce/hash por request.
- **Escolha:** (b), com a política completa da DD-08 e `connect-src 'self'` (no deploy a API é a mesma origem de
  `/api`). Nonce fica registrado como possibilidade futura, não como dívida desta fase.
- **Motivo:** (a) quebra o visual em produção; (c) muda a borda/HTML e o desenho estático do Nginx, sem exigência
  da DD-08, e criaria dependência de geração por request. `unsafe-inline` em `style-src` não executa script — o
  `script-src` segue fechado em `'self'` (sem inline/eval/data/blob/host externo).

### D329 — CSP no bloco `server` (dois includes, bloqueio × report-only)
- **Contexto:** no Nginx, um `location` que declara `add_header` **deixa de herdar** os `add_header` do `server`.
  Colocar a CSP no `location /` faria o vhost perder HSTS/nosniff/frame/Referrer/Permissions naquele location.
- **Opções:** (a) uma linha `add_header` no `server`, com dois arquivos (um por modo); (b) `add_header` no
  `location /`; (c) um `map` por variável de ambiente.
- **Escolha:** (a): `csp-spa-bloqueio.conf` e `csp-spa-report-only.conf` com a **mesma** política, cada um com o seu
  header, documentados para uso no `server`. O verificador exige as políticas idênticas e reprova `add_header` no
  `location` de `/api/financas/`.
- **Motivo:** é o menor artefato que sobrevive à herança do `add_header`, mantém os dois modos da DD-08 explícitos
  e evita `map`/variáveis que escondem a política aplicada.

### D330 — Log sem query: `log_format` no `http` + `location /api/financas/` no `server`
- **Contexto:** a DD-07 pede `log_format` dedicado sem query nas rotas `/api/financas/`. O `log_format` não é
  aceito em `server`/`location`, e o `location` não é aceito em `http`; o `proxy_pass` precisa continuar sem URI
  para caminho + query chegarem ao backend (o contrato da busca não muda).
- **Opções:** (a) um arquivo misturando os contextos; (b) dois arquivos, `http` e `server`; (c) `map`/`if` de
  variável para zerar `$args`.
- **Escolha:** (b), com `financas-log-sem-query.conf` (`log_format financas_sem_query`, `$request_method $uri
  $server_protocol`, sem `$request`/`$request_uri`/`$args`/`$query_string`) e `financas-location-sem-query.conf`
  (`access_log /var/log/nginx/financas-access.log`, mesmos headers de proxy e `proxy_read_timeout` do `/api/`).
- **Motivo:** (a) falha no `nginx -t`; (c) mexe na variável e pode atingir outras rotas/upstream. Dois includes de
  contexto único são verificáveis e aplicáveis sem reescrever o vhost.

### D331 — Teste: estático + build de produção no Chrome headless, sem entrar no gate
- **Contexto:** "testada com build de produção" (DD-08) exige provar que o Angular roda sob a política, não só que
  o texto está certo. Adicionar passo ao `verify-premium.sh` seria **mudança de gate** (critério de escalonamento
  do modo autônomo); Playwright/Cypress seria dependência nova.
- **Opções:** (a) só teste estático dos arquivos; (b) teste estático + `--dump-dom` do `dist/` servido com a CSP
  pelo próprio Node, usando o Chrome que o Karma já exige; (c) entrar no gate com browser automation.
- **Escolha:** (b). O script sobe o build com uma API falsa (401), abre `/login` quatro vezes (sem CSP; bloqueio;
  report-only; controle negativo `default-src 'none'`) e falha se o controle negativo renderizar (prova de que o
  header está sendo aplicado). O comando é `cd frontend && npm run build && npm run build:verificar-csp`; **não**
  entra no gate por D331/(c) e fica documentado para o dono decidir a inclusão no CI.
- **Motivo:** prova o runtime real sem dependência nova (Chrome já é requisito do Karma) e sem alterar o gate. O
  controle negativo e a prova por mutação (`script-src 'none'`/`$args` → 4 falhas) mostram que o teste não passa
  vazio.

### D332 — Nome do script: `build:verificar-csp`
- **Contexto:** o script verifica o **build de produção** e precisa de um nome no `frontend/package.json`. O
  ambiente do executor só permite `npm test*`, `npm run build*` e `npm run lint*` sem confirmação.
- **Opções:** (a) `test:csp` (semântica de teste, mas fora dos comandos permitidos no modo autônomo);
  (b) `build:verificar-csp`; (c) `postbuild` (rodaria em todo build).
- **Escolha:** (b): `npm run build:verificar-csp`, documentado como o passo de verificação **depois** do
  `npm run build`. Não é `postbuild` (D331: o gate não muda) e não substitui `npm test`.
- **Motivo:** o nome agrupa o passo com o artefato que ele confere (o build), mantém o gate intacto e é executável
  no ambiente do agente sem afrouxar permissão.

### D333 — Evidência, docs e estado do threat model/checklist
- **Escolha:** `docs/financas/CSP-E-NGINX.md` (runbook), `docs/deploy/nginx/README.md` (contextos), §4/§7 do
  `DEPLOY-VM-NGINX.md` apontando os trechos; threat model (§4/§6/§9, R1/R21/W1/W2) e checklist §7/P6/P8 passam a
  citar o artefato e a **aplicação pelo dono** (o risco aceito R1/R21 **não** vira "mitigado" — a CSP só conta
  como mitigação ativa depois de aplicada e validada no ensaio). Evidência: `npm run build` + `npm run
  build:verificar-csp` → **63 verificações, 0 falhas** (Chrome 158.0.8127.107) e mutação com 4 falhas revertidas.
- **Motivo:** evidência honesta: versionar e testar no repositório não é o mesmo que aplicar no host; o checklist
  P6/P8 só fecha com a janela do dono.

### D334 — Conjunto **exato** de diretivas e proibição de `script-src-elem`/`script-src-attr` (M1)
- **Contexto:** o verificador conferia as 12 diretivas esperadas, mas uma **extra** (ex.: `script-src-elem
  'unsafe-inline'`, que sobrepõe o `script-src` para `<script>`) ou uma **repetida** (o navegador aplica a primeira e
  o `Map` guardava a última) passava com as 63 verificações verdes. O texto do runbook prometia "completas", sem
  cobrir esses casos.
- **Opções:** (a) manter a checagem por diretiva; (b) exigir o conjunto **exato** e reprovar repetição; (c) parsear a
  política com um validador externo (dependência nova).
- **Escolha:** (b). Além do conjunto exato, o teste reprova `script-src-elem`/`script-src-attr` (mensagem própria),
  exige `unsafe-inline` **só** em `style-src` e `unsafe-eval` em nenhuma diretiva, e conta os headers CSP ativos por
  arquivo (só um). Prova por mutação: `script-src-elem 'unsafe-inline'` + `default-src` repetida → 6 falhas estáticas
  e o runtime bloqueando os scripts.
- **Motivo:** (a) é exatamente o furo apontado; (c) traria dependência nova sem ganho — o parser interno cobre o
  formato usado e falha fechado para o que não reconhece (conjunto exato).

### D335 — Extratores ancorados, sem comentários, e header ativo único (B-2)
- **Contexto:** `extrairCsp`/`extrairLogFormat`/`extrairLocation` casavam texto em qualquer posição, então uma
  diretiva **comentada** (`# add_header …`, `# location …`) podia ser lida como ativa.
- **Escolha:** ancorar `^add_header`/`^log_format`/`^location` (multilinha) e exigir o modificador `^~` no
  `location`. O próprio script testa quatro casos: comentado em cada extrator não casa, e a diretiva ativa casa; um
  bloco dedicado (`Extratores`) soma 8 verificações. Mutação: comentar o header ativo do report-only → falha
  imediata ("sem add_header…"); `location` sem `^~` → reprovado.
- **Motivo:** um comentário é documentação, não configuração; e o teste do próprio extrator impede que um refactor
  volte ao regex frouxo sem sinal.

### D336 — `location ^~ /api/financas/` e conferência dos `location ~` (B-1)
- **Contexto:** um `location` de prefixo perde para `location ~` (regex) na ordem de precedência do Nginx; um regex
  do vhost real poderia capturar `/api/financas/` e o log dedicado não seria usado. O vhost real não está no
  repositório.
- **Escolha:** usar `location ^~ /api/financas/` (o `^~` faz o prefixo vencer os regex) no trecho versionado; o
  extrator só aceita `^~`; o runbook ganhou o pré-requisito `nginx -T | grep 'location ~'` antes de aplicar.
- **Motivo:** é a forma correta de garantir a precedência sem conhecer os regex do host; a conferência cobre o que o
  teste estático não vê.

### D337 — Residual do `error.log` (M2): registrado, aceito e conferido na P6
- **Contexto:** a DD-07 cobre o **access log**; em erro de upstream, timeout ou 499 o `error.log` do Nginx ainda
  registra a linha inteira da requisição (com `?texto=`), porque é ali que mora o detalhe do erro.
- **Opções:** (a) suprimir/rebaixar o nível de log; (b) registrar o residual como aceito e exigir a conferência dos
  dois logs na P6; (c) mudar a busca para POST (contrato).
- **Escolha:** (b). Runbook §5/§7, R21 do threat model e critério da P6 passam a dizer que a DD-07 cobre o access log
  e que o `error.log` é residual **aceito (baixo)** — conferir os dois na janela, reavaliar se o log for
  centralizado/exportado. O texto que tratava a DD-07 como fechada foi ajustado.
- **Motivo:** (a) perderia o detalhe de erro de upstream — custo operacional desproporcional para um dado do próprio
  espaço que fica na VM; (c) é mudança de contrato e não resolve o erro de upstream.

### D338 — `$uri` decodificado/normalizado e caminho sem barra final (B-3)
- **Escolha:** documentar que o `$uri` é o caminho decodificado/normalizado — pode *parecer* uma query (ex.: `%3F`
  vira `?`), mas é o path; o escape padrão do módulo de log (`\xXX` para controle/fora de 0x20–0x7E) evita log
  forging; `/api/financas` (sem a barra final) não casa o `location ^~` e fica no log padrão (não há rota nesse
  caminho). Nenhuma mudança de formato.
- **Motivo:** sem essa nota, um leitor poderia achar que a query ainda vaza (falso positivo) ou que `%0A` forja linha
  (falso negativo).

### D339 — Validação dos cinco headers e herança `http` → `server` (B-4)
- **Contexto:** a CSP é `add_header` no `server`; um `server` que declara `add_header` **deixa de herdar** os do
  `http` — se HSTS/nosniff/`Referrer-Policy`/`Permissions-Policy` estiverem no `http`, a CSP os deslocaria.
- **Escolha:** o runbook §3/§4 passa a exigir a conferência dos cinco headers com `curl -sI` (CSP + HSTS +
  `X-Content-Type-Options` + `Referrer-Policy` + `Permissions-Policy`) e a mover para o mesmo nível o que tiver
  ficado de fora; README e spec repetem a regra. Não há como validar isso estaticamente no repositório (o vhost real
  não está versionado).
- **Motivo:** evita trocar um header de segurança por outro sem perceber na janela.

### D340 — Nits e evidência da rodada
- **Escolha:** no threat model, "aplicará … na janela" (§3) para a CSP ainda não aplicada; no verificador, os
  perfis temporários do Chrome são rastreados em um `Set` e removidos em `SIGINT`/`SIGTERM` (exit 130/143), sem
  `--no-sandbox`. Evidência: `cd frontend && npm run build:verificar-csp` → **79 verificações, 0 falhas** (Chrome
  158.0.8127.107; 63 da entrega + 16 da rodada), mutação com **7 falhas** (diretiva extra/repetida, `script-src-elem`,
  `unsafe-inline` fora de `style-src`, header comentado, `location` sem `^~`, runtime) revertida e verde, e gate full
  verde. Docs: spec §3/§4/§6/§12, runbook §3–§7, README dos include, checklist P6/P8, threat model (R21/§9.1),
  PROGRESS/roadmap e LOG.
- **Motivo:** fechar os itens da revisão com evidência repetível e sem enfraquecer o teste (as novas verificações só
  aumentam a cobertura).

## F1-T14-api (2026-12-02) — backup criptografado (age + Backblaze B2, DD-10)

> Implementa a decisão do dono **DD-10** (backup cifrado com `age`, cópia externa diária no B2 pela API S3, chave
> privada fora da VM, retenção local de 14 dias, teste de restauração do arquivo baixado). O agente entrega os
> artefatos e o guia; **não instala, não acessa a VM e não cria conta/bucket/chave**.

### D341 — Escopo: artefatos operacionais versionados + guia + guarda estática; nada de instalação
- **Contexto:** a DD-10 manda entregar "script + systemd + guia em `docs/DEPLOY-VM-BACKUP.md`" e o dono cria
  conta/bucket/chave e instala. O repositório não tem VM, `age`, `rclone` nem systemd para executar o fluxo.
- **Opções:** (a) versionar script/units/exemplos em `docs/deploy/backup/`, reescrever o guia e testar
  estaticamente no gate; (b) só editar o guia com comandos inline; (c) instalar/rodar no host.
- **Escolha:** (a). Mesmo padrão dos trechos de Nginx da F1-T13; o guia aponta os arquivos e o README instala.
- **Motivo:** (b) repetiria o script inline do guia sem fonte única e sem teste; (c) o agente não tem (e não deve
  ter) acesso à VM/produção. Nenhum arquivo de produção, migration, API ou cliente é tocado.

### D342 — Ordem: dump → verificação → cifra → apaga o claro → envia só o `.age` → confere tamanho
- **Contexto:** o R3 é "backup sem criptografia em repouso"; o dump contém todos os espaços e a trilha (PII). Se o
  envio falhar, o `.age` local precisa sobreviver; se a cifra falhar, apagar o dump perderia o único backup.
- **Opções:** (a) enviar o dump e cifrar depois; (b) cifrar, manter o claro local 14 dias e enviar o `.age`;
  (c) cifrar, **apagar o claro antes do envio** e enviar só o `.age`, mantendo o `.age` se o envio falhar.
- **Escolha:** (c). Falha de cifra mantém o dump em claro (0600) e falha o serviço com código 3; falha de envio
  mantém o `.age` local e retorna 4 (o próximo run tenta de novo, nome por timestamp).
- **Motivo:** (a) deixa o dado em claro sair da VM (contraria a DD-10); (b) mantém plaintext local por 14 dias, o que
  anula a criptografia em repouso no disco da VM. O `.age` local é o backup; o B2 é a cópia externa.

### D343 — Cliente do B2: `rclone` com backend S3 (`provider = Backblaze`), não o CLI `b2`
- **Contexto:** a DD-10 diz "Backblaze B2 (API S3)". O CLI `b2` usa a API nativa; `rclone` e `aws-cli` usam S3.
  Precisa ser um pacote instalável na VM Debian, com config 0600 e sem arrastar runtime extra para a aplicação.
- **Opções:** (a) `rclone` (`type = s3`, `provider = Backblaze`); (b) `awscli`; (c) CLI `b2` (API nativa).
- **Escolha:** (a). `rclone copyto` + `lsjson --stat` para conferir o tamanho; config em `/etc/organiza-ai/rclone.conf`
  `0600`, separada do `backup.env`.
- **Motivo:** (a) é o cliente S3 mais simples de instalar/manter sem Python e permite conferir o objeto remoto;
  (b) adiciona runtime maior; (c) não é a API decidida (S3). Nenhum dos dois é dependência da aplicação: o dono
  instala na VM (`age`, `rclone`, `postgresql-client`), como manda a DD-10.

### D344 — Chave do `age`: gerada fora da VM; só a pública na VM; o script recusa a privada
- **Contexto:** a DD-10 exige "chave privada só com o dono, fora da VM". Um arquivo de destinatários malformado
  (com a chave privada ou várias chaves) faria o backup cifrar para quem não deveria — ou falhar sem aviso.
- **Opções:** (a) `age-keygen` na VM e copiar a privada para o dono; (b) gerar na máquina do dono e instalar só a
  pública; (c) usar `--passphrase` com senha em arquivo.
- **Escolha:** (b): `age-keygen` na máquina do dono, `age-keygen -y` gera o `age-recipient.txt`, e o script exige
  **exatamente uma** linha `age1...` e falha se encontrar `AGE-SECRET-KEY-`. Não usa `--passphrase`, `age-keygen`
  nem decifra na VM.
- **Motivo:** (a) e (c) colocam o segredo na VM (o oposto da DD-10); (b) deixa a VM capaz de cifrar sem conseguir
  decifrar — comprometer a VM não entrega os backups. O custo é operacional: perder a chave perde os backups
  (documentado); guardar em gerenciador de senhas + cópia offline.

### D345 — Segredos em dois arquivos 0600 e exemplos só com marcadores
- **Contexto:** a senha da role de backup e a application key do B2 são credenciais diferentes, com ciclos de vida
  diferentes; o log não pode vazar nenhuma. O repo não pode ter valor real.
- **Escolha:** `/etc/organiza-ai/backup.env` (`BACKUP_DB_USER`, `BACKUP_DB_PASSWORD`, `BACKUP_B2_REMOTE`) e
  `/etc/organiza-ai/rclone.conf` (application key), ambos `0600 root:root` e verificados por `stat`; exemplos
  versionados `backup-env.example`/`rclone.conf.example` só com `<...>`; `log`/`echo`/`falhar` sem senha.
- **Motivo:** separar permite rotacionar só a credencial do B2 e manter o script simples; o `stat` falha fechado se
  a permissão for afrouxada. O nome `backup-env.example` (sem `.env` no meio) evita o padrão de arquivo de segredo
  do repositório e deixa claro que é um modelo.

### D346 — Serviço `oneshot` endurecido; timer 02:30 persistente; lock no diretório de backup
- **Contexto:** o serviço roda como root (lê segredos 0600, `pg_dump`, `age`, `rclone`). `ProtectSystem=strict`
  torna `/run` somente leitura, então o lock antigo em `/run` não funcionaria.
- **Escolha:** `organiza-ai-backup.service` (`Type=oneshot`, `User=root`, `UMask=0077`, `ProtectSystem=strict`,
  `ReadWritePaths=/var/backups/organiza-ai /var/log/organiza-ai`, `NoNewPrivileges`, `PrivateTmp`, `ProtectHome`) e
  `organiza-ai-backup.timer` (`OnCalendar=*-*-* 02:30:00`, `Persistent=true`, `RandomizedDelaySec=300`); lock em
  `/var/backups/organiza-ai/.backup.lock` (diretório 0700).
- **Motivo:** sem `ReadWritePaths` o `strict` impede o dump; escrever o lock no diretório do backup mantém o
  endurecimento sem abrir `/run`. O timer persistente cumpre o RPO ≤ 24 h após reboot.

### D347 — Retenção: 14 dias local; remoto **não** apagado pelo script (lifecycle do bucket)
- **Contexto:** a DD-10 mantém a retenção local de 14 dias e não define a remota. Um `rclone delete` no bucket
  poderia apagar objetos por um `BACKUP_B2_REMOTE` errado; deixar sem limite retém PII e custa.
- **Opções:** (a) o script poda o remoto por idade; (b) o bucket tem lifecycle (recomendado 30 dias) e a poda manual
  é documentada com `--dry-run`; (c) não falar de retenção remota.
- **Escolha:** (b). O script só poda `organiza_ai-*.dump.age`/`*.dump` local com `-mtime +14`; o guia exige a regra
  de lifecycle no bucket (30 dias) e mostra a poda manual com `--dry-run` antes.
- **Motivo:** (a) dá ao script poder destrutivo remoto (um path errado apaga o bucket) e ignora que o ciclo de vida
  pertence ao provedor; (c) deixaria o custo/PII sem controle. (b) separa as responsabilidades e mantém
  redundância maior fora do que dentro.

### D348 — Falhas com código próprio, sem alerta externo nesta entrega
- **Contexto:** o timer roda sem humano; uma falha silenciosa deixaria o release sem backup. Não há serviço de
  alerta e criar um seria infraestrutura nova.
- **Escolha:** códigos 1 ambiente/configuração, 2 dump, 3 integridade/cifra, 4 envio; `log` com `INICIO`, `OK` e
  `ERRO [código]`; `--verificar` para pré-voo; a operação confere `systemctl --failed`/`journalctl`/log e um dia sem
  `OK` é falha. Falha de cifra mantém o claro (0600) para não perder o único backup.
- **Motivo:** o código próprio permite distinguir "credencial errada" de "dump quebrado" sem expor segredo; o
  monitoramento ativo fica como decisão de operação (não inventar serviço/credencial).

### D349 — Teste: guarda estática no gate + mutação; execução real é do dono
- **Contexto:** sem `age`/`rclone`/systemd/VM no ambiente do agente, um teste que executasse o script não rodaria no
  gate. O que pode regredir em silêncio é a **ordem** (cifra antes do envio), a **remoção do claro**, a **chave
  privada** e as **unidades**.
- **Opções:** (a) só documentar; (b) `BackupCriptografadoTests` (JUnit/H2) lendo os artefatos; (c) subir uma VM/CI
  com `age`/rclone (infra nova).
- **Escolha:** (b): 7 testes que exigem ordem cifra → remoção → envio, `copyto` só do `.age`, `pg_restore -l` +
  `espacos`, `flock`, retenção 14, ausência de `rclone delete`, recusa de chave privada/`--passphrase`/`age-keygen`,
  segredos `0600`, serviço/timer e o procedimento do guia. Mutação: envio do claro, `--passphrase` e chave privada
  no README → **3 falhas distintas**, revertidas e verdes.
- **Motivo:** (a) não impede regressão; (c) é infraestrutura nova (critério de escalonamento). (b) roda no gate H2
  existente, custa segundos e cobre exatamente as propriedades que o repositório controla; o que depende do host
  fica explícito como CA-dono.

### D350 — Evidência, docs e estado do R3/R15
- **Escolha:** `docs/deploy/backup/` (script, units, exemplos, README), `docs/DEPLOY-VM-BACKUP.md` reescrito
  (§1–§12), `DEPLOY-VM-ARCHITECTURE.md`/`SECURITY.md`/`OPERATIONS.md` atualizados; spec
  `docs/specs/F1-T14-backup-criptografado.md`; checklist §2.1/§5.5; threat model (A7, T8, I8, E8, S5, D8, R3, R15,
  §6.4, §9.1) e roadmap. **R3 passa a "mitigado no repositório, aplicação/restauração pendentes"** — só fecha com
  a instalação, o primeiro backup e a restauração do arquivo baixado pelo dono; **R15 fica dispensado pela DD-10**
  (loopback), reavaliado se a topologia mudar. Evidência desta sessão: `BackupCriptografadoTests` **7/7 verdes**;
  mutação com **3 falhas** revertida; `--backend` com **573 H2** e gate full verde (§12 da spec/`PROGRESS.md`).
- **Motivo:** evidência honesta; versionar o script não é o mesmo que aplicá-lo, e o R3 envolve custódia de chave e
  um teste de restauração que o agente não tem como executar.

## Correções da revisão da F1-T14-api (rodada 1, 2026-12-02)

> Um achado **alto** (dono do diretório de log) e cinco médios (smoke financeiro, poda em falha, download do teste,
> restauração em host limpo e evidência do gate) + baixos. Nenhum teste existente foi enfraquecido.

### D351 — [ALTO] `/var/log/organiza-ai` é do backend: o runbook não troca o dono
- **Contexto:** o guia criava `/etc/organiza-ai`, `/var/backups/organiza-ai` e `/var/log/organiza-ai` com
  `install -d -m 0700 -o root -g root`. Na VM o log é `organiza:organiza 0750` (`DEPLOY-VM-INSTALLATION.md` §4) e o
  backend roda como `organiza`; trocar o dono para root faria o `backend.log` parar no próximo restart — regressão de
  produção em Tarefas/Admin, sem relação com o backup.
- **Escolha:** o guia e o README separam `install -d -m 0700 -o root -g root /etc/organiza-ai /var/backups/organiza-ai`
  de `/var/log/organiza-ai`; o log só é criado se faltar e **com o dono do backend**
  (`install -d -m 0750 -o organiza -g organiza`). A unit exige o diretório existente (`ReadWritePaths`).
- **Motivo:** o serviço de backup roda como root e escreve no diretório do `organiza` sem precisar possuí-lo; manter o
  dono preserva o log do backend. O teste estático passou a reprovar `-o root -g root /var/log/organiza-ai` e a exigir
  a criação condicional.

### D352 — [M1] Smoke do dump cobre `espacos`, `contas_financeiras` e `lancamentos`
- **Contexto:** guia/spec/checklist prometiam "tabela `espacos` e tabelas financeiras", mas o script só procurava
  `espacos`. O `espacos` prova o `BYPASSRLS`, não que a role enxerga as tabelas financeiras (um `GRANT` faltante
  ficaria silencioso).
- **Escolha:** o script exige as três linhas no `pg_restore -l`; o guia registra que o script é para o **schema 4.0**
  (V009/V011) e que o backup **pré-janela** de um banco 3.3.1 usa o `pg_dump` manual com a role de backup.
- **Motivo:** fecha a promessa sem inventar query no banco; a nota pré-4.0 evita transformar um backup legítimo de
  3.3.1 em falha do smoke financeiro.

### D353 — [M2] Poda no início de cada execução e no máximo um dump em claro
- **Contexto:** a poda de 14 dias ficava no fim do caminho feliz. Com `age` falhando de forma persistente, cada dia
  nascia um `.dump` em claro e nada era podado, ao contrário do que diziam o guia §9 e `DEPLOY-VM-OPERATIONS.md`.
- **Escolha:** `podar_local` roda após o `flock` e **antes** do dump; `limpar_claros_antigos` roda nas falhas de cifra
  e de cabeçalho e remove todo `.dump` anterior, preservando só o da execução atual. O guia/README/operations passam a
  dizer "no máximo um claro (o da falha mais recente)" e que um dump manual `organiza_ai-*.dump` também entra na poda.
- **Motivo:** a retenção passa a valer também nos caminhos de falha sem aumentar a complexidade; o operador sabe que
  o nome `organiza_ai-*.dump` é reservado ao script.

### D354 — [M3] Download do teste de restauração com o nome do arquivo
- **Contexto:** `rclone copyto … ./` usa o diretório como destino e falha; era o passo 1 do teste do dono.
- **Escolha:** o guia lista o prefixo (`rclone lsf`) e usa `copyto <remote>/<arquivo> ./<arquivo>`, com o nome do
  arquivo no destino.
- **Motivo:** `copyto` exige destino de arquivo; o `lsf` antes evita adivinhar o timestamp.

### D355 — [M4] Restauração de teste em host limpo com `--no-owner --no-acl`
- **Contexto:** o dump traz `OWNER`/`GRANT`s para `organiza_ai`/`organiza_ai_app`/`organiza_ai_backup`; num banco
  isolado ou fora da VM essas roles podem não existir e o `pg_restore` falharia antes de provar o conteúdo.
- **Escolha:** §7 usa `pg_restore --no-owner --no-acl`; os donos/`GRANT`s continuam sendo recriados só na restauração
  real (§8), que já manda recriar as roles.
- **Motivo:** o teste isolado prova estrutura, dados e RLS sem depender de roles do host; a restauração real mantém o
  procedimento de privilégios do runbook.

### D356 — [M5] Evidência do gate com o número real
- **Escolha:** `PROGRESS.md`, spec (§12) e D350 registram `--backend` verde com **573 H2** (566 + 7 de
  `BackupCriptografadoTests`) e o gate full do orquestrador verde na árvore final (rodado após o commit).
- **Motivo:** "gate full verde" sem total não é evidência suficiente; 573 é a soma dos 566 anteriores com os 7 testes
  novos e confere com o `Results` do Maven.

### D357 — [baixos] Script e docs endurecidos
- **Escolha:** `pg_dump --no-password` (falha em vez de prompt); `trap` em `TERM`/`INT` limpa `.dump`/`.age`/lista
  parciais e preserva o `.age` já válido; `unset BACKUP_DB_PASSWORD` depois do `PGPASSWORD` (não exporta a senha para
  `age`/`rclone`); `Documentation=file:/opt/organiza-ai/current/docs/...` (layout de release); fonte `100755` no Git;
  `--verificar` descrito como "dependências/permissões/chave/listagem do B2" (não prova escrita); poda avisa sobre
  dumps manuais; `DEPLOY-VM-ARCHITECTURE.md` diz que o timer ativo é o do 3.3 até a janela; `TZ=America/Sao_Paulo` na
  unit (log e `OnCalendar` no mesmo fuso); o teste do segredo olha a **mensagem** de qualquer `log`/`echo`/`falhar`,
  mesmo fora do começo da linha.
- **Motivo:** são correções baratas de operação/robustez que não mudam o contrato nem o fluxo de cifra/envio; o teste
  de segredo ficou mais preciso (não confunde o nome da variável na mensagem com o valor).

## Correções da revisão de segurança da F1-T14-api (rodada 2, 2026-12-02)

> Um achado **alto** (integridade/disponibilidade da cópia remota) e médios de LGPD/restauração/hardening + baixos.
> Nenhum teste existente foi enfraquecido; artefatos de repositório apenas (sem instalar, acessar B2 ou produção).

### D358 — [ALTO] Cópia remota imutável e com least privilege
- **Contexto:** a application key tinha leitura/escrita (poderia incluir `deleteFiles`), o bucket não exigia
  versionamento/Object Lock e a conferência era só `Size`. Uma credencial comprometida (ou um bug) apagaria ou
  substituiria a única cópia; o `age` não autentica o remetente, então um `.age` forjado para a chave pública seria
  aceito.
- **Escolha:** no guia/README/checklist, a application key da VM é **sem `deleteFiles`** (só `listFiles`/`writeFiles`;
  `readFiles` só se o HEAD exigir) e o bucket exige **Versioning + Object Lock** com retenção compatível com o
  lifecycle, como **condição de release**; o script **nunca** apaga/sobrescreve no B2 e só envia **um arquivo** por
  `copyto` (o teste reprova `copy`/`sync` do diretório).
- **Motivo:** sem imutabilidade e sem delete negado, a disponibilidade/integridade da cópia depende de uma única
  credencial; o Object Lock/versioning mantém a versão anterior recuperável e o least privilege reduz o raio de dano.

### D359 — [ALTO] SHA-256 do `.age` com hash guardado fora da VM
- **Contexto:** `Size` não prova conteúdo e o `age` não autentica quem cifrou; substituir o objeto no B2 passaria.
- **Escolha:** o script calcula o **SHA-256** do `.age`, grava `organiza_ai-*.dump.age.sha256` (`0600`) ao lado e
  registra `sha256=` no log. O dono guarda o mesmo hash **fora da VM**, em canal separado; o teste de restauração
  baixa `.age` + `.sha256`, compara com o hash off-VM e roda `sha256sum -c` **antes** de decifrar. O threat model T8
  passa a **Parcialmente mitigado**, citando least privilege + Object Lock/versioning + hash off-VM.
- **Motivo:** o hash off-VM é a âncora de integridade/autenticidade que não está sob o controle da VM/B2; o
  `sha256sum -c` sozinho detecta corrupção, mas não um par `.age`/`.sha256` trocado junto.

### D360 — [M3] LGPD do backup externo
- **Contexto:** o B2 recebe o dump completo (todos os espaços e a trilha); a região é transferência internacional; a
  retenção é 14/30 dias; a exclusão de conta não alcança cópias já feitas. O `SEGURANCA-LGPD.md` e o checklist diziam
  "compartilhamento (não há)".
- **Escolha:** `SEGURANCA-LGPD.md` §5.1 e checklist §5.2 passam a listar o **B2 como operador/subprocessador**, a
  **transferência internacional** (região), a retenção 14/30, a **exclusão não imediata** nos backups (restaurar pode
  ressuscitar dados e exige reconciliação) e a **base legal/RIPD como pendência do dono**; o texto "não há
  compartilhamento" foi removido. O guia/README referenciam a LGPD.
- **Motivo:** é dado pessoal saindo da infraestrutura do controlador; o inventário do operador, a transferência e a
  retenção precisam estar no RIPD antes da flag, e a exclusão nos backups não pode ser prometida como imediata.

### D361 — [M4] Restauração não reativa sessões/senhas antigas
- **Contexto:** um dump restaurado traz `sessoes` e `tentativas_login` válidas e senhas antigas; sem limpeza, um
  atacante com token/senha de antes volta a entrar, e um backup anterior a uma troca reabre a credencial revogada.
- **Escolha:** §8 e o teste do §7 passam a exigir `DELETE FROM sessoes;` e `DELETE FROM tentativas_login;` para forçar
  re-login; se o backup for anterior a uma troca, **rotacionar** senhas administrativas e segredos (role de backup,
  application key do B2 e, se aplicável, a chave do `age`). O teste confere o trigger
  `trg_auditoria_financeira_somente_pii` e as políticas de RLS; §8 aplica as migrations que faltarem na ordem do
  `DEPLOY-VM-POSTGRESQL.md` §3.1 (V006→…→V013→V007, **não só a V007**) e confere trigger/`GRANT`s da auditoria.
- **Motivo:** restaurar é um evento de segurança, não só de dados; sessão/credencial antiga é acesso concedido.

### D362 — [M5] Chave privada do `age`: recusa local, dono/permissão e fingerprint
- **Contexto:** a checagem só olhava `AGE-SECRET-KEY-` dentro do arquivo de destinatários; uma `AGE_SECRET_KEY`/
  `AGE_IDENTITY` no ambiente ou um `*.key`/`~/.age` na VM passava, e o destinatário podia ser gravável por outro
  usuário (trocando a chave de cifra).
- **Escolha:** o script recusa `AGE_SECRET_KEY`, `AGE_IDENTITY`, `SOPS_AGE_KEY_FILE` e identidades óbvias
  (`/etc/organiza-ai/*.key`, `~/.age/*`), documenta que a checagem é **local** (não prova outros caminhos), exige o
  destinatário `root:root` sem escrita de grupo/outro e registra um **fingerprint público** (SHA-256 curto) no log.
  O `.gitignore` ignora `*.age.key`, `age-recipient.txt`, `backup.env` e `rclone.conf`, com teste.
- **Motivo:** o risco real é a chave privada na VM ou a troca do destinatário por um usuário não-root; o fingerprint
  permite conferir que o backup foi cifrado para a chave certa.

### D363 — [M6] Hardening da unit e teste pelo valor efetivo
- **Contexto:** faltavam `CapabilityBoundingSet`, `PrivateDevices`, `ProtectProc`, `ProcSubset`,
  `RestrictAddressFamilies`, `SystemCallFilter`, `LimitCORE` e `RestrictNamespaces`; o teste com `contains` não
  detectava uma diretiva duplicada que reabrisse a proteção.
- **Escolha:** a unit ganhou as diretivas acima (`CapabilityBoundingSet=` vazio, `RestrictNamespaces=yes`,
  `LimitCORE=0`) e o teste interpreta o **valor efetivo** (última diretiva efetiva, ignorando comentários) para cada
  chave; uma duplicata `PrivateDevices=no` reprova. Mantidos `pg_dump`/`age`/`rclone` com as famílias de endereço
  TCP/UNIX, `/dev` e `/proc` mínimos.
- **Motivo:** reduzir o impacto de uma exploração do script (sem capabilities, sem devices, core dump desligado) e
  impedir que uma duplicata futura desfaça a proteção sem o teste perceber.

### D364 — [baixos] Config, senha, host, `shred`, poda e somente `copyto`
- **Escolha:** o `backup.env` é carregado **antes** de `DIR`/`LOG`/retenção (precedência arquivo > ambiente > padrão)
  e sem `set -a` (só o `PGPASSWORD` é exportado e a senha é removida logo depois); `BACKUP_DB_HOST` fora de loopback
  exige `PGSSLMODE=verify-full`; o claro é apagado com `shred -u` quando existe (best-effort documentado); a poda usa
  `-maxdepth 1 -xdev`; a chave privada é documentada com passphrase/cópia offline; o teste exige que o **único**
  upload seja `copyto "$CRIPTOGRAFADO"` (sem `copy`/`sync` do diretório).
- **Motivo:** são ajustes de operação/robustez que não mudam o fluxo de cifra/envio e fecham os vetores apontados sem
  nova dependência.

### D365 — Evidência da rodada 2
- **Escolha:** `BackupCriptografadoTests` segue **7/7** (as asserções aumentaram); `--backend` **573 H2** (566 + 7);
  mutação nova (`rclone copy` do diretório e `PrivateDevices=no` duplicado) reprovou e foi revertida. Docs: guia,
  README, `SEGURANCA-LGPD.md`, checklist (§2.1/§5.2/§5.5), T8/§9.1, spec, PROGRESS/roadmap. **A instalação, a
  application key sem `deleteFiles`, o Versioning/Object Lock, o hash off-VM e a restauração continuam do dono.**
- **Motivo:** evidência honesta; o repositório prova o desenho e as guardas, não o estado do bucket/host.

## F1-T15-web (2026-12-02) — privacidade e termos com dados financeiros + checklist DD-04..DD-11

> Item **5.2** do `CHECKLIST-RELEASE-4.0.md` e as decisões do dono **DD-04 a DD-11** (`DECISOES-DONO.md`). O agente
> versiona o **texto** e testes; a revisão jurídica, a base legal/RIPD, a região do bucket e a assinatura são do dono.

### D366 — Escopo: três páginas públicas, sem rota/página nova
- **Contexto:** o item 5.2 fala de "política de privacidade e termos", mas a página `/excluir-conta` também descreve
  o que é removido e hoje não cita dados financeiros; o app e o web usam os mesmos links públicos.
- **Opções:** (a) só `/privacidade` e `/termos`; (b) incluir `/excluir-conta`; (c) criar uma página nova só para
  Finanças.
- **Escolha:** (b). As três páginas usam o mesmo layout; nenhuma rota, componente ou imagem nova.
- **Motivo:** deixar a exclusão sem os dados financeiros contradiria a política e a DD-03; uma página nova
  fragmentaria a informação e exigiria link em mais lugares. Sem API, mobile, banco ou dependência.

### D367 — Estrutura: seção "Dados financeiros" na política e "Módulo Finanças" nos termos
- **Contexto:** a política tem 14 seções genéricas; os dados financeiros precisam de detalhe (contas, categorias,
  lançamentos, transferências, ajustes, trilha e PII) sem esconder os direitos nem a retenção.
- **Opções:** (a) espalhar os dados financeiros pelas seções existentes; (b) uma seção própria (3) e renumeração,
  com referência nas demais; (c) parágrafo único no fim.
- **Escolha:** (b). A política ganha "3. Dados financeiros (módulo Finanças)" e as seções seguintes sobem uma
  numeração; os termos ganham "6. Módulo Finanças" entre "Seu conteúdo" e "Disponibilidade".
- **Motivo:** o titular encontra o dado financeiro no lugar esperado e as seções de finalidade/retenção/segurança
  continuam valendo para ele; (a) repetiria listas e (c) ficaria fácil de ignorar. Só HTML/TS do componente legal.

### D368 — Retenção e exclusão: PII 6 meses, trilha enquanto a conta existir, backup 14/30 e reconciliação
- **Contexto:** a política antiga dizia "backups por até 30 dias" e "remoção imediata"; a DD-03 anonimiza IP/UA em 6
  meses e a DD-10 mantém 14 dias local e até 30 remotos conforme o lifecycle (qualificado na D378) com exclusão não
  imediata. A retenção completa da trilha é F3-T07 e não pode virar promessa com prazo.
- **Opções:** (a) copiar os prazos internos (inclusive "até F3-T07"); (b) declarar só o que o código faz hoje, sem
  prazo futuro; (c) omitir retenção da trilha.
- **Escolha:** (b): conta/conteúdo/financeiro enquanto a conta existir; trilha (operação/valores/autoria) enquanto a
  conta existir; IP/UA anonimizados após 6 meses; exclusão da conta remove espaço/trilha (DD-03); cópias 14 dias
  local e até 30 dias remoto, exclusão não imediata e reaplicação das exclusões na restauração.
- **Motivo:** é o comportamento verificável hoje (cascata + job + backup). (a) vazaria código interno e prometeria
  prazo que o dono ainda vai decidir; (c) esconderia um dado que o titular tem direito de saber.

### D369 — Backblaze B2 e transferência internacional: corrigir a afirmação antiga sem inventar a região
- **Contexto:** a política afirmava "dados no Brasil, sem transferência internacional"; desde a F1-T14/DD-10 o dump
  completo (cifrado) vai para o B2 e a região caracteriza transferência internacional. A região ainda não foi
  escolhida pelo dono.
- **Opções:** (a) manter "sem transferência internacional"; (b) dizer "fora do Brasil" e inventar uma região;
  (c) declarar o B2 como operador, o dump cifrado e a região **contratada** como transferência internacional.
- **Escolha:** (c), com a chave privada explicitamente **fora da infraestrutura** e não enviada ao provedor.
- **Motivo:** (a) é falso e violaria o princípio de transparência; (b) criaria um fato que o RIPD do dono ainda não
  fixou. (c) é verdadeiro em qualquer região que o dono escolher e cobre o operador.

### D370 — Exportação e escopo da 4.0: sem promessa com data e sem sugerir banco
- **Contexto:** a exportação é F3-T03; a DD-11 deixou IA/Open Finance fora da 4.0 e o app não conecta em banco nem
  movimenta dinheiro. O titular precisa saber disso e a política não pode prometer recurso inexistente.
- **Opções:** (a) prometer exportação "na próxima versão"; (b) dizer que o pedido é atendido pelo canal de contato
  no prazo de 15 dias e que a exportação estruturada está prevista em versão futura; (c) não falar de exportação.
- **Escolha:** (b). Nos termos, seção "Módulo Finanças": valores são registros informativos; **não é instituição
  financeira**; **não conecta em bancos/instituições de pagamento**, não recebe credenciais/cartão, não realiza
  pagamentos/transferências bancárias/investimentos, não usa Open Finance e não presta aconselhamento; o usuário
  responde pela exatidão do que registra.
- **Motivo:** (a) e (c) criariam expectativa/omissão; (b) mantém o direito do art. 18 exercível hoje pelo canal e
  alinha o texto com a DD-11 (nenhuma integração nova é sugerida).

### D371 — Página de exclusão lista os dados financeiros (e ganha teste)
- **Contexto:** `/excluir-conta` é o link de exclusão usado pelas lojas; a lista de "o que é removido" só tinha
  Tarefas e sessões.
- **Escolha:** incluir espaço financeiro, contas, categorias, lançamentos, transferências, ajustes, saldos e trilha;
  manter o aviso de 30 dias/6 meses. Criar `excluir-conta.component.spec.ts` (não existia) com 2 casos: lista e
  aviso/links.
- **Motivo:** transparência e cobertura de regressão do texto; o teste é de componente, sem serviço ou dependência.

### D372 — Inventário interno em `docs/privacy/data-inventory.md`
- **Contexto:** a skill `ds-privacy` manda manter o inventário (dado, finalidade, base legal, retenção, quem acessa)
  no checklist de PR, mas o repositório não tinha o arquivo. A política pública sozinha não serve ao jurídico.
- **Escolha:** criar o inventário com os dados de conta, Tarefas, financeiros, trilha/PII, sessão/segurança,
  preferências e backup; operadores B2/hospedagem; pendências do dono (base legal/RIPD/região/retenção da trilha).
- **Motivo:** fecha o checklist de privacidade sem inventar base legal (as pendências estão explícitas) e sem dado
  real; é documento interno, não a política pública.

### D373 — Checklist: 5.2a/5.2b, §5.3/5.5/5.8, §7.1 e P1–P16
- **Contexto:** o §7 ainda descrevia P1/P3/P5/P7/P9–P15 como recomendações em aberto, embora a DD-04 as tenha
  decidido; §5.3 falava de R1 "decisão do dono" e §5.5 de R15 "aceito, revisão de infra" — ambos decididos em
  DD-09/DD-10; a DD-11 não tinha item.
- **Escolha:** separar **5.2a** (texto versionado, `[x]`, evidência) de **5.2b** (revisão jurídica/RIPD/assinatura,
  `[ ]`, dono); §5.3 cita DD-09; §5.5 cita DD-10 (R15 dispensado); novo §5.8 com DD-11; §7.1 com o mapa DD-04..DD-11;
  P1–P15 prefixadas com "Decidida (DD-04)" e P16 nova para IA/Open Finance; §8.4/§8.11 e assinaturas alinhados.
- **Motivo:** o checklist precisa dizer a verdade sobre o que já foi decidido e o que falta **executar**; sem isso o
  release leria decisões fechadas como pendências abertas e a 5.2 como se nada tivesse sido entregue.

### D374 — Threat model e `SEGURANCA-LGPD`: registrar DD-09/DD-11 e a entrega do texto
- **Escolha:** §6 do threat model — item 1 (R1) marcado decidido pela DD-09 (Bearer em `localStorage` na 4.0,
  cookie `HttpOnly` + CSRF depois) e item 6 (IA/Open Finance) decidido pela DD-11; R1 atualizado com a DD-09;
  `SEGURANCA-LGPD` §5 aponta o texto entregue, o inventário e a pendência jurídica.
- **Motivo:** o threat model é a fonte de verdade de segurança do release e a §5.2 do checklist remete a ele; deixar
  "decisão do dono" aberto onde já há decisão contradiz o §7.1.

### D375 — Data, evidência e limites
- **Escolha:** `atualizado = "2 de dezembro de 2026"`; **7 testes Karma novos** (5 na política/termos, que fica com
  **7 casos**, e 2 na exclusão) e **469 Karma** no total (462 + 7); gate full (`bash scripts/verify-premium.sh`) e
  **nenhum** arquivo de backend, banco, migration, dependência, gate ou CI no diff. `--postgres` não se aplica.
- **Motivo:** registrar a revisão com data explícita e provar o texto por teste; a revisão jurídica/RIPD e a
  assinatura (5.2b/§11) não são substituídas por teste e continuam do dono.

## Correções da auditoria da F1-T15-web (rodada 1, 2026-12-02)

> **1 alto** (texto público prometia retenção que o sistema não cumpre) e médios de fidelidade/inventário/testes.
> Nenhum arquivo de backend/banco/migration; nenhum job novo. O texto público passou a ser **verdadeiro hoje**.

### D376 — [ALTO] Retenção fiel ao código: 6 meses só para a PII da trilha financeira
- **Contexto:** a política e `/excluir-conta` diziam "tentativas de login e registros de segurança: 6 meses". O
  código só expurga IP/UA da `auditoria_financeira` após 6 meses (DD-03/`ExpurgoPiiAuditoria`); `tentativas_login`
  não tem expurgo por idade (só `deleteByEmailIgnoreCase` na exclusão), `auditoria_admin` mantém IP/UA e apenas
  anonimiza o ator na exclusão, e `sessoes` só é revogada (as linhas caem pela cascata de `usuarios`).
- **Escolha:** reescrever a retenção pública: tentativas de login mantidas enquanto a conta existir e removidas por
  e-mail na exclusão; auditoria administrativa mantida enquanto a conta existir, com autoria anonimizada na
  exclusão e IP/UA até a F3-T07; sessões válidas até expirar/revogar e removidas na exclusão; **6 meses somente**
  para a PII da trilha financeira. O 5.2a fica aberto e o 5.2b lista `tentativas_login`/`auditoria_admin`/`sessoes`
  (R16/F3-T07) como pendência do dono. Nada de backend/job novo.
- **Motivo:** um prazo que o sistema não cumpre é informação falsa ao titular; como o expurgo do núcleo é decisão do
  dono (F3-T07/R16), o caminho seguro é o texto refletir o comportamento real, não inventar a rotina.

### D377 — B2 no presente × backup ainda não instalado; DPA/região/art. 33 na 5.2b
- **Escolha:** o texto passa a dizer "quando o backup externo estiver ativado" e "o conteúdo não é enviado em
  claro"; o 5.2a registra que descreve o desenho aprovado e a instalação é do dono. A 5.2b ganha **DPA/cláusulas
  contratuais**, **região/país** e **mecanismo do art. 33 da LGPD** como itens explícitos.
- **Motivo:** o script está versionado (F1-T14), mas nada foi instalado; afirmar o backup no presente seria promessa
  não cumprida. A transferência internacional exige base contratual/mecanismo e registro no RIPD.

### D378 — "30 dias remoto": suavizar a política e fixar o lifecycle como condição de release
- **Contexto:** a DD-10 fixa 14 dias local; o guia recomenda 30 remotos via lifecycle, mas o bucket ainda não existe.
- **Escolha:** a política diz "**até 30 dias, conforme o ciclo de vida configurado**"; o checklist §2.1/§5.5 fixa
  **lifecycle de 30 dias** (incluindo versões ocultas) como condição de release; inventário e guia apontam a
  confirmação. Nada de 30 dias como garantia antes da configuração.
- **Motivo:** mantém a transparência sem prometer um prazo que depende do bucket/lifecycle ainda não aplicado.

### D379 — Armazenamento local: token, perfil e preferências; risco de XSS
- **Escolha:** §2, §9 e §13 declaram que o navegador guarda token de sessão, nome/e-mail do perfil e preferências
  (tema, módulo e foco) até logout/expiração ou limpeza; o token é acessível ao JavaScript da origem e a proteção
  contra XSS (CSP/escape) é parte da segurança. O inventário ganhou a linha correspondente (R1/DD-08/DD-09).
- **Motivo:** a política só falava do hash no servidor e "armazenamento essencial" — omitia o token bruto e a PII de
  perfil no `localStorage`, que são dados pessoais e um vetor de XSS conhecido (R1).

### D380 — Inventário completo: idempotência, observação/snapshot, logs do Nginx, sessões e backup em claro
- **Escolha:** incluir `chaves_idempotencia` (hash + resposta JSON, 24 h), `observacao` (texto livre até 2.000) e o
  snapshot da trilha, `access.log`/`error.log`/`financas-access.log` (DD-07 pendente e residual R21), sessões
  expiradas/revogadas e o dump em claro residual na falha de cifra; qualificar a linha da trilha como **financeira**.
- **Motivo:** o inventário é a base do RIPD e precisa cobrir todo dado pessoal tratado, inclusive logs e resíduos
  operacionais; sem isso o 5.2a não tinha lastro.

### D381 — Exclusão assistida verificada, modal do Perfil e minimização no formulário
- **Escolha:** `/excluir-conta` e a política explicam que a página **orienta** (a exclusão é no app ou pelo suporte),
  com resposta ao **e-mail cadastrado**, **verificação de identidade**, prazo de **15 dias** e registro; o modal do
  Perfil cita os dados financeiros e a trilha do espaço; o formulário de lançamento ganhou o hint "não inclua dados
  sensíveis" ligado por `aria-describedby`.
- **Motivo:** evita prometer exclusão automática por uma página pública sem autenticação e fecha os gaps de
  transparência/minimização apontados.

### D382 — Testes e evidência da rodada
- **Escolha:** `legal.component.spec.ts` separa a retenção da trilha financeira da do núcleo, verifica o corpo do B2
  ("fora do Brasil", "cifrado", "não é enviado em claro"), o armazenamento local/XSS, a exclusão assistida e a
  ausência da promessa antiga; `excluir-conta.component.spec.ts` afirma **cada** dado removido; o modal do Perfil e
  o hint do formulário ganharam casos próprios. **4 testes novos** (2 da política/termos, 1 do Perfil e 1 do
  lançamento), **473 Karma** no total (469 + 4). Gate full e `npm test` registrados na entrega.
- **Motivo:** os testes existentes não podiam congelar a promessa falsa; os novos só aumentam a cobertura e provam
  o texto atual.
