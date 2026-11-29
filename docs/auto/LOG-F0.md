# Log da fase F0 (modo autônomo — Desktop)

> Uma linha por sub-tarefa concluída neste repositório, na ordem de execução.
> `gate` = `bash scripts/verify-premium.sh` rodado pelo orquestrador depois do commit da parte.

| Parte | Risco | Commits | Gate | Revisores | Veredito |
|---|---|---|---|---|---|
| F0-T03-api | sim (contrato de API novo + configuração de módulo) | `1611473` feat(financas): adiciona feature flag e GET /api/modulos · `7abba06` fix: alinha 404 da flag e endurece a configuração · `655e1ee` fix: usa controle externo no 404 e normaliza ids de módulo | `--backend` ✅ (BUILD SUCCESS, 120 testes H2, 0 falhas/erros/skips) · `--postgres` ❌ por ambiente (Ryuk/Colima não monta o socket; sem SQL/migration nesta parte — coberto pelo job `web-postgres` no CI) | `reviewer` (2 rodadas: aprovado com ressalvas → correções aplicadas; 404 do guard provado contra o `ErrosApi` real, ids normalizados, flag com `strip()`/default) + `security-auditor` (sem achado bloqueante/alto) | Concluída |
| F0-T04-web | sim (toca shell/navegação existente de Tarefas) | `bf9bc39` feat(web): seletor de módulo e casca de Finanças · `747248f` fix: retomada do último módulo só na home · `eccad11` fix: corrige seletor e navegação de módulos · `d264189` fix: protege estado de módulos e melhora seletor | `--frontend` ✅ (tsc + `ng build` OK, **73 testes SUCCESS**; WARNING de budget inicial 656,43 kB vs aviso de 650 kB, erro só em 1 MB — dívida P2 registrada) | `reviewer` (2 rodadas: aprovado com ressalvas → correções aplicadas) + `security-auditor` (sem achado bloqueante/alto; cache de módulos por sessão e reset no logout corrigidos) | Concluída (web). `F0-T04-mobile` pendente no app |
