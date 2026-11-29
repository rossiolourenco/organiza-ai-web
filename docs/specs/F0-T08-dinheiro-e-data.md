# Spec F0-T08: Componentes de dinheiro e data nos clientes

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: entrega, nos clientes, a formatação/leitura de
> dinheiro em centavos, o campo de valor, a data sem deslocamento de fuso e a leitura de Problem Details.
> Não cria tela financeira de negócio, não chama `/api/financas/**` e não altera Tarefas/Admin.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-web` implementada em 2026-11-29
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T08 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RN-001, RN-002, RN-005 · **ADRs:** 0003, 0007, 0009, 0004
- **Sub-tarefas:** `F0-T08-web` (organiza-ai-web, **esta entrega**) · `F0-T08-mobile` (organiza-ai,
  **explícita e pendente** — ver §5). A API não tem parte nesta tarefa (`—` no roadmap): os contratos
  `valorCentavos + moeda` (ADR-0003) e Problem Details (ADR-0007) já existem.
- **Depende de:** F0-T02 ✅ (Problem Details com `message`, `code` e `errors[]`), F0-T07 ✅ (contrato
  `valorCentavos + moeda`) e F0-T04 ✅ (módulo Finanças no web).

## 1. Problema e objetivo

As telas financeiras da Fase 1 vão coletar e exibir dinheiro (sempre em centavos + moeda) e datas de negócio
(`DATE`, sem fuso) e vão tratar erros da API no formulário (`code`/`errors[]`). Sem uma base única, cada tela
inventaria sua máscara, converteria com `parseFloat`/`toFixed` (proibidos pela ADR-0003) ou deslocaria a data em um
dia ao usar `new Date('AAAA-MM-DD')`. Também não há hoje um ponto comum para transformar Problem Details em
mensagem de formulário sem vazar detalhe interno.

**Objetivo (web):** entregar (a) funções puras de formatação e leitura de dinheiro em centavos, (b)
`CampoDinheiroComponent` com máscara em centavos e acessibilidade, (c) utilitários de data e `CampoDataComponent`
que exibem `dd/mm/aaaa` a partir de `AAAA-MM-DD` sem deslocamento de fuso, e (d) o tipo `ProblemaApi` e um
utilitário que converte `HttpErrorResponse` em `{ mensagem, campos }`. Nenhum arredondamento e nenhum cálculo
autoritativo no cliente; nenhuma dependência nova.

Sucesso observável: `123456` + `BRL` → `R$ 1.234,56`; `-123456` → `-R$ 1.234,56`; digitar `123456` no campo
produz `R$ 1.234,56` e o formulário recebe `123456`; `R$ 1.234,56` colado no campo produz o mesmo valor; a data
`2026-01-01` aparece como `01/01/2026` em qualquer fuso; um erro 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA` vira texto
pt-BR e os `errors[]` viram mensagens por campo; um 500 mostra mensagem genérica sem `detail`.

## 2. Usuários e cenários

- **Pessoa:** "digito o valor como no banco (os dígitos entram pela direita) e vejo `R$ 1.234,56`; se eu colar
  `1.234,56` ou `1234.56`, o campo entende; a data que eu informo é a data que eu vejo".
- **Pessoa com leitor de tela:** "o campo de valor tem nome acessível, o erro é anunciado e o campo é marcado como
  inválido; o campo de data diz que a data é inválida".
- **Desenvolvedor (Fase 1):** "importo `formatarCentavos`/`lerCentavos`, uso `app-campo-dinheiro` com
  `formControlName` (o valor é inteiro de centavos), `app-campo-data` com `AAAA-MM-DD` e
  `traduzirErroApi(httpError)` para preencher a mensagem e os campos do formulário. Não preciso pensar em
  arredondamento nem em fuso."
