# E2E de tela do web — módulo Finanças (4.0)

> **Dono:** dono do produto/QA · **Criado na F1-T10-web (2026-12-01, modo autônomo)** · **Complementa:**
> `docs/financas/CHECKLIST-RELEASE-4.0.md` §8 e a spec `docs/specs/F1-T10-e2e-e-release.md` §13.
>
> Este roteiro cobre **o que só o navegador e o leitor de tela provam**: renderização/CSS, foco visível,
> anúncios de leitor de tela, o 401 real com o `authInterceptor`, CORS/headers no DevTools, histórico do
> navegador e comportamento no aparelho. O fluxo funcional com o contrato HTTP já é automatizado por
> `frontend/src/app/financas/financas-mvp.e2e.spec.ts` (Karma + `HttpTestingController`); os itens aqui **não**
> substituem aquele teste — eles cobrem o que ele não consegue provar. Nada neste documento aplica migration,
> faz deploy ou liga a flag em produção.

## 1. Pré-condições

- Branch/commit em teste anotado no §7 (nunca validar um commit diferente do que vai para o release).
- Backend local com a flag **ligada no ensaio**: `MODULOS_FINANCAS_HABILITADO=true` (produção continua
  `false` até a decisão do dono — checklist §4).
- Frontend local (`cd frontend && npm start -- --port 4200`) apontando para o backend local; sem dado real:
  conta de ensaio com e-mail `@demo.invalid`.
- **Build de produção da release:** o build `production` usa a **mesma origem** (`/api`, ver
  `frontend/src/app/services/api.config.ts`), então é servido **no host de ensaio** (Nginx do ensaio → backend de
  ensaio), **nunca** no domínio nem contra a API de produção. O W19 é **inspeção de configuração/somente leitura**
  (conferir a flag e o 404 uniforme no ensaio): a flag de produção não é ligada, desligada nem testada por este
  roteiro.
- Navegador Chromium atual (e, na rodada de acessibilidade, Safari/Firefox) e um leitor de tela
  (VoiceOver no macOS ou NVDA no Windows).
- Duas abas da mesma sessão (para o teste de logout/401) e o DevTools aberto em **Application → Storage** e
  **Network**.
- Uma conta de ensaio **nova** (o espaço e as 36 categorias padrão são criados no primeiro acesso). Se quiser
  repetir do zero, use outra conta de ensaio; não apague dado de produção.

## 2. O que já está automatizado (não repetir como se fosse manual)

| Cobertura | Evidência automatizada |
|---|---|
| `/financas` abre Contas; nav na ordem Resumo/Contas/Lançamentos/Categorias; carga, vazio, erro/retry e vazio final | `financas-mvp.e2e.spec.ts` — cenário 1 |
| Flag desligada protege `/financas` e redireciona para `/home`; o wiring real de `app.routes.ts` (`loadChildren` + `financasGuard`) é conferido | `financas-mvp.e2e.spec.ts` — cenário 2 e `financas.routes.spec.ts` |
| Conta: criar (corpo + `Idempotency-Key`), arquivar, excluir com confirmação e foco no "Confirmar" | `financas-mvp.e2e.spec.ts` — cenário 3 |
| Categoria: criar; lançamento: lista com sinais, transferência consolidada e ajuste | `financas-mvp.e2e.spec.ts` — cenários 4 e 5 |
| Transferência e ajuste criados pelo formulário (corpo, `Idempotency-Key`, sem categoria) | `financas-mvp.e2e.spec.ts` — cenário 5 |
| Histórico (antes/depois, autor), `Escape` fechando e devolvendo o foco; `Alt+N`; `?novo=1` só com `1`; salvar | `financas-mvp.e2e.spec.ts` — cenários 4 e 6 |
| Trap de `Tab` no diálogo do histórico (título/foco externo contam como "antes do primeiro") | `lancamentos.component.spec.ts` — "trata o título e o foco externo como antes do primeiro no trap de Tab" |
| Lote `MARCAR_PAGO` (corpo) e 401 limpando listas/filtros/seleção sem gravar em storage (W4) | `financas-mvp.e2e.spec.ts` — cenário 7 |
| Saldos e resumo exibindo exatamente os valores do servidor, arquivadas em bloco próprio e link do mês com `de`/`ate` | `financas-mvp.e2e.spec.ts` — cenário 8 |
| Foco no erro/retry/título do resumo e filtros de `[queryParams]` estáveis (dívidas da F1-T08 fechadas) | `resumo.component.spec.ts` |

