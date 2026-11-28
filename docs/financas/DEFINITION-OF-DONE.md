# Definition of Done — módulo Finanças

> Amplia o gate de `dev-standards/AI-GUIDELINES.md` §3. O `/wrap-up` percorre esta lista com evidência.

## Gate (framework + projeto)
- [ ] Gate do repositório executado com a saída real mostrada:
  - web/API: `bash scripts/verify-premium.sh` (inclui backend, frontend, admin e postgres no CI)
  - app: `npm run verify` (typecheck, lint, testes, doctor)
- [ ] Testes adicionados/atualizados conforme `dev-standards/06-testing/testing-strategy.md`
- [ ] Diff revisado contra `dev-standards/04-security/security-core.md`
- [ ] Documentação afetada atualizada (spec com contrato JSON, ADR, notas de release) e `docs/PROGRESS.md`
- [ ] Lista explícita do que **não** foi feito, riscos e pendências

## Escopo e código
- [ ] Critérios de aceite da spec (`docs/specs/<ID>-*.md`) atendidos na parte desta sub-tarefa
- [ ] Nenhum arquivo fora do escopo; nenhuma dependência nova sem aprovação e ADR
- [ ] Código financeiro só nos locais do ADR-0002; núcleo não importa `financas`
- [ ] Nomes do glossário (ADR-0004)
- [ ] Erros via `ErroDominio` → Problem Details com `message` (ADR-0007)
- [ ] Respeita a feature flag; **Tarefas sem regressão**

## Dinheiro e dados (quando aplicável)
- [ ] `Dinheiro` (centavos + moeda); arredondamento só em `Dinheiro`; sobra na 1ª parcela (ADR-0003, ADR-0009)
- [ ] Cálculo autoritativo só no backend; clientes só formatam
- [ ] Criação idempotente; concorrência controlada (RN-100 a RN-103)
- [ ] Edição/exclusão com `auditoria_financeira`; imutáveis protegidos (ADR-0008)
- [ ] `espaco_id` + RLS + teste de isolamento com Testcontainers (ADR-0005, ADR-0006)
- [ ] Migration aditiva `V0xx__...sql`, com instruções no `database/migrations/README.md`

## Testes
- [ ] Toda RN tocada com teste nomeado pelo ID (JUnit / Jasmine / Jest)
- [ ] Limites: zero, máximo, centavos ímpares, dias 29/30/31, fevereiro, ano bissexto, virada de ano
- [ ] Contrato JSON (`valorCentavos`, `moeda`, `code`, `message`) coberto

## UX (web e app)
- [ ] pt-BR, `R$ 1.234,56`, `dd/mm/aaaa`; estados carregando/vazio/erro/sucesso
- [ ] Web responsivo; app com Safe Area, teclado, acessibilidade e tema claro/escuro
- [ ] Seletor de módulo e abas de Tarefas inalterados

## Validação humana
- [ ] Você testou no navegador e/ou no aparelho
- [ ] Commit com `Refs <ID>` e PR com CI verde (feitos por você)
