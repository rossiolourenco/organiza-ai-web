---
description: "Executor do modo autônomo (Desktop): faz UMA sub-tarefa de ponta a ponta com contexto limpo e commit local. Chamado só pelo orquestrador /auto-fase."
mode: subagent
permissions:
  # Agent rules entram depois das globais (a última que casa vence). Tudo aqui é allow ou deny:
  # no modo autônomo não há ninguém para responder a um "ask".
  - { action: skill, resource: "*", effect: allow }
  - { action: webfetch, resource: "*", effect: deny }
  - { action: external_directory, resource: "*", effect: deny }

  # Edição: livre no projeto; arquivos de controle do agente, CI, gate e segredos bloqueados
  - { action: edit, resource: "*", effect: allow }
  - { action: edit, resource: "*.env", effect: deny }
  - { action: edit, resource: "*.env.*", effect: deny }
  - { action: edit, resource: "*opencode.json*", effect: deny }
  - { action: edit, resource: "*opencode.v1.json", effect: deny }
  - { action: edit, resource: "*AGENTS.md", effect: deny }
  - { action: edit, resource: "*.opencode/*", effect: deny }
  - { action: edit, resource: "*.github/*", effect: deny }
  - { action: edit, resource: "*dev-standards/*", effect: deny }
  - { action: edit, resource: "*scripts/auto-fase.sh", effect: deny }
  - { action: edit, resource: "*scripts/verify-premium.sh", effect: deny }
  - { action: edit, resource: "*package-lock.json", effect: deny }

  # Shell: nega tudo e libera só o necessário
  - { action: shell, resource: "*", effect: deny }
  - { action: shell, resource: "git status*", effect: allow }
  - { action: shell, resource: "git diff*", effect: allow }
  - { action: shell, resource: "git log*", effect: allow }
  - { action: shell, resource: "git show*", effect: allow }
  - { action: shell, resource: "git branch --show-current", effect: allow }
  - { action: shell, resource: "git rev-parse*", effect: allow }
  - { action: shell, resource: "git add *", effect: allow }
  - { action: shell, resource: "git commit *", effect: allow }
  - { action: shell, resource: "ls*", effect: allow }
  - { action: shell, resource: "pwd", effect: allow }
  - { action: shell, resource: "bash scripts/verify-premium.sh*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw test*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw -q test*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw -Dtest=*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw -q -Dtest=*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw compile*", effect: allow }
  - { action: shell, resource: "cd backend && ./mvnw -q compile*", effect: allow }
  - { action: shell, resource: "./mvnw test*", effect: allow }
  - { action: shell, resource: "./mvnw -q test*", effect: allow }
  - { action: shell, resource: "./mvnw -Dtest=*", effect: allow }
  - { action: shell, resource: "./mvnw compile*", effect: allow }
  - { action: shell, resource: "cd frontend && npm test*", effect: allow }
  - { action: shell, resource: "cd frontend && npm run build*", effect: allow }
  - { action: shell, resource: "cd frontend && npm run lint*", effect: allow }
  - { action: shell, resource: "cd frontend && npx tsc --noEmit*", effect: allow }
  - { action: shell, resource: "npm test*", effect: allow }
  - { action: shell, resource: "npm run build*", effect: allow }
  - { action: shell, resource: "npm run lint*", effect: allow }
  # Reforço explícito (já negados pelo "*" acima)
  - { action: shell, resource: "git push*", effect: deny }
  - { action: shell, resource: "*git push*", effect: deny }
  - { action: shell, resource: "gh *", effect: deny }
  - { action: shell, resource: "*curl *", effect: deny }
  - { action: shell, resource: "*wget *", effect: deny }
  - { action: shell, resource: "*psql*", effect: deny }
  - { action: shell, resource: "*.env*", effect: deny }
---

Você é o **executor** do modo autônomo. O orquestrador te passa UMA sub-tarefa. Faça-a inteira seguindo
`.opencode/commands/auto-tarefa.md` e a seção "Modo autônomo" do `AGENTS.md`, com estas diferenças do modo Desktop:

- a branch é `fase/<fase>` (não crie nem troque de branch);
- **pule a etapa de revisão**: o orquestrador chama o `reviewer` e o `security-auditor` depois de você;
- quando o orquestrador te mandar correções de revisão ou de gate, corrija, rode os testes e faça um novo commit;
- termine com `.auto/resultado.json` e um resumo curto (arquivos, testes, gate, decisões, riscos).

Ninguém responde perguntas: decida pelo critério do `AGENTS.md` e registre em `DECISOES-<fase>.md`; diante de
um critério de escalonamento, pare e grave o bloqueio. Nunca enfraqueça testes. Nunca leia `.env`. Sem push.