O que **continua manual** (é o objeto deste roteiro): renderização real e responsividade, foco visível,
leitor de tela, 401 real com redirecionamento/limpeza do interceptor, CORS/headers e inspeção de rede,
histórico do navegador, ausência de dado financeiro no storage do navegador de verdade e o build de produção.

## 3. Roteiro funcional no navegador (marcar `[x]` com evidência)

> Use o "hoje" do servidor (o resumo mostra a data do fuso do espaço). Anote a data real da execução no §7;
> os passos com data (05/11, 10/11 etc.) servem de exemplo e podem ser deslocados para o mês corrente, desde
> que as somas conferidas no §4 sejam ajustadas.

### 3.1 Entrada e contas

- [ ] **W1. Entrada do módulo.** Entrar com a conta de ensaio e abrir **Finanças**. Confirmar: `/financas`
  abre **Contas** (D27); a sub-nav mostra **Resumo, Contas, Lançamentos, Categorias**, com **Resumo** primeiro
  (D257) e o item atual com `aria-current="page"`; o título "Contas" é o `h1`. **Não** implementar/alterar a
  decisão de entrada (P3): registrar se o produto quiser abrir no resumo.
- [ ] **W2. Carga e vazio.** Recarregar: aparece "Carregando contas…" e "Carregando saldos…" antes dos dados;
  conta nova mostra "Nenhuma conta ainda" e totais `R$ 0,00` sem inventar número.
- [ ] **W3. Criar contas.** Criar **Corrente** (saldo inicial `1.000,00`, 01/11), **Poupança** (`0,00`) e
  **Cartão** (`50,00`). Conferir no DevTools → Network que cada `POST /api/financas/contas` leva
  `Idempotency-Key` (UUID) e o corpo com `saldoInicialCentavos`/`dataSaldoInicial`; a resposta é `201` com a
  conta criada. A lista e os totais vêm do servidor (não somar à mão).
- [ ] **W4. Erro de carga e retry.** Com o DevTools em modo offline (ou parando o backend), clicar
  **Atualizar**: a lista mostra "Não foi possível carregar as contas." com **Tentar novamente**; religar e
  repetir → a lista volta. O **foco** depois do erro/retry de **Contas** é dívida conhecida: a tela de contas
  não devolve o foco (só o resumo foi corrigido na F1-T10-web, ver §6 e checklist §8.11). Registrar **onde** o
  foco parou e **não** tratar como regressão desta parte.
- [ ] **W5. Arquivo/exclusão de conta.** Arquivar **Cartão**: ele sai das ativas, entra em "Arquivadas" e o
  total padrão **deixa de incluir** o saldo do cartão (RN-015) — o valor dele passa a aparecer só no bloco de
  arquivadas; reabrir **Saldos** com "Incluir contas arquivadas no saldo" e conferir o bloco separado. O cartão
  **permanece arquivado até o W15** (o §4 depende disso). Excluir uma conta **nova e descartável**, criada só
  para o teste (ex.: "Carteira", `0,00`): `204` e a linha some; se ela já tiver lançamento, a mensagem de
  `409 CONTA_COM_LANCAMENTOS` sem excluir. **Não** excluir **Corrente** aqui: o W7 e o §4 dependem dela.

### 3.2 Categorias e lançamentos

- [ ] **W6. Categorias padrão e hierarquia.** Em **Categorias**, conferir as **36** iniciais (30 despesa, 6
  receita), o agrupamento por natureza e o filtro "Mostrar arquivadas". Criar uma despesa filha **Feira** em
  **Mercado**; renomear/cor/ícone; arquivar a filha e conferir o contador da raiz; tentar excluir uma raiz com
  filhas → `409 CATEGORIA_COM_SUBCATEGORIAS` visível na tela.
