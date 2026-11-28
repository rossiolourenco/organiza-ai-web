# ADR 0009: Arredondamento e distribuição de centavos

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

`financial-domain.md` §2 exige regra única de arredondamento e distribuição determinística de centavos.

## Decisão

1. Arredondamento **meio para cima** (`RoundingMode.HALF_UP`), num único método `Dinheiro.arredondar(...)`, só no resultado final de cada cálculo.
2. Parcelamento: base = divisão inteira; **toda a sobra vai para a 1ª parcela** (R$ 100,00 em 3x → 33,34 + 33,33 + 33,33).
3. Rateio por proporção: maior resto; empate pela ordem dos itens.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Bancário (`HALF_EVEN`) | Menos viés em volume | Menos intuitivo | App pessoal |
| Sobra na última parcela | Exemplo do framework | Difere das faturas brasileiras | Coerência com a fatura real |

## Consequências

- Positivas: parcelas iguais às da fatura do usuário.
- Negativas / débito técnico assumido: 1ª parcela pode diferir em até N−1 centavos.
- O que fica mais difícil de mudar depois desta decisão? Parcelas já geradas.

## Regras para o agente de IA

- Proibido arredondar fora de `Dinheiro`; teste baseado em propriedades obrigatório (jqwik ou laço com valores aleatórios) para soma das partes == total.

## Referências

- RN-003, RN-004
