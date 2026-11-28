---
name: organiza-financas-dominio
description: Complementa a ds-financial com as regras de dinheiro do Organiza Aí. Use junto com ela sempre que a tarefa tocar valores, saldos, lançamentos, parcelas, rateio, faturas, orçamentos ou formatação de reais, no backend ou nos clientes.
---

# Dinheiro no Organiza Aí (módulo Finanças)

**Carregue antes a skill `ds-financial`.** Estas decisões têm prioridade sobre ela.

| Tema | Decisão | Referência |
|---|---|---|
| Representação | Centavos `long`/`BIGINT` + moeda ISO 4217 (`BRL`) | ADR-0003 |
| Arredondamento | `HALF_UP`, só dentro de `Dinheiro` | ADR-0009 |
| Parcelamento | Sobra inteira na **1ª parcela** | ADR-0009, RN-003 |
| Rateio | Maior resto; empate pela ordem | ADR-0009 |
| Edição | Permitida com `auditoria_financeira`; importados conciliados e de fatura fechada imutáveis | ADR-0008 |
| Idempotência / concorrência | `Idempotency-Key`; `@Version`; `FOR UPDATE` em fatura/cartão | RN-100 a RN-103 |
| Onde calcular | **Só no backend** (`financas.dominio`). Web e app formatam e coletam | ADR-0003 |

## Backend — `financas.dominio.Dinheiro`
```java
public record Dinheiro(long centavos, Moeda moeda) {
    public Dinheiro { Objects.requireNonNull(moeda); }
    public static Dinheiro de(long centavos) { return new Dinheiro(centavos, Moeda.BRL); }
    public Dinheiro somar(Dinheiro o)    { exigirMesmaMoeda(o); return new Dinheiro(Math.addExact(centavos, o.centavos), moeda); }
    public Dinheiro subtrair(Dinheiro o) { exigirMesmaMoeda(o); return new Dinheiro(Math.subtractExact(centavos, o.centavos), moeda); }
    /** ADR-0009: sobra inteira na 1ª parcela. */
    public List<Dinheiro> dividirEmParcelas(int quantidade) {
        if (quantidade < 1) throw new IllegalArgumentException("quantidade >= 1");
        long base = centavos / quantidade, sobra = centavos - base * quantidade;
        List<Dinheiro> parcelas = new ArrayList<>(quantidade);
        for (int i = 0; i < quantidade; i++) parcelas.add(new Dinheiro(base + (i == 0 ? sobra : 0), moeda));
        return List.copyOf(parcelas);
    }
    /** Único ponto de arredondamento (HALF_UP). */
    public static long arredondar(BigDecimal valorEmCentavos) {
        return valorEmCentavos.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
    // ratear(List<Integer> pesos): maior resto · formatar(): NumberFormat pt-BR · exigirMesmaMoeda: MoedasDiferentesException
}
```
R$ 100,00 em 3x → 33,34 + 33,33 + 33,33 · R$ 100,01 em 3x → 33,35 + 33,33 + 33,33.

## Clientes (Angular e Expo)
```ts
export type Valor = { valorCentavos: number; moeda: 'BRL' };
export const formatar = (v: Valor) =>
  new Intl.NumberFormat('pt-BR', { style: 'currency', currency: v.moeda }).format(v.valorCentavos / 100);
// Entrada: aceitar "1.234,56", "1234,56", "1234.56"; converter para centavos por manipulação de string
// (separar inteiros e decimais), nunca por parseFloat. Inválido → erro de campo, nunca NaN.
```
A divisão por 100 é **só para exibir**. Nenhum cliente soma, divide ou arredonda valores para regra de negócio.

## Proibido
- `double`/`float` para dinheiro; `BigDecimal` sem escala; `Math.round` fora de `Dinheiro.arredondar`.
- `parseFloat`, `toFixed` ou aritmética de valores nos clientes.
- Valor sem moeda (banco, Java ou JSON). `valor_centavos` negativo (o sinal vem do tipo, RN-012).
- Alterar/excluir lançamento sem gravar `auditoria_financeira` na mesma transação.

## Testes obrigatórios
- Soma das parcelas == total para valores aleatórios (0 a 10^12) e 1 a 120 parcelas; só a 1ª difere.
- `arredondar(0.5) == 1`, `arredondar(2.5) == 3`, `arredondar(-0.5) == -1`.
- Formatação/entrada pt-BR nos clientes; entradas inválidas.
- Saldos (RN-010/011): função pura do domínio igual à consulta SQL, comparadas em teste.