- **Suporte:** "um erro 500 da API nunca mostra SQL, stack trace ou `detail` cru na tela".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `formatarCentavos(centavos, moeda)` devolve a moeda em pt-BR (`R$ 1.234,56`, negativo `-R$ 1.234,56`) a partir de inteiro de centavos, **sem** `centavos / 100` em ponto flutuante e sem arredondar | Must |
| RF-02 | A formatação aceita moeda diferente de `BRL` (ISO 4217) e falha de forma explícita para centavos não inteiros/fora do intervalo seguro ou moeda inválida | Must |
| RF-03 | `lerCentavos(texto, moeda?)` aceita `1.234,56`, `1234,56`, `1234`, o símbolo da moeda informada (`R$`/`US$`) e a forma decimal com ponto da RN-002 (`1234.56`); devolve inteiro de centavos; rejeita letras, vazio, mais de 2 casas, negativos e valores fora do intervalo seguro | Must |
| RF-04 | `CampoDinheiroComponent` é standalone e `ControlValueAccessor`; o valor do formulário é **inteiro de centavos** (`number`) ou `null` quando vazio; `@Input() moeda` (padrão `BRL`, normalizada/validada com fallback para `BRL`, nunca lança no render) | Must |
| RF-05 | O campo exibe `R$ 1.234,56` e aplica máscara de digitação da direita para a esquerda em centavos; aceita colar, `Backspace`, `Tab` e `Enter` sem quebrar o valor | Must |
| RF-06 | O campo expõe estados desabilitado, inválido e tocado, `aria-label` (rótulo), `aria-invalid` e `aria-describedby` apontando para a mensagem de erro (`role="alert"`); nenhum `innerHTML` | Must |
| RF-07 | `formatarDataApi("AAAA-MM-DD")` devolve `dd/mm/aaaa` **sem** `new Date("AAAA-MM-DD")` e sem deslocar fuso; `lerDataApi("dd/mm/aaaa")` devolve `AAAA-MM-DD`; datas impossíveis (29/02 não bissexto, 31/04, mês 13) são inválidas | Must |
| RF-08 | `CampoDataComponent` é standalone e `ControlValueAccessor` com valor `AAAA-MM-DD` ou `null`, exibe/mascara `dd/mm/aaaa`, aceita colar `AAAA-MM-DD`/`dd/mm/aaaa`/`d/m/aaaa`, valida no `blur` e no `Enter` e mostra "Data inválida." com os mesmos atributos de acessibilidade do campo de dinheiro | Must |
| RF-09 | `ProblemaApi` tipa `type`, `title`, `status`, `detail`, `message`, `code` e `errors[]` (`campo`/`mensagem`) | Must |
| RF-10 | `traduzirErroApi(HttpErrorResponse)` devolve `{ mensagem, campos }`: usa `message` só em 4xx de verdade (compatibilidade), traduz `DADOS_INVALIDOS`, `CONFLITO`, `CHAVE_IDEMPOTENCIA_REUTILIZADA` e `NAO_AUTENTICADO`, mapeia `errors[]` para `campos` (protótipo nulo, até 50 campos/300 caracteres, sem controles/bidi) e cai em mensagem genérica em 1xx/2xx/3xx, 5xx/rede/corpo inválido | Must |
| RF-11 | Erro 5xx nunca expõe `detail`, `message`, `errors[]` ou texto técnico do servidor; `detail` nunca é usado como texto de UI | Must |
| RF-12 | Nenhuma tela, rota, texto ou fluxo de Tarefas/Admin é alterado; nenhuma chamada a `/api/financas/**`; nenhuma dependência nova | Must |
| RF-13 | Testes Karma/Jasmine cobrem formatação, leitura, máscara/cola/backspace/acessibilidade, data (bissexto e sem fuso) e Problem Details (400/422/500, campos e fallback) | Must |

## 4. Regras de negócio

- **RN-001 / ADR-0003** — dinheiro é inteiro em centavos; o cliente só formata e coleta; todo valor tem moeda.
- **RN-002** — formatação pt-BR (`R$ 1.234,56`, negativo `-R$ 1.234,56`); entrada aceita `1234,56`, `1.234,56`
  e `1234.56`.
