---
description: "Refatora sem mudar comportamento, com testes de caracterização"
agent: build
---

Refatorar: $ARGUMENTS

Siga `dev-standards/09-prompts/refactor.md`:
1. Explique o problema atual e o objetivo. Comportamento externo não muda.
2. Verifique a cobertura de testes da área; se insuficiente, escreva testes de caracterização primeiro e rode-os.
3. Apresente o plano e espere aprovação se tocar mais de ~3 arquivos.
4. Refatore em passos pequenos, rodando os testes a cada passo. Não misture com feature ou correção.
5. Gate de verificação com saída real. Sugira commit `refactor(...)`.
