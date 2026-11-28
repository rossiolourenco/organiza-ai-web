# ADR 0003: Valores monetários como inteiros em centavos com moeda

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

`dev-standards/02-database/financial-domain.md` §1 proíbe ponto flutuante e exige moeda junto do valor; aceita decimal exato ou inteiro na menor unidade.

## Decisão

- Banco: `valor_centavos BIGINT NOT NULL CHECK (valor_centavos >= 0)` + `moeda CHAR(3) NOT NULL DEFAULT 'BRL'`.
- Java: value object imutável `Dinheiro(long centavos, Moeda moeda)` em `financas.dominio`, com `somar`, `subtrair`, `dividirEmParcelas`, `ratear`, `formatar`; aritmética com `Math.addExact`/`subtractExact` (estouro vira erro).
- JSON: `{ "valorCentavos": 123456, "moeda": "BRL" }`.
- Angular e Expo: só exibem e coletam valores (formatação `Intl.NumberFormat('pt-BR')`, entrada convertida para centavos); **todo cálculo autoritativo acontece no backend**.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| `NUMERIC(14,2)` + `BigDecimal` | Natural em Java | Fácil misturar escalas e `double` nos clientes JS; `BigDecimal.equals` com escala engana | Centavos inteiros são mais seguros entre Java, TS e JSON |
| `double` | Simples | Inexato | Proibido pelo framework |

## Consequências

- Positivas: exato nas três plataformas; JSON sem casas decimais.
- Negativas / débito técnico assumido: conversão na entrada/saída; multimoeda (Fase 4) exigirá cotação por lançamento.
- O que fica mais difícil de mudar depois desta decisão? O formato de todas as colunas e contratos monetários.

## Regras para o agente de IA

- Proibido `double`/`float`/`BigDecimal` sem escala definida para dinheiro no backend; proibido `parseFloat`/`toFixed` nos clientes.
- Nunca valor sem moeda (banco, código ou JSON).
- Carregar `ds-financial` + `organiza-financas-dominio`.

## Referências

- `docs/financas/REGRAS-DE-NEGOCIO.md` RN-001 a RN-005; ADR-0009