- **RN-005** — a moeda acompanha o valor; o cliente não converte entre moedas.
- **ADR-0009** — o cliente **não arredonda**: não existe `toFixed`, `Math.round` nem divisão com resto descartado
  na formatação ou na leitura; o valor exibido é sempre o inteiro de centavos recebido.
- **ADR-0007** — o texto de erro vem de `message` (compatibilidade) e `code`; `detail` é cópia de `message` em
  4xx, mas não é lido pelo cliente, e nada de 5xx é exibido.

**Regras de contrato desta spec (RC), rastreadas nos nomes dos testes:**

- **RC-01** A formatação separa a parte inteira e o resto com divisão inteira (`Math.trunc` e `%`) e monta o texto
  por string; usa `Intl` apenas para o símbolo da moeda e o agrupamento de milhar. A divisão por 100 **não**
  converte o valor para um `number` fracionário de reais e nunca usa `toFixed`. A moeda precisa ter escala de 2
  casas: `JPY`/`KWD` são recusados na formatação e normalizados para `BRL` na borda (Fase 4).
- **RC-02** A leitura remove o símbolo da moeda informada (`R$` em `BRL`, `US$` em `USD`) e valida o formato
  completo antes de converter; não usa `parseFloat`. A forma `1234.56` (ponto decimal da RN-002) é aceita somente
  quando não há vírgula e o ponto é único com 1–2 dígitos depois; `1.234` é lido como milhar pt-BR (1234,00),
  nunca como 1,234. Colar `US$ ...` num campo `USD` funciona; o símbolo de outra moeda é recusado.
- **RC-03** O campo de valor só aceita valor **não negativo** (a criação de lançamento usa valor `>= 0`, ADR-0003);
  o leitor rejeita sinal. A formatação aceita negativo para exibição (saldo/devolução).
- **RC-04** O valor do formulário do campo de dinheiro é inteiro de centavos; vazio vira `null`; nenhum estado
  intermediário em reais é emitido. Digitar e colar têm o mesmo teto de 15 dígitos de centavos
  (R$ 9.999.999.999.999,99) para não perder precisão de `number`. **Colar dígitos puros é diferente de digitar**:
  o texto `1234` vira `R$ 1.234,00` (123400 centavos), enquanto digitar `1234` produz `R$ 12,34` (1234 centavos),
  porque a digitação entra pela direita em centavos. Um valor colado acima do teto é recusado por inteiro (sem
  descartar dígitos em silêncio).
- **RC-05** A data do formulário é a string da API (`AAAA-MM-DD`); a exibição é `dd/mm/aaaa`. Nenhuma conversão usa
  `new Date(string)` nem fuso; a validação de calendário é manual (bissexto incluído).
- **RC-06** Mensagens conhecidas de `code` valem só em **4xx de verdade** (`400 <= status < 500`); 1xx/2xx/3xx,
  5xx, status 0 (rede) e corpo não-objeto usam mensagem fixa e genérica. `campos` só é preenchido a partir de
  `errors[]` bem formado de 4xx, com protótipo nulo (nem `toString`/`valueOf` colidem), no máximo 50 campos e 300
  caracteres por mensagem; controles/bidi são removidos do texto exibido.
- **RC-07** Nomes em português sem acento no código; textos de UI em pt-BR.

## 5. Fora de escopo

- Telas financeiras de negócio (lançamento, conta, cartão, fatura, orçamento, metas): Fase 1.
- Chamadas a `/api/financas/**`, `Idempotency-Key` e envio de formulário: F1-T01.
- Arredondamento, parcelamento, rateio ou qualquer cálculo monetário: backend (ADR-0009).
- Seleção de moeda pelo usuário, conversão entre moedas e moedas com escala diferente de 2 casas (ex.: JPY):
  Fase 4.
- Seletor de data por calendário (date picker) e máscaras de outros tipos: quando a tela pedir.
- Implementação da parte `-mobile` neste repositório (a spec registra o comportamento esperado; a tarefa fica 🟨
  até a `F0-T08-mobile`).