- [ ] **W7. Lançamentos do mês.** Em **Lançamentos**, criar: receita **Salário** `3.000,00` paga em 05/11;
  despesa **Mercado** `450,00` paga em 10/11; **Aluguel** `1.200,00` pendente em 30/11; **Farmácia**
  `35,00` paga em 15/11 na conta Cartão; **Energia** `80,00` pendente em 28/11; **Freela** `200,00` pendente
  em 05/12. Cada criação leva `Idempotency-Key` distinta no Network; os valores aparecem com sinal `+`/`-` e
  os pendentes com o badge "Pendente".
- [ ] **W8. Transferência e ajuste.** Criar uma transferência **Corrente → Poupança** `500,00` paga em 20/11
  e um ajuste **+ `25,00`** em 21/11. A lista mostra **uma** linha para a transferência (sem `+`/`-`) e o
  ajuste como "Ajuste de entrada", sem categoria; nenhum dos dois entra em receitas/despesas do mês (§4).
- [ ] **W9. Consulta e histórico do navegador.** Filtrar por período, tipo, conta, categoria raiz e situação;
  buscar "aluguel" (a busca **não** vai para a URL) e recarregar: o texto some, os filtros estruturados
  permanecem. Usar Voltar/Avançar do navegador: a URL e os filtros voltam coerentes, sem duplicar a
  requisição. Conferir no Network que a consulta é `GET /lancamentos/consulta` (nunca a rota legada).
- [ ] **W10. Lote.** Selecionar Energia e Mercado, marcar como pago em 28/11 e conferir o resumo do lote e o
  recarregamento; repetir marcando pendente. Selecionar uma transferência/ajuste: as caixas ficam
  desabilitadas (fora do lote, D235).
- [ ] **W11. Histórico e teclado.** Abrir o histórico de **Aluguel**: mostrar "Criado" com os campos do
  snapshot; editar o valor para `1.250,00` e reabrir: "Alterado" com **antes → depois**, autor "Você" e
  **sem IP/user-agent**. Com o diálogo aberto: `Escape` fecha e devolve o foco ao botão "Histórico";
  `Tab`/`Shift+Tab` circulam dentro do diálogo (sem escapar para a tela de trás).
- [ ] **W12. Lançamento rápido.** Na tela de lançamentos, teclar `Alt+N`: o formulário prepara despesa,
  data de hoje, pendente e foco na descrição; "Usar formulário completo" devolve transferência/ajuste. Abrir
  `/financas/lancamentos?novo=1`: o rápido abre e a URL é limpa (sem `novo`); `?novo=0` ou sem parâmetro
  **não** prepara. Salvar com `Enter`: a lista recarrega e o foco vai ao título do formulário.

### 3.3 Saldos, resumo e organização

- [ ] **W13. Saldos.** Em **Contas**, conferir realizado/previsto por conta e os totais contra
  `GET /api/financas/saldos` (DevTools → Response), inclusive com uma data de referência passada e com
  "Incluir contas arquivadas" ligado/desligado. A tela não recalcula nada: o número exibido é o do JSON.
- [ ] **W14. Resumo.** Abrir **Resumo**: blocos de ativas/arquivadas, previsto, receitas/despesas/resultado,
  despesas por categoria **raiz** (soma das raízes = despesas do mês) e próximas contas. Clicar em uma
  categoria/numa próxima conta: a lista abre filtrada (dia/tipo/conta/categoria) e o número do resumo bate
  com o da lista. Clicar em "Ver lançamentos do mês": a URL leva `de`/`ate` do mês e **nenhum** `texto`.
- [ ] **W15. Arquivar e excluir.** Arquivar o **Cartão** e conferir: sai da lista/total padrão de saldos e do
  total ativo do resumo, mas continua em `saldoArquivadasCentavos` e nos fluxos do mês (RN-015/D243). Excluir
  lançamento, transferência (as duas pernas) e ajuste pela tela; tentar excluir categoria/conta em uso →
  mensagem de `409` sem excluir.

## 4. Conferência numérica (valores do servidor)

Com os dados do §3.2 (novembro, "hoje" 29/11), a tela deve mostrar exatamente — **sem somar no cliente**:

> **Data de referência do previsto.** A coluna "Previsto" usa **`data=30/11`** (fim do mês) — é o mesmo recorte do
> card "Previsto no fim do mês, só contas ativas" do resumo. Com a data padrão (**hoje, 29/11**) o mesmo bloco mostra
> os valores entre parênteses; o W13 exercita as duas datas contra `GET /api/financas/saldos`. Os dois recortes vêm
> do servidor e **nenhum deles é bug de contrato** (RN-011: o previsto desconta os pendentes **até a data pedida**).

| Item | Realizado | Previsto (`data=30/11`) |
|---|---|---|
| Corrente | `R$ 3.075,00` | `R$ 1.795,00` (hoje: `R$ 2.995,00`) |
| Poupança | `R$ 500,00` | `R$ 500,00` (hoje: `R$ 500,00`) |
| Cartão (arquivado) | `R$ 15,00` | `R$ 15,00` (hoje: `R$ 15,00`) |
| **Total (ativas, cartão arquivado)** | **`R$ 3.575,00`** | **`R$ 2.295,00`** (hoje: **`R$ 3.495,00`**) |
| **Com arquivadas** | **`R$ 3.590,00`** | **`R$ 2.310,00`** (hoje: **`R$ 3.510,00`**) |

Resumo: saldo ativo `R$ 3.575,00`; arquivadas `R$ 15,00`; previsto no fim do mês (30/11), só ativas,
`R$ 2.295,00`; receitas `R$ 3.000,00`; despesas `R$ 1.765,00`; resultado `R$ 1.235,00`; raízes **Moradia
`R$ 1.280,00` > Alimentação `R$ 450,00` > Saúde `R$ 35,00`**; próximas contas Aluguel `R$ 1.200,00` em 30/11 e
Freela `R$ 200,00` em 05/12. Se o valor do servidor divergir, **não** ajustar a tela: registrar como bug de contrato
e comparar com o E2E da API (`FinanceiroE2EApiTests`). A transferência e o ajuste não entram em receitas/despesas
(RN-020/RN-022); o realizado da Corrente é `100000 + 300000 − 45000 − 50000 + 2500` e o previsto desconta os
pendentes até a data pedida (RN-011). Por isso o previsto de hoje da Corrente é `307500 − 8000` (só a Energia de
28/11 está pendente até hoje) e o de 30/11 também desconta o Aluguel (`307500 − 8000 − 120000`).

## 5. Segurança, sessão e storage (manual)

- [ ] **W16. 401 real.** Em duas abas, sair (ou apagar o token no DevTools) e voltar à aba de Finanças:
  a próxima leitura recebe `401`, a tela mostra "Sua sessão expirou. Entre novamente para continuar.", **não
  deixa valor/nome financeiro na tela**, o `authInterceptor` limpa sessão e navega para o login. Nenhum valor
  financeiro é gravado em `localStorage`/`sessionStorage`.
- [ ] **W17. Storage (W4).** DevTools → Application: `localStorage` contém só `organiza-token`, `usuario` e a
  preferência `organiza-modulo-ativo`; `sessionStorage` pode conter o token; **nenhum** valor, saldo,
  descrição, categoria, filtro de busca ou resposta financeira. Atenção: `usuario` guarda **nome e e-mail (PII)**
  e o token fica em `localStorage` — isso é a **decisão do dono R1** (Bearer no `localStorage` × cookie
  `HttpOnly`) e a **P8** (CSP), registradas no §7 do checklist e nos itens 1 e 5 do §6 do `THREAT-MODEL.md`. O
  roteiro só **registra** o estado atual com o aceite do dono; **não** é desenho definitivo nem estado "normal"
  sem dono. Fechar a aba e reabrir: o resumo só aparece depois de nova leitura autenticada.
- [ ] **W18. Headers/CORS.** No Network: `Authorization: Bearer …` em toda chamada; `Idempotency-Key` só nas
  criações financeiras; resposta com `Cache-Control: no-store`; `401` sem detalhe interno; nenhum segredo em
  bundle/log do console. CORS do ensaio aceita `Idempotency-Key`.
