# Spec F1-T09: Lançamento rápido (≤ 15 s)

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs `F1-T03-lancamentos.md`,
> `F1-T06-lista-de-lancamentos.md` e `F1-T08-resumo-financeiro.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-01) · parte `-web` concluída em 2026-12-01
  (entrega na §12, correções da revisão na §12.8); `-mobile` pendente
- **Data:** 2026-12-01 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T09 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** PRD §4 (Eficiência — tempo médio para registrar um lançamento ≤ 15 s), RF-030/RF-031
  (reuso da criação de receita/despesa), RNF-04 (WCAG 2.1 AA), RNF-09 (pt-BR) · **Regras:** RN-012,
  RN-070, RN-071, RN-100 · **ADRs:** 0002, 0003, 0004, 0007, 0011
- **Sub-tarefas:** `F1-T09-web` (organiza-ai-web, **concluída**) · `F1-T09-mobile` (organiza-ai,
  pendente — botão "+" na aba de Finanças)
- **Depende de:** F0-T03 (flag do módulo), F0-T08 (`campo-dinheiro`/`campo-data` e
  `traduzirErroApi`), F1-T01 (contas), F1-T02 (categorias), F1-T03 (criação de lançamento com
  `Idempotency-Key` e auditoria), F1-T06 (lista/consulta da tela)

## 1. Problema e objetivo

O PRD mede a eficiência do módulo pelo **tempo médio para registrar um lançamento ≤ 15 s**
(`docs/financas/PRD.md` §4). Hoje a tela `/financas/lancamentos` já cria receita/despesa com o
contrato completo da F1-T03, mas o caminho é o do formulário: a pessoa abre a tela, rola até o
formulário, escolhe tipo, confere a data, escolhe conta e categoria e só então digita descrição e
valor. Para o lançamento do dia a dia (um almoço, uma corrida, um salário), os campos que variam são
**descrição e valor**; os demais são quase sempre os mesmos da última vez.

**Objetivo (web):** entregar uma forma de **lançamento rápido** que **menos muda o existente**:
um atalho de teclado (`Alt+N`), um botão no cabeçalho e um link `?novo=1` na própria tela de
lançamentos preparam o formulário existente com os padrões do dia a dia e levam o foco direto à
descrição. A pessoa digita a descrição, o valor e pressiona **Enter** para salvar. A conta e a
categoria são lembradas **só em memória** (a última criação simples bem-sucedida), sem storage, sem
cálculo no cliente e sem contrato novo: o `POST /api/financas/lancamentos` da F1-T03 continua sendo a
única escrita, com `Idempotency-Key` e sem `versao` (criação). A transferência e o ajuste continuam no
formulário completo; o rápido oferece só receita/despesa.

## 2. Usuários e cenários

- **Ana (despesa do dia a dia):** está na tela de lançamentos, pressiona `Alt+N`, o formulário já
  está em despesa, com a data de hoje, a conta e a categoria da última vez; digita "Almoço", Tab,
  "42,90" e Enter — lançamento criado em poucos segundos.
- **Carlos (receita rápida):** usa o mesmo atalho, troca o tipo para Receita (o rápido só oferece
  receita/despesa) e mantém a categoria de receita lembrada.
- **Pessoa no primeiro uso:** ainda não há conta/categoria lembradas; o rápido usa a **única conta
  ativa** como padrão (quando existe) e deixa a categoria para escolher uma vez; a partir da
  primeira criação bem-sucedida, os padrões passam a ser lembrados.
- **Pessoa com conta/categoria arquivada:** o padrão lembrado que ficou arquivado (ou de natureza
  incompatível) é descartado e o campo fica vazio, em vez de enviar um valor que o servidor recusaria.
- **Pessoa que precisa de transferência/ajuste:** o rápido não os oferece; o botão "Usar formulário
  completo" devolve o seletor com os quatro tipos e o fluxo da F1-T04/F1-T07.
- **Pessoa que navega por teclado/leitor de tela:** o atalho não sequestra a digitação (é ignorado
  dentro de campos editáveis e com outros modificadores), o foco vai para a descrição e a dica do
  rápido é anunciada em `role="status"`.
- **Segurança/LGPD:** a conta/categoria lembradas ficam **só na memória do componente**; nada vai
  para `localStorage`/`sessionStorage`, a URL leva apenas `novo=1` (sem valor financeiro) e o 401
  descarta formulário, memória e chave (W4).
- **Desenvolvedor:** nenhum endpoint, DTO, migration ou dependência nova; o rápido reusa o serviço
  `LancamentoFinanceiroService.criar` e o formulário/validações existentes.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-090.1 | Na tela `/financas/lancamentos`, `Alt+N` prepara o lançamento rápido; o mesmo preparo tem um botão "Lançamento rápido" no cabeçalho (descoberta). O atalho é ignorado em campos editáveis, com `Ctrl`/`Meta`/`Shift`/repique ou evento já tratado, **na edição e em rascunho de transferência/ajuste**, com operação em voo ou com o diálogo de histórico aberto — e só consome o evento quando realmente prepara o rápido | Must |
| RF-090.2 | `/financas/lancamentos?novo=1` abre a tela já com o lançamento rápido preparado (link direto), e a URL é canonicalizada sem `novo` depois de aplicado; o parâmetro é lido só na abertura (`ngOnInit`) e **não** se aplica sobre um rascunho já digitado (carga lenta/erro + retry) | Must |
| RF-090.3 | O rápido prepara o formulário existente com `tipo=DESPESA`, data de hoje (`dataHojeApi`, o mesmo padrão da tela), `pago=false`/`pagoEm=null`, descrição/valor/observação vazios | Must |
| RF-090.4 | Conta padrão: a última conta usada em uma criação simples bem-sucedida, se ainda estiver ativa; senão, a única conta ativa; senão, vazia | Must |
| RF-090.5 | Categoria padrão: a última categoria da mesma natureza (despesa no rápido) usada em criação simples bem-sucedida, se ainda estiver ativa e da natureza do tipo; senão, vazia. Trocar o tipo no rápido (despesa ↔ receita) limpa a categoria incompatível e **reaplica a lembrada da nova natureza** quando o campo ficou vazio | Must |
| RF-090.6 | O foco vai para a descrição; o formulário é o mesmo (`ngSubmit`), então **Enter** salva quando os campos válidos estão preenchidos; inválido, marca e foca o primeiro campo com erro (ordem da F1-T03) | Must |
| RF-090.7 | Enquanto o rápido está ativo, o seletor de tipo oferece só Receita/Despesa; "Usar formulário completo" sai do rápido e devolve os quatro tipos (transferência/ajuste) | Must |
| RF-090.8 | A criação reusa `POST /api/financas/lancamentos`, `Idempotency-Key` por envio (reuso na retentativa do mesmo payload e renovação quando muda) e o tratamento de 401/409/404/422/429 da tela | Must |
| RF-090.9 | 401 descarta formulário, chave, conta/categoria lembradas e o estado do rápido; nada de valor financeiro em storage (W4) | Must |
| RF-090.10 | Nenhum cálculo no cliente (sinal vem do tipo, centavos inteiros); nenhuma rota/tela de Tarefas/Admin/shell muda; sem backend, migration ou dependência | Must |
| RF-090.11 | A tela anuncia o atalho e a dica do rápido em `role="status"`, com foco visível e sem capturar a digitação normal | Must |

> **Nota de rastreabilidade:** o PRD não tem um RF específico para o atalho; a métrica de eficiência é o
> §4 do PRD e a criação de receita/despesa é a RF-030/RF-031. Os IDs `RF-090.x` são requisitos de UI
> desta sub-tarefa (web), não um RF novo do produto.

## 4. Regras de negócio

- **Reuso integral da F1-T03:** o rápido não é um recurso novo nem um segundo formulário; ele apenas
  posiciona o formulário existente. O corpo enviado é o mesmo (`tipo`, `descricao`, `valorCentavos`,
  `data`, `pagoEm`, `contaId`, `categoriaId`, `observacao`), sem `moeda` (vem da conta), sem
  `espacoId`/usuário e sem `versao` (criação). A autoridade das regras continua no servidor.
- **RN-012:** o valor é sempre positivo em centavos e o sinal de exibição vem do tipo; o rápido
  nasce em despesa, mas aceita receita no seletor restrito.
- **RN-070/RN-071:** a categoria precisa ser da natureza do tipo. O padrão lembrado só é reaplicado
  se a categoria ainda existir, estiver ativa e for da natureza do tipo; trocar o tipo limpa a
  categoria incompatível (comportamento existente da tela) e, **no rápido**, aplica a categoria
  lembrada da nova natureza quando o campo ficou vazio (D269).
- **RN-100:** a `Idempotency-Key` continua sendo gerada por envio e reusada na retentativa do mesmo
  payload; o rápido não cria uma chave nova nem envia a chave na URL.
- **Pago/pendente:** o padrão é **pendente** (`pago=false`, `pagoEm=null`), igual ao checkbox "Já foi
  pago" desmarcado da tela. O rápido não presume pagamento; marcar "Já foi pago" preenche a data com
  a data do lançamento (ou hoje) pelo comportamento existente. Isso evita que um lançamento rápido
  mova o saldo realizado sem a pessoa confirmar o pagamento.
- **Data:** o padrão é o **hoje do dispositivo** (`dataHojeApi`), exatamente como o formulário atual;
  o rápido não cria uma segunda fonte de data nem chama o servidor para isso. A data é editável e o
  servidor valida o calendário. Alinhar o padrão ao `hoje` do fuso do espaço é uma decisão da
  F1-T10/owner (hoje o formulário completo tem o mesmo comportamento).
- **Transferência e ajuste fora do rápido:** o rápido cria só receita/despesa. Enquanto ativo, o
  seletor de tipo não oferece `TRANSFERENCIA`/`AJUSTE`; "Usar formulário completo" restaura as
  opções e o fluxo normal (F1-T04/F1-T07), sem perder o que já foi digitado.
- **Rascunho do formulário:** fora de edição, o rápido substitui o conteúdo do formulário de **criação
  simples** (descrição, valor, observação e seleções) como um "novo lançamento". Para não descartar
  digitação por acidente, o atalho é ignorado na edição e **quando o formulário está em rascunho de
  transferência/ajuste** (o rápido não os oferece — o rascunho é preservado e o evento não é
  consumido), e o preparo do `?novo=1` é descartado se o formulário já foi digitado antes da primeira
  carga terminar (D269). Fora isso, o atalho e o link são ações explícitas; o botão "Lançamento
  rápido" segue a mesma regra.
- **Memória, não storage:** a conta/categoria lembradas vivem em campos do componente e são
  atualizadas **somente após uma criação simples bem-sucedida**. Não vão para
  `localStorage`/`sessionStorage`/URL/cookies; o 401 limpa a memória, o formulário e a chave (W4).
  Recarregar a página perde os padrões (a lista do servidor continua sendo a fonte da verdade).
- **Sem cálculo:** o cliente não soma, subtrai, converte moeda nem arredonda; só coleta centavos
  inteiros e formata o preview com `formatarCentavos` (F0-T08).
- **Nenhuma mudança de contrato:** a API, os DTOs, as rotas, a flag e o rate limit ficam como na
  F1-T03/F1-T06. O `?novo=1` é estado de UI e não chega à API.

## 5. Fora de escopo

- **`-mobile`:** o botão "+" na aba de Finanças e o fluxo equivalente no app (`organiza-ai`) ficam
  para a `F1-T09-mobile`, usando esta spec e a §12 como referência de comportamento.
- **Atalho global fora de Finanças:** o shell, o seletor de módulo e a bottom nav de Tarefas não
  mudam; o atalho vive na tela de lançamentos. Um atalho global do módulo Finanças (via
  `app-financas-nav`) fica para a F1-T10/owner se o produto quiser.
- **Modal/diálogo compacto e botão flutuante:** avaliados e descartados nesta parte (D263); um
  modal exigiria duplicar formulário/validação/idempotência/foco e aumentaria o risco de regressão.
- **Medição de tempo/telemetria:** a meta de 15 s é verificável pelo fluxo documentado (poucos
  campos, defaults, foco e Enter), não por um cronômetro em teste de unidade nem por telemetria
  nova (privacidade/LGPD).
- **Data do servidor, recorrência, parcelamento, anexos, tags, rateio, cartão/fatura:** F2/F3; o
  rápido é um atalho para a criação simples da F1-T03.
- **Backend, migration, DTO, endpoint, dependência, ADR ou mudança de CI/gate:** nenhum.

## 6. Critérios de aceite

- [ ] **CA-web-1** — `Alt+N` na tela prepara o rápido: tipo despesa, data de hoje, pendente,
  descrição/valor vazios, foco na descrição e dica anunciada; nada é enviado ao servidor até o submit.
- [ ] **CA-web-2** — `?novo=1` abre a tela com o rápido preparado e a URL é canonicalizada sem
  `novo`; `novo` com valor diferente de `1` não ativa o rápido; se a pessoa já digitou antes da
  primeira carga concluir, o preparo é descartado sem resetar o rascunho.
- [ ] **CA-web-3** — conta/categoria padrão vêm da última criação simples bem-sucedida (só ativas e
  da natureza), com fallback para a única conta ativa; sem padrão válido, o campo fica vazio e a
  validação existente pede a escolha.
- [ ] **CA-web-4** — o atalho é ignorado em `input`/`textarea`/`select`/`contenteditable`, com
  `Ctrl`/`Meta`/`Shift`/repique ou evento já tratado, na edição e em rascunho de
  transferência/ajuste, com operação em voo e com o histórico aberto; a digitação normal (inclusive
  `Option+N` em campo de texto) não é capturada e o evento só é consumido quando o rápido age.
- [ ] **CA-web-5** — Enter no formulário envia; inválido, não envia e foca descrição → valor →
  conta → categoria, como a F1-T03; o envio bem-sucedido mostra "Lançamento criado." e recarrega.
- [ ] **CA-web-6** — enquanto o rápido está ativo, o seletor oferece só Receita/Despesa; "Usar
  formulário completo" restaura transferência/ajuste e leva o foco ao seletor.
- [ ] **CA-web-7** — a `Idempotency-Key` é reusada na retentativa do mesmo payload e renovada após
  sucesso ou alteração; o rápido não envia `versao` nem `moeda`.
- [ ] **CA-web-8** — 401 limpa formulário, chave, memória e estado do rápido; nenhum valor financeiro
  vai para `localStorage`/`sessionStorage` (W4).
- [ ] **CA-web-9** — nenhuma rota, tela, serviço ou teste de Tarefas/Admin/shell muda; a suíte
  existente continua verde e nenhum teste é enfraquecido.
- [ ] **CA-web-10** — nenhum arquivo de backend/migration/dependência é alterado; o contrato da API
  e a flag continuam iguais.

## 7. Requisitos não-funcionais

- **Segurança/W4:** nenhum valor financeiro em storage, URL, cookie ou log; a URL do rápido leva só
  `novo=1`; a conta/categoria lembradas são ids em memória do componente, limpos no 401 e ao
  destruir; o 401 já é tratado pelo `authInterceptor` e a tela reforça (defesa em profundidade).
- **Autorização:** inalterada — a escrita continua sob `/api/financas/**`, Bearer, guard da flag,
  espaço da sessão e RLS no servidor; o cliente não envia espaço/usuário.
- **Acessibilidade (WCAG 2.1 AA):** foco imediato na descrição, dica em `role="status"`, foco
  visível, Enter submete, atalho não captura digitação (ignora campos editáveis e modificadores
  extras), "Usar formulário completo" é um botão real com foco no seletor. Nenhum `innerHTML`.
- **Performance:** nenhuma chamada nova; o rápido só altera estado local e reusa a carga da tela
  (contas/categorias já carregadas). O custo é o mesmo `POST` da criação simples.
- **Compatibilidade:** sem mudança de contrato/API/flag; Tarefas/Admin/shell intactos; a tela de
  lançamentos e as rotas continuam com o comportamento da F1-T06/F1-T07.
- **Idioma/formatação:** textos em pt-BR, datas `dd/mm/aaaa` e valores `R$ 1.234,56` pelos
  formatadores existentes; centavos inteiros, sem `float`.

## 8. Contrato

**Não há contrato novo.** A escrita é a mesma da F1-T03:

| Método | Rota | Request | Response |
|---|---|---|---|
| POST | `/api/financas/lancamentos` | `LancamentoFinanceiroCriacao` + header `Idempotency-Key` | 201 `LancamentoFinanceiro` |

O rápido envia somente `tipo`, `descricao`, `valorCentavos`, `data`, `pagoEm`, `contaId`,
`categoriaId` e `observacao` (observação vazia vira `null`), sem `moeda`, sem `versao`, sem ids de
espaço/usuário. `?novo=1` é um parâmetro de UI da SPA, não da API: não é enviado ao servidor e é
removido da URL pela canonicalização dos filtros (F1-T06/D196). Erros seguem o Problem Details da
tela (`message`, `code`, `errors[]` → campos) e o 401 limpa o estado (W4).

## 9. Impacto por camada

- **Web (`-web`, esta sub-tarefa):**
  - `pages/lancamentos/lancamentos.component.ts`: estado `entradaRapida`, leitura de `?novo=1` no
    `ngOnInit` com aplicação após a primeira carga, atalho `Alt+N` em `document:keydown`, defaults
    (despesa/data hoje/pendente), memória de conta/categoria da última criação simples, foco na
    descrição (setter de `ViewChild`), restrição de tipos e saída para o formulário completo,
    limpeza no 401/reset. Reusa validação, foco de erro, idempotência e `traduzirErroApi`.
  - `pages/lancamentos/lancamentos.component.html`: dica do rápido em `role="status"` com o botão
    "Usar formulário completo", botão "Lançamento rápido" no cabeçalho (com `aria-keyshortcuts`) e
    menção ao atalho no texto da página.
  - **Sem** serviço, modelo, rota, backend, migration ou dependência nova.
- **Mobile (`-mobile`, pendente):** botão "+" na aba de Finanças e o mesmo fluxo no app, em outro
  repositório; esta spec e a §12 são a referência.
- **Skills:** `ds-frontend` + `organiza-financas-web`; `ds-testing`; `ds-privacy`/`ds-security` no
  diff (W4/atalho).
- **Threat model:** coberto pelo geral (F0-T09) e pelo W4 — nenhum storage novo, nenhum dado
  financeiro em URL/log, nenhuma superfície de API nova.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| `?novo=1` prepara o rápido e canonicaliza a URL sem `novo` | Componente | Karma/Jasmine | RF-090.2/CA-web-2 |
| `Alt+N` prepara o rápido com defaults e foco na descrição | Componente | Karma/Jasmine | RF-090.1/3/6 |
| Atalho ignorado em campo editável, com modificador, em edição e com histórico aberto | Componente | Karma/Jasmine | RF-090.1/CA-web-4 |
| Conta/categoria lembradas após criação simples; fallback de conta única; arquivada/incompatível descartada | Componente | Karma/Jasmine | RF-090.4/5/CA-web-3 |
| Trocar o tipo no rápido reaplica a categoria lembrada da nova natureza (despesa ↔ receita) | Componente | Karma/Jasmine | RF-090.5 |
| Atalho e botão preservam o rascunho de transferência/ajuste e não consomem o evento quando recusam | Componente | Karma/Jasmine | RF-090.1/D269 |
| `?novo=1` descartado (sem reset/foco) quando a pessoa já digitou antes da primeira carga | Componente | Karma/Jasmine | RF-090.2/D269 |
| Botão "Lançamento rápido" na tela prepara e fica desabilitado quando a ação seria recusada | Componente | Karma/Jasmine | RF-090.1 |
| Tipos restritos a receita/despesa no rápido e retorno ao completo | Componente | Karma/Jasmine | RF-090.7/CA-web-6 |
| Validação/foco (descrição → valor) e Enter salvando com os defaults | Componente | Karma/Jasmine | RF-090.6/CA-web-5 |
| Reuso/renovação da `Idempotency-Key` no rápido | Componente | Karma/Jasmine | RN-100/CA-web-7 |
| 401 limpa formulário, chave, memória e estado do rápido; storage vazio | Componente | Karma/Jasmine | W4/CA-web-8 |
| Fluxo normal pós-salvamento (reset, foco no título, seletor completo) sem regressão | Componente | Karma/Jasmine | CA-web-5/9 |
| Suíte existente (Tarefas/Admin/Finanças) verde | Repo | Karma/Jasmine | CA-web-9 |

Sem teste de tempo/cronômetro: a meta ≤ 15 s é verificada pelo fluxo (2 campos + Enter) e pela
ausência de passos extras, não por medição em teste de unidade.

## 11. Questões em aberto

Nenhuma. As escolhas foram fechadas no modo autônomo (D263–D268 em `docs/auto/DECISOES-F1.md`):
forma (a) atalho + `?novo=1` reusando o formulário (D263); defaults/memória e pago/pendente (D264);
escopo do rápido só receita/despesa e saída para o completo (D265); acessibilidade/atalho (D266);
idempotência/401/W4 (D267); evidência e pendências (D268).

## 12. Entrega da parte `-web` (F1-T09-web, 2026-12-01)

### 12.1 O que foi entregue

- **Forma escolhida (D263):** o rápido é o **próprio formulário da tela de lançamentos**, preparado
  por `Alt+N`, pelo botão "Lançamento rápido" ou pelo link `?novo=1`. Não há modal, botão flutuante,
  rota, serviço ou endpoint novo; a tela de Tarefas/shell/nav não muda.
- **Atalho e link:** `Alt+N` (tecla física `N`, sem `Ctrl`/`Meta`/`Shift`/repique) prepara o rápido;
  é ignorado dentro de `input`/`textarea`/`select`/`contenteditable`, na edição e em **rascunho de
  transferência/ajuste**, com operação em voo e com o diálogo de histórico aberto — e só consome o
  evento quando realmente prepara o rápido. `?novo=1` prepara o rápido na abertura e a URL é
  canonicalizada sem `novo` (a normalização de filtros da F1-T06 já remove chaves desconhecidas). Um
  botão "Lançamento rápido" no cabeçalho da tela oferece o mesmo preparo, desabilitado quando a ação
  seria recusada (§12.8).
- **Defaults (D264):** despesa, data de hoje (`dataHojeApi`), pendente (`pago=false`/`pagoEm=null`),
  descrição/valor/observação vazios, conta/categoria da última criação simples bem-sucedida — só se
  ainda estiverem ativas e a categoria for da natureza do tipo; fallback para a única conta ativa;
  sem padrão válido, o campo fica vazio. A memória é do componente (nunca storage) e é atualizada só
  no sucesso da criação simples.
- **Fluxo ≤ 15 s:** `Alt+N` → digitar a descrição → Tab → digitar o valor → Enter. O foco vai para a
  descrição (setter de `ViewChild`, funciona também quando o link chega antes da view), o preview do
  valor e o Enter usam o `ngSubmit` existente; inválido, a tela marca e foca o primeiro campo com
  erro, como a F1-T03.
- **Escopo do rápido (D265):** enquanto ativo, o seletor de tipo oferece só Receita/Despesa;
  "Usar formulário completo" sai do rápido, restaura transferência/ajuste e leva o foco ao seletor,
  sem perder o que foi digitado.
- **Acessibilidade (D266):** dica do rápido em `role="status"` com o botão "Usar formulário
  completo", menção ao atalho no texto da página, foco imediato/visível e nenhum sequestro da
  digitação normal.
- **Reuso (D267):** `LancamentoFinanceiroService.criar` com `Idempotency-Key` por envio (reuso na
  retentativa do mesmo payload, renovação após sucesso/alteração), validação da borda, foco de erro,
  `traduzirErroApi`, 401/W4, 409/404/422/429 como a tela; nenhum cálculo no cliente.
- **Sem backend, migration, DTO, dependência, ADR ou mudança de CI/gate; a flag continua `false`
  por padrão.**

### 12.2 Critérios de aceite desta sub-tarefa

- [x] **CA-web-1/2** — `Alt+N` e `?novo=1` preparam o rápido com defaults, foco e dica; `novo`
  diferente de `1` não ativa e a URL é canonicalizada sem `novo`.
- [x] **CA-web-3** — conta/categoria lembradas da última criação simples, fallback de conta única,
  descarte de arquivada/incompatível e campo vazio sem padrão válido.
- [x] **CA-web-4** — atalho ignorado em campo editável, com modificador, na edição e em rascunho de
  transferência/ajuste, com operação em voo e com o histórico aberto.
- [x] **CA-web-5** — Enter envia; inválido foca descrição → valor; sucesso mostra "Lançamento
  criado.", recarrega e volta ao estado normal (foco no título do formulário).
- [x] **CA-web-6** — tipos restritos no rápido e "Usar formulário completo" devolvendo os quatro.
- [x] **CA-web-7** — `Idempotency-Key` reusada/renovada; sem `versao`/`moeda` no corpo.
- [x] **CA-web-8** — 401 limpa formulário/chave/memória/estado e nada vai ao storage.
- [x] **CA-web-9/10** — suíte existente verde; nenhum arquivo de Tarefas/Admin/shell/backend ou
  dependência alterado.

### 12.3 Execução real (2026-12-01)

- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): backend
  **559 H2** (0 falhas/erros/skips; nenhum arquivo de backend alterado) + `package` + `tsc`/build
  Angular + **444 Karma** (0 falhas).
- **10 testes frontend novos** no describe `lançamento rápido (F1-T09-web)`; nenhum teste existente
  foi alterado para baixo. Comparação: **434 Karma** antes (F1-T08-web) → **444** agora.
- `--postgres` **não se aplica** (nenhuma alteração de backend/banco/migration).

### 12.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D263–D268: forma (a) atalho + `?novo=1` reusando o formulário (D263);
defaults/memória e pago/pendente (D264); escopo só receita/despesa e saída para o completo (D265);
acessibilidade/atalho (D266); idempotência/401/W4 (D267); evidência e pendências (D268). A rodada 1
acrescenta D269 (categoria por natureza, rascunho preservado, `preventDefault` condicional e `?novo=1`
sem reset) e D270 (evidência: 6 testes, 450 Karma).

### 12.5 Pendências desta parte

- **`-mobile`:** botão "+" na aba de Finanças e o fluxo equivalente no app (`organiza-ai`), usando
  esta §12 como referência.
- **Atalho global de Finanças:** se o produto quiser `Alt+N` fora da tela de lançamentos, a entrada
  é o `app-financas-nav` (F1-T10/owner); o shell/seletor/bottom nav de Tarefas não é tocado.
- **Data do servidor no rápido:** o padrão continua o `hoje` do dispositivo, como o formulário
  completo (F1-T03); alinhar ao `hoje` do fuso do espaço é uma decisão da F1-T10/owner.
- **Flag em produção:** continua desligada por padrão até a `F1-T07-mobile` (D231/D241).
- **`?novo=1` só na abertura:** o parâmetro é lido uma única vez no `ngOnInit`; navegar para a mesma
  rota com `?novo=1` com a tela já montada (ou voltar pelo histórico) não reaplica o preparo. O botão
  "Lançamento rápido" no cabeçalho cobre a descoberta e o uso repetido sem recarregar (D269).

### 12.6 Revisão

A revisão por `reviewer`/`security-auditor` **não foi executada dentro do executor** (limite de
profundidade de subagentes = 1); o orquestrador do modo Desktop chama os dois depois da entrega. O
veredito final fica em `.auto/revisao.md`.

**Rodada 1 (2026-12-01):** `reviewer` aprovou com ressalvas (2 médios: categoria de receita lembrada
nunca aplicada e atalho descartando rascunho de transferência/ajuste) e o `security-auditor` não teve
achado bloqueante/alto/médio (2 baixos: `preventDefault` antes dos guards e `?novo=1` sobre rascunho).
Todas as correções estão na §12.8, com decisões em D269/D270.

### 12.7 Gate final do executor

- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): backend
  **559 H2** inalterado (0 falhas/erros/skips) + `package` + `tsc`/build + **444 Karma** (434 + 10,
  0 falhas); `--postgres` não se aplica. O número final, depois da §12.8, está na §12.8.3.
- O build Angular mantém o aviso de budget inicial (663,35 kB > 650 kB) já existente no baseline; o
  diff é todo do chunk lazy de Finanças (`financas-routes`, ~188 kB) e o gate considera o aviso
  não bloqueante.
- Comparação: **434 Karma** antes desta parte (F1-T08-web) → **444** agora; nenhum teste existente
  enfraquecido, Tarefas/Admin/shell sem alteração e nenhuma migration.

### 12.8 Rodada 1 de correções (reviewer + security-auditor, 2026-12-01)

#### 12.8.1 O que mudou

1. **Categoria de receita lembrada (médio, RF-090.5):** o handler de `tipo.valueChanges` deixou de
   só limpar a categoria incompatível. Em `aplicarCategoriaDoTipo`, quando o campo fica vazio e o
   formulário está no rápido (sem edição), a categoria lembrada **da nova natureza** é aplicada —
   despesa → receita aplica a de receita, e a volta reaplica a de despesa. O formulário completo
   continua sem reaplicar padrão (D269).
2. **Rascunho de transferência/ajuste preservado (médio-baixo, RF-090.1/CA-web-4):** `iniciarLancamentoRapido`
   passou a recusar o preparo quando o formulário está em rascunho de `TRANSFERENCIA`/`AJUSTE`
   (`ehTransferencia`/`ehAjuste`), além da edição, operação em voo e histórico aberto. O atalho, o
   botão e a spec/PROGRESS/ROADMAP/D266 falam a mesma língua: "ignorado na edição e em rascunho de
   transferência/ajuste". O teste do atalho foi reescrito para provar a preservação (e o rascunho de
   criação simples continua sendo substituído, como no D263).
3. **`preventDefault` só quando age (security B1):** `iniciarLancamentoRapido(): boolean` devolve
   `false` quando a ação é recusada e o handler só consome o evento nesse retorno — o atalho do
   navegador/leitor de tela não é mais bloqueado em edição/rascunho. O `historicoAberto` passou para
   dentro do preparo (o handler ficou puro e testável).
4. **`?novo=1` não apaga rascunho (security B2):** o preparo pendente só é aplicado se o formulário
   estiver pristine/fora de edição; se já houve digitação (carga lenta/erro + retry), ele é
   descartado **sem resetar** e sem roubar o foco. O pendente também é limpo no `concluirSalvamento`.
5. **Affordance visível (reviewer #3):** botão "Lançamento rápido" em `page-actions`, com
   `aria-keyshortcuts="Alt+N"`, desabilitado por `!lancamentoRapidoDisponivel` (operação, edição,
   rascunho de transferência/ajuste ou histórico aberto). O `?novo=1` continua como deep link.
6. **Nits:** "Usar formulário completo" desabilitado com `acoesBloqueadas`; o `?novo=1` só é lido no
   `ngOnInit` (§12.5).
7. **W4/O3:** a F1-T09 entrou na evidência do `W4` do `THREAT-MODEL.md` (memória de conta/categoria só
   no componente, 401 limpa, nenhum storage).
8. **Cobertura (reviewer #5):** 6 testes novos — troca de natureza reaplicando a categoria de cada
   uma; memória de categoria de outra natureza não aplicada; rascunho de transferência/ajuste
   preservado com o evento não consumido; botão da tela (clique/estado); `?novo=1` descartado sobre
   rascunho depois de carga com erro; chave mantida no 5xx e renovada depois do 401 — mais o teste do
   atalho ampliado com `Meta`/`Shift`/repique/`defaultPrevented` e alvos `select`/`textarea`/
   `contenteditable`.

#### 12.8.2 Decisões

D269 (comportamento do rápido na rodada 1) e D270 (evidência da rodada 1), em
`docs/auto/DECISOES-F1.md`.

#### 12.8.3 Execução real (2026-12-01, rodada 1)

- Suíte do componente: **118 Karma** verdes (`lancamentos.component.spec.ts`), incluindo os 6 testes
  novos e o teste do atalho ampliado.
- `bash scripts/verify-premium.sh` **full verde**: backend **559 H2** inalterado (0 falhas/erros/skips,
  nenhum arquivo de backend tocado) + `package` + `tsc`/build + **450 Karma** (444 + 6, 0 falhas).
- `--postgres` **não se aplica** (nenhuma alteração de backend/banco/migration).
- Nenhum teste existente foi enfraquecido: o único ajuste foi o cenário que fixava o descarte do
  rascunho de transferência, reescrito para o comportamento correto (preservar) e coberto por um
  teste próprio de rascunho de criação simples sendo substituído.

### 12.9 Verificação final (rodada 2) e ajustes pós-revisão (2026-12-01)

- **`reviewer`, verificação final — APROVADO.** Os 2 médios e os baixos B1/B2 estão fechados com teste
  nomeado; sem bloqueante/alto/médio remanescente.
- **Nits aplicados nesta verificação:** o teste do atalho passou a exigir `defaultPrevented === true`
  quando o rápido age (prova positiva do CA-web-4); `sairDoLancamentoRapido` limpa o
  `preparoRapidoPendente` (uma saída explícita não reabre o rápido numa recarga posterior); a dica do
  rápido ficou neutra ("tipo, data de hoje e pendente já preenchidos") para não dizer "despesa" quando
  a pessoa troca para Receita; o CA-web-2 passou a citar o descarte sem reset sobre rascunho digitado.
- **Gate final do orquestrador:** `bash scripts/verify-premium.sh` **full verde** (backend **559 H2** +
  `package` + `tsc`/build + **450 Karma**, 0 falhas); `--postgres` não se aplica. A contagem de Karma
  não muda (ajuste de asserção, sem teste novo).