- Alterar Problem Details, `ErroDominio` ou qualquer rota da API.
- **Divergência UI × `FormControl`:** quando o `writeValue` recebe valor fora do contrato (`1.5`, string, fora do
  intervalo seguro), o campo mostra "Valor inválido." e exibe vazio, mas o `FormControl` **mantém** o valor
  original — o componente não pode alterar o modelo. A F1-T01 deve adicionar validador/consumidor que limpe o valor
  (ou trate `controle.invalid`) antes de enviar. O mesmo vale para a data fora de `AAAA-MM-DD`.

## 6. Critérios de aceite

- [x] **CA1** — `formatarCentavos(0, "BRL")` = `R$ 0,00`; `1` = `R$ 0,01`; `1234567` = `R$ 12.345,67`;
  `-123456` = `-R$ 1.234,56`; `USD` usa `US$`.
- [x] **CA2** — Em 1.000 valores pseudoaleatórios (seed fixa) a ida e volta `lerCentavos(formatarCentavos(n))`
  devolve exatamente `n`, inclusive nos limites perto de `Number.MAX_SAFE_INTEGER`.
- [x] **CA3** — `lerCentavos` aceita os formatos da RN-002 e `R$ ...`, tolera espaços/NBSP e rejeita letras, vazio,
  sinal, `1,234`, `1.2345,67`, `12.34.56` e valor acima de `Number.MAX_SAFE_INTEGER`.
- [x] **CA4** — No campo de dinheiro, digitar `1`, `12`, `123`, `1234`, `12345`, `123456` mostra
  `R$ 0,01`, `R$ 0,12`, `R$ 1,23`, `R$ 12,34`, `R$ 123,45`, `R$ 1.234,56` e o formulário recebe
  `1, 12, 123, 1234, 12345, 123456`; colar `1.234,56` produz `123456`; `Backspace` reduz um centavo.
- [x] **CA5** — Campo desabilitado não aceita edição; erro do formulário deixa `aria-invalid="true"`,
  `aria-describedby` apontando para o texto com `role="alert"`; `blur` marca tocado; `Enter` e `Tab` não corrompem
  o valor.
- [x] **CA6** — `formatarDataApi("2026-01-01")` = `01/01/2026` (sem virar 31/12/2025 em fuso negativo);
  `2024-02-29` válido, `2026-02-29`, `2026-02-30`, `2026-04-31` e `2026-13-01` inválidos; `lerDataApi` devolve
  `AAAA-MM-DD` e é inverso de `formatarDataApi`.
- [x] **CA7** — O campo de data mostra `01/02/2026` ao digitar `01022026`, emite `2026-02-01`, e com data
  impossível mostra "Data inválida." (`aria-invalid`) e emite `null`; vazio emite `null`.
- [x] **CA8** — 400 `DADOS_INVALIDOS` com dois `errors[]` devolve a mensagem pt-BR e os dois campos; 422
  `CHAVE_IDEMPOTENCIA_REUTILIZADA`, 401 `NAO_AUTENTICADO` e 409 `CONFLITO` têm texto próprio; 400 sem `code` usa
  `message`; 500 com `detail`/`message`/`errors[]` devolve mensagem genérica sem nenhum texto do servidor e sem
  campos; status 0 devolve mensagem de conexão.
- [x] **CA-tarefas** — suíte existente de Tarefas/Admin/shell passa sem alteração; nenhum arquivo de Tarefas/Admin
  é modificado.
- [x] **CA-gate** — `bash scripts/verify-premium.sh --frontend` verde (tsc, build e testes), sem enfraquecer teste.
- [x] **CA9** — `formatarCentavos` recusa `JPY`/`KWD` (escala ≠ 2); `normalizarMoeda` transforma `brl`/` usd ` em
  `BRL`/`USD` e cai em `BRL` para vazio, símbolo ou escala inválida, sem quebrar o render; o campo cola
  `US$ 1.234,56` em `USD`, recusa o símbolo de outra moeda e recusa colagem acima do teto.