- [ ] **W19. Flag desligada (ensaio, somente leitura).** No **ensaio**, com `MODULOS_FINANCAS_HABILITADO=false`
  (ou ausente), `GET /api/modulos` devolve `financas:false`, `/api/financas/**` responde 404 uniforme e `/financas`
  redireciona para `/home` no navegador. Em **produção** a conferência é só de **configuração** (valor da flag no
  ambiente): não ligar, não desligar e não chamar a API de produção neste roteiro. Registrar a evidência.

## 6. Acessibilidade e renderização (o que o teste de componente não prova)

- [ ] **W20. Teclado.** Percorrer a tela só com `Tab`/`Shift+Tab`: ordem previsível, nenhum foco preso,
  foco visível em todos os controles (inclusive nos botões pequenos "Histórico/Editar/Excluir"), `Enter`
  envia o formulário, `Escape` fecha a confirmação/diálogo e o foco volta ao gatilho, `Alt+N` só age quando
  o rápido está disponível.
- [ ] **W21. Leitor de tela.** Com VoiceOver/NVDA: "Carregando…" é anunciado (`role=status`), erros e avisos
  são anunciados (`role=alert`), os títulos/`h1`/`h2` fazem sentido na navegação por cabeçalhos, as listas têm
  nomes ("Lançamentos", "Contas ativas/arquivadas", "Próximas contas pendentes", "Despesas por categoria no
  mês"), o diálogo anuncia o título e o autor, e os totais do resumo/saldos são lidos uma vez (sem
  duplicação). Registrar o leitor/versão no §7.
- [ ] **W22. Renderização e responsivo.** Conferir em 360 px, 768 px e 1440 px: sem overflow horizontal,
  valores não quebram, tabelas/listas alinhadas, contraste dos badges "Pendente/Arquivada" legível, zoom 200%
  sem perda de conteúdo. Verificar o console do navegador sem erro novo.

## 7. Registro da execução

| Campo | Valor |
|---|---|
| Data/hora | |
| Commit/branch (`git rev-parse --short HEAD`) | |
| Ambiente do build de produção | host de **ensaio** (mesma origem `/api` → backend de ensaio); **nunca** a API de produção |
| Responsável | |
| Navegador/SO | |
| Leitor de tela/versão | |
| Flag no ensaio | `MODULOS_FINANCAS_HABILITADO=true` |
| Resultado (W1–W22) | ❌ / ⚠️ / ✅ (detalhar no verso) |
| Evidências | prints do resumo/saldos, Network de um `POST` com `Idempotency-Key`, Application sem storage financeiro, gravação do leitor de tela |
| Bugs/dívidas abertos | link da issue/tarefa com dono e gatilho |

> **Assinatura:** sem o registro acima preenchido, o item §8 do `CHECKLIST-RELEASE-4.0.md` não pode ser
> marcado como concluído. O roteiro é executado no ensaio com a flag ligada e, no mínimo, uma vez com o build
> de produção da release **servido no ensaio** (mesma origem `/api` → backend de ensaio), nunca contra a API de
> produção.

## 8. O que não foi automatizado (honestidade de escopo)

- Renderização/CSS, responsividade, contraste, zoom e console do navegador.
- Foco visível e anúncios reais de leitor de tela (o teste de componente prova `document.activeElement` e
  atributos ARIA, não a experiência assistiva).
- `401` real com o `authInterceptor`/navegação para o login e limpeza do `localStorage` do navegador (nos
  testes, o 401 é servido pelo `HttpTestingController` e o interceptor não é instalado).
- CORS, `Authorization`/`Idempotency-Key` na rede, `Cache-Control` e o `access.log` (R21).
- Datas do navegador: o padrão do lançamento rápido usa `dataHojeApi` (relógio do dispositivo) e o "hoje" de
  saldos/resumo vem do servidor. Alinhar o rápido ao fuso do espaço depende de `Clock`/endpoint novo e está
  registrado como dívida com dono (spec F1-T10 §13.6) — **não** é bug deste roteiro.
- Build de produção: o gate roda `npm run build` e falha em asset ausente, mas o WARNING de budget conhecido
  é lido no log do gate (ver checklist §8.9), não neste roteiro. Quando a rodada usar o build de produção, ele é
  servido **no ensaio** (mesma origem `/api` → backend de ensaio), nunca contra a API de produção.
