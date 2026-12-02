# Spec F1-T15: Política de privacidade e termos com dados financeiros + checklist de release com DD-04 a DD-11

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs da F1. Item **5.2** do
> `docs/financas/CHECKLIST-RELEASE-4.0.md` e decisões do dono **DD-04 a DD-11** em
> `docs/financas/DECISOES-DONO.md`. Decisões do executor: D366+ em `docs/auto/DECISOES-F1.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-02) · parte `-web` entregue (§12) com correções da rodada 1 (§13)
- **Data:** 2026-12-02 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T15 · **Fase:** 1 · **Prioridade:** P0 (condição para ligar a flag de Finanças em produção) ·
  **Release:** 4.0.0
- **Requisitos:** transparência da LGPD (art. 9º/18) e checklist 5.2 do release · **Regras:** nenhuma RN de negócio ·
  **ADRs:** 0002 (módulo), 0005/0006 (espaço/RLS — sem mudança), 0012 (expurgo de PII) — não há ADR novo
- **Decisões do dono aplicáveis:** DD-03 (retenção/PII), DD-04 (P1–P15), DD-05 (teto), DD-06 (p95), DD-07 (log),
  DD-08 (CSP), DD-09 (token), DD-10 (backup/TLS), DD-11 (IA/Open Finance)
- **Sub-tarefas:** `F1-T15-web` (organiza-ai-web). **API e Mobile não se aplicam** — o texto público é servido pelo
  web e é o mesmo link usado pelo app; nenhuma rota, contrato, banco ou migration é tocado.
- **Depende de:** F1-T03 (trilha/DD-03), F1-T14 (backup/DD-10), F1-T13 (CSP/DD-08, DD-07), F1-T11 (teto/DD-05) e das
  decisões DD-04..DD-11 (2026-12-02).

## 1. Problema e objetivo

A Política de Privacidade pública (`/privacidade`) e os Termos de Uso (`/termos`) foram escritos para o produto
**Tarefas**. Desde a Fase 1, a mesma conta também trata **dados financeiros** (contas, categorias, lançamentos,
transferências, ajustes, saldos e a trilha de auditoria). O checklist de release 4.0 (**item 5.2**) exige que a
política e os termos mencionem esses dados antes de ligar a flag em produção: quais dados, finalidade, base legal,
retenção (PII 6 meses; trilha até a F3-T07; backup 14 dias local e até 30 remotos conforme o lifecycle), exclusão de conta (apaga espaço/trilha,
DD-03), exportação (F3-T03) e o **backup externo** — Backblaze B2 como operador, região como **transferência
internacional** e exclusão **não imediata** (as cópias seguem 14/30 dias; restaurar exige reconciliação).

Além disso, a política atual afirma que **não há transferência internacional** e que o provedor de infraestrutura
processa os dados **no Brasil** — o que deixou de ser completo com o backup cifrado no B2 (DD-10). Os termos não
citam Finanças e não delimitam o escopo da 4.0 (sem Open Finance, sem conexão bancária, sem movimentação de dinheiro
e sem aconselhamento — DD-11). O §7 do checklist ainda apresenta P1–P15 como recomendações em aberto, embora o dono
tenha decidido **DD-04 a DD-11**.

**Sucesso:** o usuário entende, em linguagem clara, quais dados financeiros são tratados, por quê, por quanto tempo,
com quem (operador do backup) e como exercer os direitos; a página de exclusão de conta lista os dados financeiros
removidos; o checklist aponta cada decisão do dono no lugar onde ela é executada, sem decisão órfã. **Nenhuma
promessa nova** — só o que já foi implementado ou decidido.

## 2. Usuários e cenários

- **Titular (pessoa física):** consulta `/privacidade` antes de criar a conta e entende que pode registrar dados
  financeiros; consulta `/termos` e sabe que o app **não conecta em banco, não move dinheiro e não dá conselho
  financeiro**; em `/excluir-conta`, vê que contas/categorias/lançamentos/transferências/ajustes e a trilha são
  removidos e que as cópias de backup levam até 30 dias para expirar.
- **Encarregado/jurídico (dono):** usa `docs/privacy/data-inventory.md` como inventário interno (dado, finalidade,
  base legal, retenção, operador) e o checklist §5.2/§7.1 para revisar e assinar antes do flag.
- **Revisor/auditor:** confere que os fatos do texto têm lastro no código/ADRs (DD-03/DD-10/DD-11) e que as
  decisões DD-04..DD-11 estão rastreadas no checklist e no threat model.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-T15.1 | `/privacidade` descreve os **dados financeiros** tratados: contas (nome, tipo, saldo inicial, moeda, cor/ícone, arquivamento), categorias (nome, natureza, pai, cor/ícone), lançamentos (descrição, valor em centavos, data, situação pago/pendente, data de pagamento, conta, categoria, tipo), transferências (contas, valor, data, direção) e ajustes (conta, valor, direção, data, motivo) | Must |
| RF-T15.2 | `/privacidade` descreve a **trilha de auditoria** (operação, data/hora, valores antes/depois, autoria) e a **PII** (IP e user-agent) com anonimização após **6 meses** (DD-03) | Must |
| RF-T15.3 | `/privacidade` declara as finalidades do tratamento financeiro (registrar/exibir/listar, calcular saldos e resumos no servidor, sincronizar Web/Mobile, manter a trilha e a segurança) e as bases legais já vigentes (execução de contrato; legítimo interesse para segurança/auditoria) | Must |
| RF-T15.4 | `/privacidade` corrige o compartilhamento/transferência internacional: o **Backblaze B2** atua como **operador** do backup, recebe o dump **completo e cifrado**, a **chave privada fica fora do servidor** e a região contratada caracteriza **transferência internacional**; não há outra transferência nem compartilhamento para publicidade | Must |
| RF-T15.5 | `/privacidade` declara a retenção: conta/conteúdo/dados financeiros enquanto a conta existir; IP/UA da trilha anonimizados em 6 meses; **14 dias local e até 30 dias remoto** de backup; a exclusão nas cópias **não é imediata** e, ao restaurar uma cópia, as exclusões posteriores são reaplicadas | Must |
| RF-T15.6 | `/privacidade` cobre a **exclusão da conta** (remove espaço financeiro e trilha — DD-03; revoga sessões) e a **exportação** (prevista na F3-T03; até lá, pedido pelo canal de contato no prazo de 15 dias, sem prometer exportação automática) | Must |
| RF-T15.7 | `/termos` descreve o **módulo Finanças** no serviço e delimita o escopo da 4.0: os valores são registros informativos do usuário; o app **não é instituição financeira, não se conecta a bancos, não movimenta dinheiro e não presta aconselhamento financeiro** (DD-11); o usuário responde pela exatidão do que registra | Must |
| RF-T15.8 | `/excluir-conta` lista os **dados financeiros removidos** (contas, categorias, lançamentos, transferências, ajustes, saldos e trilha do espaço) além dos dados já listados, mantendo o aviso de backups (30 dias) e de registros de segurança (6 meses) | Must |
| RF-T15.9 | O `CHECKLIST-RELEASE-4.0.md` fica atualizado com **DD-04 a DD-11**: §5.2 separado em texto (feito) × revisão jurídica/RIPD (dono), §5.3 com DD-09, §5.5 com DD-10, novo §5.8 com DD-11, §7.1 com o mapa das decisões e as linhas P1–P16 com "Decidida (DD-xx)" | Must |
| RF-T15.10 | `docs/privacy/data-inventory.md` registra o inventário interno (dado, categoria, finalidade, base legal, onde fica, retenção, quem acessa) coerente com a política, sem dado real | Should |
| RF-T15.11 | `docs/financas/SEGURANCA-LGPD.md`, `THREAT-MODEL.md` (§6/riscos R1/R2), roadmap e `PROGRESS.md` refletem a entrega e as decisões | Should |
| RF-T15.12 | Nenhum arquivo de backend, banco, migration, contrato, dependência, gate/CI, Tarefas ou Admin é alterado | Must |

## 4. Regras e restrições

- **Fonte da verdade:** o texto só afirma o que existe — `docs/financas/THREAT-MODEL.md`, `SEGURANCA-LGPD.md`,
  `DECISOES-DONO.md` (DD-03/DD-10/DD-11), `CHECKLIST-RELEASE-4.0.md` §5 e as migrations/DDL já entregues. Nada de
  promessa de funcionalidade futura com prazo (exportação é F3-T03; retenção completa da trilha é F3-T07).
- **LGPD:** linguagem clara, finalidade, base legal, retenção, compartilhamento, transferência internacional,
  direitos e canal do encarregado (art. 9º/18). Sem dado pessoal real em exemplo, teste ou doc.
- **Backup externo (DD-10):** o B2 recebe o dump **completo** (todos os espaços e a trilha), **cifrado com `age`**;
  a chave privada fica **só com o controlador, fora do servidor**; a retenção é 14 dias local e 30 dias remoto
  (lifecycle compatível com o Object Lock); a exclusão não é imediata e a restauração exige reconciliação
  (reapagar o que foi excluído depois do dump).
- **Escopo da 4.0 (DD-11):** IA de categorização e Open Finance **fora da 4.0**; nenhum dado de cartão, credencial
  bancária ou conexão bancária é coletado. O texto não pode sugerir integração que não existe.
- **Teto e cálculos:** a política não promete exatidão além do contrato (valores em centavos; cálculo no servidor);
  o teto `2^53-1` (DD-05) é detalhe técnico e não entra no texto público.
- **Páginas públicas:** continuam fora do `AppShellComponent`, sem autenticação, com o mesmo layout e tokens de
  estilo; sem rota nova, sem imagem, sem script e sem dependência.
- **Acessibilidade:** HTML semântico (`h1`/`h2`/listas/links), contraste e foco visível já existentes; nada de
  `innerHTML`.
- **Mobile:** o app usa os mesmos links públicos; nenhum arquivo do repositório `organiza-ai` é alterado nesta parte.
- **Gate intacto:** `scripts/verify-premium.sh` não muda; `--postgres` não se aplica (nenhum arquivo de
  backend/banco/migration).

## 5. Fora de escopo

- Revisão jurídica, definição/validação de base legal, RIPD, registro da região do B2 e assinatura do checklist
  (dono/produto/jurídico, antes de ligar a flag).
- Implementar exportação (F3-T03) ou a retenção completa da trilha (F3-T07); implementar o job de expurgo do núcleo
  (R16).
- Migrar o token do web para cookie `HttpOnly` + CSRF (DD-09, tarefa do núcleo depois da 4.0) e aplicar a CSP no
  Nginx (DD-08, dono).
- Alterar o texto/políticas do repositório `organiza-ai` (mobile) ou as fichas das lojas.
- Mudar contrato/API, backend, banco, migration, dependência, gate/CI, Tarefas ou Admin.

## 6. Critérios de aceite

- [x] **CA1** — `/privacidade` lista os dados financeiros (contas, categorias, lançamentos, transferências, ajustes,
  a observação livre e o snapshot da trilha) e a PII da trilha **financeira** com **6 meses** de retenção (DD-03).
- [x] **CA2** — `/privacidade` declara as finalidades e as bases legais do tratamento financeiro, sem base legal nova.
- [x] **CA3** — `/privacidade` identifica o **Backblaze B2** como operador do backup **quando o backup externo
  estiver ativado**, o dump **cifrado**, o conteúdo **não enviado em claro**, a chave privada **fora do servidor** e a
  **transferência internacional**; não afirma mais "sem transferência internacional" nem que tudo fica no Brasil.
- [x] **CA4** — `/privacidade` declara retenção **14 dias local/até 30 remotos conforme o ciclo de vida**, a exclusão
  **não imediata** nas cópias e a reaplicação das exclusões na restauração; a exclusão da conta remove espaço e
  trilha e as tentativas do e-mail; a exportação é a F3-T03, atendida pelo canal de contato até lá.
- [x] **CA5** — `/termos` inclui Finanças e diz que o app **não conecta em banco, não movimenta dinheiro e não presta
  aconselhamento financeiro** (DD-11), com o usuário responsável pelo que registra e aviso de minimização.
- [x] **CA6** — `/excluir-conta` cita cada dado financeiro removido, a exclusão assistida verificada (e-mail
  cadastrado, identidade, 15 dias, registro) e mantém o aviso de backups e de retenção real.
- [x] **CA7** — o checklist de release reflete **DD-04 a DD-11**, a fidelidade da retenção do núcleo (R16) e os itens
  explícitos da 5.2b (DPA/região/art. 33, `tentativas_login`/`auditoria_admin`/`sessoes` e verificação de idade/DPO).
- [x] **CA8** — inventário interno atualizado (armazenamento local, `chaves_idempotencia`, logs do Nginx, backup em
  claro na falha de cifra, observação/snapshot), coerente com a política e sem dado real.
- [x] **CA-limite** — o texto não promete prazo/funcionalidade inexistente: exportação sem data, tentativas/login e
  auditoria administrativa sem promessa de 6 meses, backup remoto "até 30 dias conforme o lifecycle" e nenhuma região
  do B2 inventada.
- [x] **CA-isolamento** — não se aplica a rota; o texto passou a declarar que cada conta acessa apenas os próprios
  dados e o próprio espaço financeiro.
- [x] **CA-flag** — o texto é pré-requisito do flag em produção (checklist 5.2b); a assinatura jurídica é do dono.
- [x] **CA-tarefas** — Tarefas/Admin intactos; o modal de exclusão do Perfil foi ampliado para citar os dados
  financeiros (permitido pelo CA-tarefas) e nenhuma rota/componente de Tarefas mudou.

## 7. Requisitos não-funcionais

- **Privacidade/LGPD:** texto claro e verificável, inventário interno, operador e transferência declarados, direitos
  e canal do encarregado; nada de dado real em exemplos/testes.
- **Acessibilidade:** páginas públicas já acessíveis; novos trechos usam `h2`, `ul` e links; sem cor como único
  indicador ou controle novo.
- **Segurança:** nenhum segredo, chave, valor real ou detalhe interno (stack, SQL, IP de servidor) no texto público;
  nenhum `innerHTML`; os links de e-mail continuam `mailto:`.
- **Desempenho:** texto estático no bundle; nenhuma chamada de rede, imagem ou dependência nova.
- **Release:** o texto entra antes do flag; a assinatura e o RIPD são do dono (checklist 5.2b/§11).

## 8. Contrato da API

Não se aplica: nenhuma rota, DTO, banco ou migration nesta tarefa.

## 9. Impacto por camada

- **API:** nenhum arquivo; nenhuma migration.
- **Web:** `pages/legal/legal.component.html|ts|spec.ts` (política/termos) e
  `pages/excluir-conta/excluir-conta.component.html` + `spec.ts` novo. Sem rota nova, sem serviço, sem dependência.
- **Mobile:** nenhum arquivo; o app continua apontando para as páginas públicas.
- **Docs:** spec, `docs/privacy/data-inventory.md`, `CHECKLIST-RELEASE-4.0.md`, `SEGURANCA-LGPD.md`,
  `THREAT-MODEL.md` (§6, R1/R2), roadmap, `PROGRESS.md`, `DECISOES-F1.md` e `LOG-F1.md`.
- **Skills:** `ds-frontend` + `organiza-financas-web`, `ds-privacy`, `ds-security`, `ds-testing`.
- **Threat model:** sim — atualizar decisões do dono (R1/DD-09; DD-11) e status da privacidade/termos.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Política cita contas, lançamentos, transferências, ajustes, trilha e IP/UA com 6 meses | Web | Karma/Jasmine (componente) | RF-T15.1/2, CA1 |
| Política cita finalidades e bases legais financeiras | Web | Karma/Jasmine | RF-T15.3, CA2 |
| Política cita B2/operador, cifra, chave fora do servidor e transferência internacional | Web | Karma/Jasmine | RF-T15.4, CA3 |
| Política **não** contém "sem transferência internacional" | Web | Karma/Jasmine | RF-T15.4, CA3 |
| Política cita retenção 14/30 dias, exclusão não imediata, exclusão da conta e exportação F3-T03 | Web | Karma/Jasmine | RF-T15.5/6, CA4 |
| Termos citam Finanças, sem conexão bancária/movimentação e responsabilidade do usuário | Web | Karma/Jasmine | RF-T15.7, CA5 |
| Página de exclusão lista dados financeiros e mantém o aviso de backups | Web | Karma/Jasmine (componente) | RF-T15.8, CA6 |
| Checklist contém o mapa DD-04..DD-11 e não tem P1–P15 "em aberto" | Docs | Revisão + `grep` no gate manual | RF-T15.9, CA7 |
| Nenhum arquivo de backend/banco/migration/dependência no diff | Processo | `git diff --stat` | RF-T15.12, CA-tarefas |

## 11. Questões em aberto

Nenhuma decisão de produto nova: os fatos vêm de DD-03/DD-10/DD-11 e do código entregue. A **revisão jurídica, a
base legal/RIPD, a região do bucket e a assinatura** continuam com o dono (checklist 5.2b/§11) — a tarefa entrega o
**texto versionado e testado**, não substitui o parecer jurídico.

## 12. Entrega da sub-tarefa `-web` (2026-12-02, modo autônomo)

- **Páginas:** `frontend/src/app/pages/legal/legal.component.html` (política com a seção 3 "Dados financeiros" e
  renumeração; termos com a seção 6 "Módulo Finanças") e `excluir-conta.component.html` (dados financeiros na lista
  de remoção). `legal.component.ts` com `atualizado = "2 de dezembro de 2026"`. Sem rota, serviço, estilo, imagem ou
  dependência nova; as páginas continuam públicas e fora do `AppShellComponent`.
- **Fatos cobertos:** contas/categorias/lançamentos/transferências/ajustes; trilha (operação, data/hora,
  antes/depois, autoria) e IP/UA anonimizados em **6 meses** (DD-03); finalidades e bases legais (execução de
  contrato/legítimo interesse); retenção da conta/conteúdo/financeiro, **14 dias local e até 30 remotos conforme o
  ciclo de vida** e exclusão não
  imediata com reaplicação na restauração (DD-10); exclusão da conta remove espaço/trilha; exportação pela F3-T03
  atendida pelo canal de contato até lá; **Backblaze B2** como operador do dump **cifrado**, chave privada fora da
  infraestrutura e **transferência internacional** (corrige "sem transferência internacional"); termos delimitam a
  4.0 sem banco/Open Finance/movimentação de dinheiro/aconselhamento (DD-11).
- **Docs:** `docs/privacy/data-inventory.md` (novo), `CHECKLIST-RELEASE-4.0.md` (§5.2a/5.2b, §5.3/DD-09, §5.5/DD-10,
  §5.8/DD-11, §7.1 e P1–P16), `SEGURANCA-LGPD.md` §5, `THREAT-MODEL.md` §6/R1, `ROADMAP-4.0.md` (F1-T15 ✅),
  `PROGRESS.md` e `DECISOES-F1.md` (D366–D375).
- **Testes:** `legal.component.spec.ts` — **7 casos** (2 existentes preservados + 5 novos: dados financeiros/trilha,
  finalidades/bases, B2/transferência/ausência da afirmação antiga, retenção/exportação, Finanças nos termos) e
  `excluir-conta.component.spec.ts` — **2 casos** (dados financeiros removidos; aviso de 30 dias/6 meses com os
  links). **469 Karma** no total (462 + 7 novos), nenhum teste enfraquecido.
- **Evidência do gate:** `bash scripts/verify-premium.sh` ✅ full (backend H2 **573**, `package` + `tsc`/build Angular
  + **469 Karma**, 0 falhas). `--postgres` **não se aplica**: nenhum arquivo de backend/banco/migration no diff.
  Sem dependência, gate ou CI alterados; Tarefas/Admin intactos.
- **Pendente do dono:** revisão jurídica, base legal/RIPD (B2 operador/transferência/região e exclusão não imediata),
  retenção completa da trilha (F3-T07) e assinatura do checklist 5.2b/§11 antes de ligar a flag.

## 13. Correções da rodada 1 (auditoria, 2026-12-02)

> **1 alto** (texto público prometia 6 meses para tentativas/login e registros de segurança, mas só a PII da trilha
> financeira é expurgada em 6 meses — DD-03; `tentativas_login`/`auditoria_admin`/`sessoes` não têm expurgo,
> R16/F3-T07) e médios de fidelidade/inventário/testes. **Nada de backend/job novo.** Decisões D376–D382.

- **[ALTO] Retenção fiel ao código:** a política e `/excluir-conta` deixam de prometer 6 meses para tentativas/login
  e registros do núcleo. Agora: tentativas de login mantidas enquanto a conta existir e removidas por e-mail na
  exclusão (`TentativaLoginRepository.deleteByEmailIgnoreCase`); auditoria administrativa mantida enquanto a conta
  existir, com autoria anonimizada na exclusão (`AuditoriaRepository.anonimizarAtor`) e IP/UA até a F3-T07; sessões
  válidas até expirar/revogar e removidas na exclusão (cascata de `usuarios`); **6 meses só para a PII da trilha
  financeira** (DD-03). O 5.2a ficou **aberto** e o 5.2b lista `tentativas_login`, `auditoria_admin` e `sessoes`
  (R16/F3-T07) como pendência do dono.
- **B2 no presente × backup não instalado:** a política diz "quando o backup externo estiver ativado"; o 5.2a
  registra que o texto descreve o desenho aprovado e a instalação é do dono. A 5.2b ganhou **DPA/cláusulas**,
  **região/país** e **mecanismo do art. 33** como itens explícitos.
- **"30 dias remoto":** a política passou a dizer "até 30 dias, conforme o ciclo de vida configurado"; checklist
  §2.1/§5.5 fixam o **lifecycle de 30 dias** como condição de release (incluindo versões ocultas) e o inventário/guia
  apontam a confirmação.
- **Armazenamento local/XSS:** §2, §9 e §13 declaram token, nome/e-mail do perfil e preferências no `localStorage`,
  retenção até logout/expiração e o risco de XSS mitigado por CSP/escape.
- **Inventário completo:** `chaves_idempotencia` (24 h, resposta JSON), `observacao` (2.000) e snapshot da trilha,
  logs do Nginx (`access`/`error`/`financas-access`, DD-07 e residual R21), sessões, backup em claro na falha de
  cifra e o armazenamento local; operadores com DPA/região/art. 33 pendentes.
- **Observação livre/minimização:** política, termos, inventário e o **hint do formulário de lançamento** avisam para
  não incluir dados sensíveis.
- **Exclusão assistida:** política e `/excluir-conta` explicam que a página **orienta** (a exclusão é no app ou pelo
  suporte), com resposta ao e-mail cadastrado, verificação de identidade, prazo de 15 dias e registro.
- **Perfil:** o modal de exclusão cita os dados financeiros e a trilha do espaço.
- **Testes:** `legal.component.spec.ts` separa a retenção da trilha financeira da do núcleo e verifica B2/cifra/
  "não é enviado em claro"/"fora do Brasil"; `excluir-conta.component.spec.ts` afirma **cada** dado removido e a
  exclusão assistida; `perfil.component.spec.ts` cobre o modal; `lancamentos.component.spec.ts` cobre o hint.
- **Baixos:** 8.1 com "462 na F1-T10; 469 após F1-T15"; §1 com o mapa DD-01..03 × DD-04..11; `SEGURANCA-LGPD` sem
  "marketing/IA"; "nesta página" em vez de e-mail; frase de isolamento; DD-10 "14/30 (30 remoto a confirmar)";
  "HTTPS app↔API"; gaps de verificação de idade/encarregado no RIPD/5.2b.
- **Evidência:** `npm test -- --watch=false --browsers=ChromeHeadless` e `bash scripts/verify-premium.sh` full (ver
  §12/LOG e `PROGRESS.md`). Nenhum arquivo de backend/banco/migration/dependência no diff.