- [x] **CA10** — Colar `1234` no campo de dinheiro produz `R$ 1.234,00` (123400 centavos), enquanto digitar `1234`
  produz `R$ 12,34` (1234 centavos); `writeValue` com `1.5` mostra "Valor inválido." e o controle mantém `1.5`.
- [x] **CA11** — Status 200/302 com `message`/`SyntaxError` devolvem texto genérico; `message`/campos de 4xx são
  higienizados (controles/bidi), limitados a 300 caracteres e 50 campos, com protótipo nulo; `toString` como campo
  não vaza função.
- [x] **CA12** — O campo de data cola `AAAA-MM-DD`, `dd/mm/aaaa` e `d/m/aaaa`; colagem inválida não altera o valor;
  `Enter` aplica a mesma validação do `blur` e mostra "Data inválida." para data impossível.

## 7. Requisitos não-funcionais

- **Segurança:** nenhuma interpretação de HTML (`innerHTML`), nenhum `eval`; a mensagem de erro é sempre texto
  vindo de um mapa local ou de `message` de 4xx, nunca de `detail`/5xx; `campos` ignora chaves de protótipo.
- **LGPD:** os componentes não persistem nem registram valor, data ou mensagem de erro; nada é logado.
- **Acessibilidade:** `aria-label` obrigatório nos campos, `aria-invalid`, erro com `role="alert"` e associação por
  `aria-describedby`; foco visível herdado de `styles.css` (`:focus-visible`); o campo não depende só de cor.
- **Performance:** funções puras O(n) no tamanho do texto; formatação cria poucos `Intl.NumberFormat`; nenhum
  `Date`/fuso.
- **Compatibilidade:** Angular 19 + TypeScript `strict`; sem dependência nova; não altera contratos da API.
- **Rollback:** arquivos novos e isolados em `financas/`; remover a pasta não afeta Tarefas/Admin.

## 8. Contrato da API

**Nenhuma mudança de contrato.** Os clientes passam a consumir o formato já entregue:

| Elemento | Contrato consumido |
|---|---|
| Dinheiro (ADR-0003) | `{ "valorCentavos": 123456, "moeda": "BRL" }`; o cliente só formata/coleta |
| Problem Details (ADR-0007) | `application/problem+json` com `type`, `title`, `status`, `detail`, `message`, `code`, `errors[]` (`campo`, `mensagem`) |

Exemplo de erro tratado:

```json
{
  "status": 422,
  "message": "Chave de idempotência reutilizada",
  "code": "CHAVE_IDEMPOTENCIA_REUTILIZADA",
  "errors": [{ "campo": "valorCentavos", "mensagem": "Valor inválido" }]
}
```

O utilitário devolve `{ mensagem: "Esta ação já foi enviada com outros dados. Recarregue a página e tente
novamente.", campos: { valorCentavos: "Valor inválido" } }`.

## 9. Impacto por camada

- **API:** nenhuma mudança.
- **Banco:** nenhuma migration.
- **Web (novos):**
  - `frontend/src/app/financas/dominio/dinheiro.ts` — `formatarCentavos`, `lerCentavos`.
  - `frontend/src/app/financas/dominio/data.ts` — `dataApiValida`, `formatarDataApi`, `lerDataApi`,
    `mascararData`.
  - `frontend/src/app/financas/dominio/problema-api.ts` — `ProblemaApi`, `ErroCampoApi`, `ErroDeFormulario`,
    `traduzirErroApi`.
  - `frontend/src/app/financas/components/campo-dinheiro/` e `.../campo-data/` — componentes standalone + CSS.
  - Testes `*.spec.ts` ao lado de cada arquivo.
- **Docs:** `docs/financas/ARQUITETURA.md` §4 (pasta `dominio/` e componentes), `docs/PROGRESS.md`,
  `docs/financas/ROADMAP-4.0.md`, esta spec e `docs/auto/DECISOES-F0.md` (D59–D72).
- **Mobile:** parte `-mobile` pendente no repositório `organiza-ai` (mesmas regras de formatação/leitura e
  Problem Details).
- **Skills:** `ds-financial` + `organiza-financas-dominio`, `ds-frontend` + `organiza-financas-web`, `ds-testing`,
  `ds-privacy`, `ds-security`.
- **ADR:** nenhuma nova; ADR-0003/0007/0009 já decidem o formato.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Formatação (0, 1, 1234567, negativo, USD/EUR, limites), escala da moeda e ida e volta de 1.000 casos | Web | Jasmine (puro) | RF-01/02, CA1/CA2/CA9, RC-01 |
| Leitura (formatos da RN-002, símbolo da moeda, NBSP, inválidos, estouro, dígitos puros) | Web | Jasmine (puro) | RF-03, CA3/CA10, RC-02/03/04 |
| Campo de dinheiro: digitação, cola (símbolo/teto), backspace, limpar, moeda, desabilitado, erro/tocado/aria, enter/tab | Web | Karma/TestBed | RF-04..06, CA4/CA5/CA9/CA10, RC-04 |
| Data: formatação sem fuso, bissexto, inválidos, ida e volta, máscara | Web | Jasmine (puro) | RF-07, CA6, RC-05 |
| Campo de data: máscara, cola (`AAAA-MM-DD`/`dd/mm/aaaa`), Enter, inválida, vazio, acessibilidade | Web | Karma/TestBed | RF-08, CA7/CA12, RC-05 |
| Problem Details 400/422/401/409/200/302/500/rede, campos, sanitização e fallback | Web | Jasmine (puro) | RF-09..11, CA8/CA11, RC-06 |
| Suíte existente de Tarefas/Admin | Web | Karma | RF-12, CA-tarefas |

### Resultado real da execução (2026-11-29)

- `bash scripts/verify-premium.sh --frontend`: **verde** — `tsc --noEmit`, build do Angular e **145 testes
  Karma/Jasmine**, 0 falhas (73 anteriores + 72 desta tarefa: 17 de dinheiro, 11 de data, 15 de Problem Details,
  16 do campo de dinheiro e 13 do campo de data). Inclui a rodada de correções da revisão.
- O build emite o `WARNING` de budget inicial já conhecido (656,43 kB contra o limite de aviso de 650 kB; erro em
  1 MB) — mesmo comportamento da F0-T04, sem relação com esta tarefa.
- **Provado:** formatação/leitura de centavos (incluindo 1.000 casos de ida e volta com seed fixa e o limite de
  `Number.MAX_SAFE_INTEGER`), escala de moeda e normalização da borda, colagem com símbolo/teto, datas
  bissextas/inválidas sem deslocamento de fuso, colagem/Enter no campo de data, máscara/backspace/desabilitado/
  erro acessível dos dois campos e o tratamento de 400/401/409/422/200/302/500/rede no formulário, com
  sanitização e limites.
- **Fora desta execução:** validação visual no navegador (não há tela consumindo os componentes até a F1-T01) e a
  parte `-mobile`.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções, escolha e motivo) em
`docs/auto/DECISOES-F0.md`:

- **D59** — escopo só `-web`; mobile pendente no outro repositório e roadmap 🟨.
- **D60** — pasta `financas/dominio` (funções puras) e `financas/components` (campos), registrada na
  `ARQUITETURA` §4.
- **D61** — formatação exata por inteiros + `Intl` só para símbolo/agrupamento; nada de `centavos / 100`.
- **D62** — leitura pt-BR + ponto decimal da RN-002, sem negativos, teto de 15 dígitos.
- **D63** — semântica do `ControlValueAccessor` (centavos/`null`, tocado no `blur`, erro dirigido pelo formulário).
- **D64** — data sem `Date`, máscara `dd/mm/aaaa` e validação manual de calendário.
- **D65** — leitura de Problem Details como função pura, `message` só em 4xx e nada de 5xx.
- **D66** — documentação (ARQUITETURA §4, PROGRESS, roadmap) atualizada na mesma entrega.
