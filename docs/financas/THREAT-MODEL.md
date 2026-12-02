# Threat model — módulo Finanças (API, Web e Mobile)

- **Data:** 2026-11-29
- **Tarefa:** F0-T09 — spec `docs/specs/F0-T09-threat-model.md` · decisões em `docs/auto/DECISOES-F0.md` (D73–D80)
- **Modelo:** STRIDE leve (`dev-standards/04-security/threat-model-template.md`), adaptado ao Organiza Aí
  (`docs/financas/SEGURANCA-LGPD.md`, ADR-0002/0003/0005/0006/0007/0008/0009/0011).
- **Escopo:** tudo o que existe do módulo Finanças ao fim da Fase 0 — feature flag e `GET /api/modulos` (F0-T03),
  `espacos`/`espaco_membros` e criação automática do espaço (F0-T05), RLS, `ContextoEspacoRls`, roles de banco e
  verificação de startup (F0-T06), `Dinheiro`/erros/`auditoria_financeira`/`chaves_idempotencia` e
  `Idempotency-Key` (F0-T07), componentes de dinheiro/data e leitura de Problem Details no web (F0-T08), mais a
  borda herdada do núcleo (`AutorizacaoFilter`, sessão, CORS, `ErrosApi`) **na medida em que o módulo depende dela**.
  A seção Web cobre o cliente Angular; a seção Mobile cobre o que o app `organiza-ai` precisa validar.
- **Fora de escopo:** código de Tarefas/Admin (só o risco de regressão é considerado), operação da VM/Nginx/SSH,
  fornecedor de e-mail, app mobile ainda sem Finanças (a parte `F0-T09-mobile` revisa e assina a seção 8 no
  repositório `organiza-ai`), integrações futuras (IA, Open Finance) — tratadas como ameaças de fase futura.
- **Evidência usada:** gate completo (`bash scripts/verify-premium.sh`) com **394 testes H2 verdes** e **234 testes
  Karma verdes** em 2026-11-29 (rodada final da F1-T03-api);
  a suíte PostgreSQL (`PostgresIntegrationTests` + base RLS, **36 testes**) **não roda neste ambiente**
  (Ryuk/Colima) —
  os itens marcados **PG/CI** têm código e guarda estática, mas a prova em PostgreSQL 17 é pré-requisito do release.
- **Como ler o status:** `Mitigado` = implementado e provado no gate local · `Mitigado (PG/CI)` = implementado,
  prova depende de PostgreSQL real/CI · `Parcial (fase)` = parte implementada, resto tem fase dona ·
  `Planejado (fase)` = controle decidido, ainda não existe · `Futuro (fase)` = ameaça de fase futura, controle a
  desenhar · `Aceito (R#)` = risco registrado na seção 5 com "revisar em".

## 1. Fluxo de dados

```
Navegador (Angular)                         App Expo (organiza-ai)
  token em localStorage/sessionStorage        token em SecureStore
        │  HTTPS + Authorization: Bearer             │
        └──────────────────┬─────────────────────────┘
                           ▼
        Nginx (TLS 1.2/1.3, HSTS, frame DENY; CSP da SPA versionada/testada, aplicação na janela — §6; proxy 127.0.0.1:8080)
                           ▼
        AutorizacaoFilter — path normalizado, sessão (hash SHA-256), conta ATIVA, usuarioId (só query), form = 415
                           ▼
        ModuloFinancasInterceptor — flag desligada = 404 com os mesmos campos do de rota inexistente (instance difere)
                           ▼
        Controller /api/financas/** — @Valid DTO; espaço resolvido no servidor (EspacoPessoalService)
                           ▼
        Service @Transactional ──► ContextoEspacoRls.set_config(app.usuario_id, app.espaco_id,
                                                                app.transferencia_posse)  (SET LOCAL)
                           │
                           ├── IdempotenciaFinanceira ──► chaves_idempotencia (PK espaco_id+chave, resposta JSONB)
                           └── AuditoriaFinanceira (F1-T01) ──► auditoria_financeira (append-only, ip/user_agent)
                           ▼
        PostgreSQL 17 — role organiza_ai_app (NOSUPERUSER NOBYPASSRLS, não dono), RLS ENABLE+FORCE
                           ▲
        organiza_ai (dono/migração) · organiza_ai_backup (BYPASSRLS, só SELECT) ──► pg_dump ──► age ──► B2 (S3)
```

1. Web/app → HTTPS → Nginx → `127.0.0.1:8080` (a porta 8080 não responde externamente; PostgreSQL só em
   loopback).
2. `AutorizacaoFilter` autentica o Bearer, barra conta inativa e `usuarioId` divergente na **query string**,
   exige **JSON** em toda escrita com corpo sob `/api/**` (415 para form/multipart/`text/plain`/ausente/malformado,
   sem ler o corpo — allowlist de `Content-Type`) e aplica `no-store`/headers de segurança na resposta.
3. `ModuloFinancasInterceptor` responde 404 com a flag desligada, **depois** da autenticação.
4. No módulo, o espaço ativo vem da sessão + associação conferida pelo servidor — nunca de `espacoId` do cliente
   (ADR-0005); na F0-T05 a única rota real é `GET /api/financas/espaco`, que cria o espaço pessoal no primeiro acesso.
5. `ContextoEspacoRls` define as variáveis de sessão na transação corrente; sem transação, sem usuário, sem
   associação ou com espaço alheio falha fechado.
6. O banco aplica RLS `ENABLE`+`FORCE` com a role de runtime (sem dono, sem `BYPASSRLS`); a verificação de startup
   derruba o processo se a configuração permitir bypass.
7. Escrita financeira (F1-T01) passa por `IdempotenciaFinanceira` (leitura em transação própria + efeito e chave em
   `REQUIRES_NEW`) e grava a trilha na mesma transação do efeito (ADR-0008).
8. Exclusão de conta (`DELETE /api/usuarios/conta`) chama `ExclusaoContaModulo` no núcleo; o módulo apaga o espaço
   de dono único (com trilha/chaves em cascata) ou transfere a posse, com a marca `app.transferencia_posse`.
9. Backup/restauração usam role privilegiada fora do caminho da aplicação; o dump é cifrado com `age` (a chave
   privada fica **fora da VM**) e copiado ao B2 (S3) diariamente (`docs/DEPLOY-VM-BACKUP.md`, DD-10).
10. Fases futuras entram depois deste desenho: jobs (F2), anexos (F2), exportação/importação (F3), retenção (F3-T07),
    compartilhamento (F4), IA (F4-T02) e Open Finance (F4-T05).

## 2. Ativos

| ID | Ativo | Onde vive | Por que importa |
|---|---|---|---|
| A1 | Lançamentos, saldos, faturas, orçamentos, metas (Fase 1+) | PostgreSQL, tabelas com `espaco_id` | Dado financeiro e pessoal; vazamento/adulteração causa dano direto e perda de confiança |
| A2 | Espaço e vínculos (`espacos`, `espaco_membros`) | PostgreSQL, raiz do isolamento | Quem lê/escreve cada conjunto de dados; alvo de escalada |
| A3 | Sessão (Bearer opaco) e credenciais | Banco (hash SHA-256/BCrypt); cliente (token) | Roubo de sessão = acesso a tudo da conta, inclusive Finanças |
| A4 | Trilha `auditoria_financeira` | PostgreSQL, append-only | Prova de autoria/alteração; contém IP e user-agent (dados pessoais). Em espaço compartilhado, `ator_usuario_id` vira `NULL` se a conta do ator sair (`ON DELETE SET NULL`), perdendo a autoria |
| A5 | `chaves_idempotencia` (hash + resposta) | PostgreSQL | Evita duplicidade; a resposta pode conter dado financeiro |
| A6 | Configuração/segredos de banco e roles | Ambiente da VM, runbooks | Role errada torna a RLS decorativa; segredo vazado expõe o banco |
| A7 | Backups (`pg_dump`) | `.dump.age` na VM (14 dias) e no bucket privado do B2 | Cópia integral de todos os espaços, inclusive trilha; cifrada com `age` desde a F1-T14 (DD-10) |
| A8 | Disponibilidade da API | VM/Nginx/Spring/pool | Rajada de escrita ou transação presa derruba o uso |
| A9 | Estado da feature flag e roadmap | Propriedade + `GET /api/modulos` | Revela o que existe/está por vir; não é segredo, mas não é público |

**Dados pessoais (LGPD):** e-mail/nome da conta (núcleo), token de sessão, IP e user-agent na trilha. Base legal:
execução de contrato para os dados financeiros e de conta; legítimo interesse/segurança para IP/UA da trilha (a
confirmar no RIPD, item da seção 6). Minimização: o espaço não duplica nome/e-mail (`"Espaço pessoal"`); IP/UA são
cortados em 45/255 caracteres; nenhum valor/descrição financeira é logado.

## 3. Fronteiras de confiança

1. **Cliente (navegador/app):** não confiável — qualquer campo, header, id ou estado local pode ser forjado.
2. **Borda Nginx:** termina TLS e aplica HSTS/frame DENY; **aplicará** a **CSP da SPA versionada** (bloqueio no
   deploy; report-only no ensaio — F1-T13-web/DD-08; aplicação na janela) e encaminha para loopback.
3. **API Spring:** confiável, mas todo dado do cliente é entrada; ela é a única que resolve usuário/espaço.
4. **Banco PostgreSQL:** confiável; a RLS é a segunda camada e o `FORCE` alcança o dono.
5. **Operação/DBA/backup:** privilegiada (dono, `BYPASSRLS`, acesso à VM e aos segredos; a **chave privada do
   `age`** fica fora da VM, com o dono).
6. **Terceiros futuros (IA/Open Finance):** fora da fronteira atual; exigem minimização, contrato e consentimento.

## 4. Ameaças (STRIDE)

### Spoofing

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| S1 | Alguém pode se passar por outro usuário? | Token de sessão roubado (XSS, aparelho compartilhado, extensão) usado para acessar Finanças | Token opaco de 32 bytes (43 caracteres), hash SHA-256 no banco, expiração de 7 dias (máx. 30), revogação no logout/401; Bearer em header (cookies não são usados, então CSRF não se aplica hoje); API responde `no-store`; Nginx com HSTS/frame DENY documentados e **CSP da SPA versionada e testada** (aplicação na janela — §6/F1-T13-web); token nunca logado | Parcial (**R1**) — o elo fraco é o armazenamento no navegador; ver R1 |
| S2 | Alguém pode se passar por outro usuário/serviço? | Cliente troca `usuarioId`, `espacoId` ou id de recurso para agir como outra pessoa | `AutorizacaoFilter` recusa `usuarioId` divergente **na query string** (403) e aplica **allowlist JSON** em escritas com corpo (415, antes do controller e sem ler o corpo — fecha o IDOR de `@RequestParam usuarioId` por form, multipart e `Content-Type` malformado); espaço sempre resolvido no servidor (ADR-0005); `ContextoEspacoRls` confirma a associação; recurso de outro espaço responde 404 (ADR-0006) | Mitigado (`PremiumApiTests` 403 na query e `formComUsuarioIdDeOutroNaoRestauraTarefaAlheia`/`multipartComUsuarioIdDeOutroNaoRestauraTarefaAlheia`/`midiaMalformadaNaoRestauraTarefaAlheia` 415, além de Hábitos/Categorias; `EspacoFinanceiroApiTests` CA4, `ContextoEspacoRlsTests`, `AutorizacaoFilterParametrosTests`/`AutorizacaoFilterSegurancaTests`). **Dívida estrutural R18:** o `@RequestParam usuarioId` legado deve migrar para o usuário da sessão (F1-T10 ou tarefa própria) |
| S3 | Alguém pode se passar por outro usuário/serviço? | Injeção nos comandos que definem o contexto de RLS (`SET LOCAL`/`set_config`) | `set_config(?, ?, true)` com bind JDBC; nenhum valor concatenado; sem transação/conexão transacional falha fechado | Mitigado (`ContextoEspacoRlsTests`, `RlsMigrationTests`) |
| S4 | Um serviço pode se passar pela aplicação? | API sobe com role dona/superusuária/`BYPASSRLS` e a RLS vira decoração | `DB_USERNAME` sem default; `VerificacaoUsuarioRls` (padrão `true`) falha o boot se `current_user` for superusuário, tiver `BYPASSRLS` ou for dono de tabela financeira; runbook com `NOSUPERUSER NOBYPASSRLS` | Mitigado (PG/CI) — `ConfiguracaoRlsTests`, `PostgresRlsIsolationTests` CA1, `PostgresIntegrationTests` (Spring+JPA como `organiza_ai_app`) |
| S5 | Um serviço pode se passar pela aplicação? | Uso da role de backup (ou do dono) no caminho normal da aplicação | Runtime sempre com `organiza_ai_app`; backup em runbook separado com role dedicada só de leitura e script versionado (F1-T14) | Parcial (F1-T14) — `ConfiguracaoRlsTests` guarda o runbook e `BackupCriptografadoTests` o script; falta o checklist de deploy validar as credenciais em execução |
| S6 | Alguém pode se passar por outro usuário/serviço? | Forjar identidade em integrações futuras (IA, Open Finance) | Futuro: agregador homologado, tokens por usuário, assinatura/mTLS, escopo mínimo | Futuro (F4-T02/F4-T05) |

### Tampering

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| T1 | Alguém pode alterar dado importante? | Reescrever, apagar ou truncar a `auditoria_financeira` para esconder uma ação | `GRANT SELECT, INSERT` + `REVOKE UPDATE, DELETE, TRUNCATE` para `organiza_ai_app`; nenhuma política de UPDATE/DELETE de tabela; `TRUNCATE` revogado porque não passa pela RLS. **Exceção única (DD-03/ADR-0012, F1-T03):** `GRANT UPDATE (ip, user_agent)` (só colunas) e política `auditoria_financeira_expurgo_pii` limitada ao espaço em contexto, a linhas com mais de 6 meses e a novos valores nulos (o resto continua negado). **Defesa em profundidade:** trigger `trg_auditoria_financeira_somente_pii` (`BEFORE UPDATE`) compara `to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id'` com `OLD` (cobre coluna nova), recusa conteúdo fora de `ip`/`user_agent` e PII nova — vale até para um role com `UPDATE` de tabela; `ator_usuario_id` pode ir a `NULL` na exclusão de conta (FK `ON DELETE SET NULL`, UPDATE de RI que ignora a RLS) e nunca ser trocado. **Limite:** `auditoria_financeira.espaco_id` tem `ON DELETE CASCADE`, então apagar o espaço apaga a trilha — o append-only protege a aplicação, não a cascata (hoje o espaço pessoal; na Fase 4 apagaria a trilha de todos os membros) | Parcial (**R2**) — privilégio/`42501` provados em `PostgresRlsIsolationTests.trilhaAppendOnlyPorEspaco`/`expurgoDePiiDaTrilhaPorIdade`/`trilhaSomentePiiPorTrigger`/`IdempotenciaBaseTests`; a cascata e o ator nulo na exclusão de conta têm teste PG (`exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido`), a decisão do espaço compartilhado segue na F4-T01 |
| T2 | Alguém pode alterar dado importante? | Trocar a resposta gravada de uma chave de idempotência para devolver outro conteúdo no replay | `chaves_idempotencia` sem privilégio de UPDATE; a linha nasce completa com `resposta NOT NULL`; RLS por `app.espaco_id`; o hash é conferido no replay | Mitigado (PG/CI) — `PostgresRlsIsolationTests.chavesIdempotenciaPorEspaco`, `IdempotenciaBaseTests` |
| T3 | Alguém pode alterar parâmetro da requisição? | Duplo clique/reenvio aplica a criação duas vezes (lançamento, transferência, fatura) | `Idempotency-Key` 8–80 `[A-Za-z0-9._:-]`; hash SHA-256 de operação + corpo canônico; PK `(espaco_id, chave)` decide a corrida; replay devolve a resposta original **inclusive headers próprios** (`Location`, envelope `headers`); efeito e chave na mesma transação | Mitigado — `IdempotenciaFinanceiraApiTests` (replay, 422, 6 threads), `ContasFinanceirasApiTests.replayDaMesmaChaveNaoDuplica` (Location idêntico), `TransferenciasFinanceirasApiTests.idempotenciaDaCriacao` (mesmo `grupoId`, duas pernas, uma trilha por perna; conteúdo divergente 422; sem chave 400), `PostgresIntegrationTests.transferenciasPersistem...` (replay no PG), `JsonFinanceiroTests`, `ChaveIdempotenciaTests` |
| T4 | Alguém pode alterar parâmetro da requisição? | Reutilizar a mesma chave em outra rota para obter replay de outra operação | A operação entra no hash (`operacao + "\n" + canonico(corpo)`); mesma chave em outra operação é 422, não replay | Mitigado — `IdempotenciaFinanceiraApiTests.mesmaChaveEmOutraOperacaoFalha`, `JsonFinanceiroTests` |
| T5 | Alguém pode alterar dado importante? | Adulterar valor/moeda/data no corpo (float, moeda incompatível, data deslocada) para corromper saldo | Dinheiro em centavos `long` + moeda no valor; `HALF_UP` num único ponto; data `AAAA-MM-DD` sem fuso no cliente; cálculo autoritativo só no backend; a moeda da conta precisa ser a do espaço (422 `MOEDA_INCOMPATIVEL`); lançamento exige inteiro > 0, data civil 0001–9999, conta/categoria do espaço e natureza compatível; transferência exige valor > 0 até o teto, mesma moeda nas duas contas (422 `MOEDAS_DIFERENTES`), origem ≠ destino (422 `TRANSFERENCIA_MESMA_CONTA`) e sem categoria; saldo inicial e demais valores **de entrada** recusam fora de `±(2^53-1)` com 400 por campo (DD-05), então o cliente não recebe um número que não representa **para o que a API grava**. Agregados de saída (`/saldos`, `/resumo`) e dado legado acima do teto seguem como pendência registrada (F3-T03), com o cliente exibindo `—` | Mitigado para contas, lançamentos e transferências — `ContasFinanceirasApiTests.moedaDivergenteFalha`/`saldoInicialAceitaNegativoEZero`/`saldoAcimaDoTetoSeguroEh400`/`chaveIdempotenciaNaoEhConsumidaPeloSaldoInvalido`, `LancamentosFinanceirosApiTests.valorCentavosNosLimites`/`validacoesDeEntrada`/`naturezaDivergenteEh422`/`datasInvalidasSao400`, `TransferenciasFinanceirasApiTests.mesmaContaEh422`/`moedasDiferentesEMoedaIncompativel`/`limitesDaTransferencia`/`validacoesDeCamposObrigatorios`, `TransferenciasPropriedadesTests`, `LancamentoValorPropriedadesTests`, `DinheiroTests`, `dinheiro.spec.ts`, `data.spec.ts` |
| T6 | Alguém pode alterar dado em repouso/trânsito? | Gravar em espaço alheio alterando `espaco_id`/id de conta, categoria ou cartão (ou o par de uma transferência) | Espaço do servidor; ids do cliente conferidos no espaço; `WITH CHECK` das políticas; violação de política (`42501`); 404 para recurso alheio; a FK composta `(espaco_id, conta_id)` recusa perna de transferência apontando para conta de outro espaço e o índice único parcial impede duas pernas na mesma direção | Mitigado (PG/CI) — `PostgresRlsIsolationTests` CA6/A2/`transferenciasPorEspaco`, `ContextoEspacoRlsTests`, `ExclusaoContaEspacoTests`, `PostgresIntegrationTests.transferenciasPersistem...` (constraints da V012 + FK composta) |
| T7 | Alguém pode alterar dado em trânsito? | MITM entre cliente e API (proxy, Wi-Fi hostil) | HTTPS obrigatório (TLS 1.2/1.3), HSTS e 301 HTTP→HTTPS no Nginx (CSP da SPA versionada/testada, aplicação na janela — §6); CORS por allowlist; Bearer nunca em URL | Mitigado — HTTPS/HSTS documentados (`ErrosContratoComplementoTests` cobre CORS); sem pinning no app (**R14**) |
| T8 | Alguém pode alterar dado em repouso? | Manipular/apagar/substituir o backup ou o arquivo de dump na cópia remota | Backup/dump fora da aplicação, role dedicada de leitura, runbook de restauração; desde a **F1-T14/DD-10** o dump é cifrado com `age` antes de sair da VM, só o `.age` vai ao B2 e a chave privada fica fora da VM; **least privilege** (application key sem `deleteFiles`, só listar/escrever), **Versioning + Object Lock** no bucket, script só com `copyto` de um arquivo (nunca `copy`/`sync`) e **SHA-256 do `.age` guardado fora da VM** para conferir antes de decifrar (o `age` não autentica o remetente); retenção local de 14 dias e remota por lifecycle compatível com o lock | **Parcialmente mitigado** (**F1-T14**) — `BackupCriptografadoTests` guarda o hash/least privilege/só `copyto`; a instalação, a application key sem `deleteFiles`, o Versioning/Object Lock e o teste de restauração do arquivo baixado são do dono (**R3**; condição de release no checklist §2.1/§5.5) |
| T9 | Alguém pode alterar dado importante? | Importação OFX/CSV ou exportação corromper/injetar conteúdo | Futuro: validação de tipo/tamanho, dedup, lote desfazível, prefixo `'` em células que começam com `=+-@` | Futuro (F3-T03/F3-T04) |
| T10 | Alguém pode alterar dado importante? | Auto-promoção a `DONO`/troca de papel em `espaco_membros` | `INSERT`/`UPDATE` exigem espaço em contexto, o próprio usuário e que ele seja dono; `UPDATE` de `espacos` exige `app.transferencia_posse` | Mitigado (PG/CI) — `PostgresRlsIsolationTests` (auto-vínculo, vínculo em nome de outro, transferência) |
| T11 | Alguém pode alterar dado importante? | Duas edições simultâneas sobrescrevem uma à outra (lost update) | `@Version` nas entidades editáveis financeiras, com 409 `CONFLITO_CONCORRENCIA` na segunda gravação; `contas_financeiras` (F1-T01), `categorias_financeiras` (F1-T02), `lancamentos` (F1-T03) e as duas pernas de transferência (F1-T04) exigem a `versao` no `PUT` e traduzem o `OptimisticLockingFailureException`; a exclusão de perna de transferência pela rota individual é 422 (o par só muda junto) | Mitigado — `ContasFinanceirasApiTests.atualizacaoComControleOtimista`, `CategoriasFinanceirasApiTests`/`CategoriasFinanceirasConcorrenciaTests`, `LancamentosFinanceirosApiTests.atualizacaoComControleOtimista`, `LancamentosFinanceirosConcorrenciaTests` (versão vencida → 409 sem gravar), `LancamentosFinanceirosExclusaoConcorrenciaTests` (editar × excluir com barreira: 409 na exclusão perdedora, sem trilha), `TransferenciasFinanceirasConcorrenciaTests` (dois PUT com a mesma versão → 200/409; as duas pernas com o mesmo valor/versão e só a vencedora na trilha), `TransferenciasFinanceirasApiTests.rotaDeLancamentoRecusaPernaDeTransferencia`, mapeamento de tipos, 409 do núcleo em `ErrosContratoComplementoTests` |

### Repudiation

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| REP1 | Uma ação importante pode ser negada por falta de registro? | Negar criação/edição/exclusão de lançamento (inclusive as duas pernas de uma transferência) | `auditoria_financeira` com ator do contexto (`app.usuario_id`), operação, antes/depois, IP/UA, na mesma transação; append-only por privilégio (com a exceção de PII do ADR-0012). O escritor existe desde a F1-T01 (contas) e cobre categorias desde a F1-T02, lançamentos desde a F1-T03 e transferências desde a F1-T04 (uma linha por perna com `grupoTransferenciaId`/`direcaoTransferencia` no retrato). **Limite:** em espaço compartilhado, `ON DELETE SET NULL` no ator apaga a autoria quando a conta sai (F4-T01 decide pseudonimização × preservar id) | Parcial (F4-T01) — `AuditoriaFinanceiraService` + `ContasFinanceirasApiTests`/`CategoriasFinanceirasApiTests`/`LancamentosFinanceirosApiTests`/`TransferenciasFinanceirasApiTests` provam o escritor; `PostgresIntegrationTests.transferenciasPersistem...` prova as trilhas CRIAR/ALTERAR/EXCLUIR em par; tabela/políticas provadas no PostgreSQL |
| REP2 | Uma ação importante pode ser negada? | Negar que consultou/exportou dados financeiros | Não há trilha de leitura (minimização); acesso a dados fica no log de aplicação, não em trilha de negócio | Aceito (**R4**) |
| REP3 | Uma ação importante pode ser negada? | Negar a exclusão de conta (LGPD) | `DELETE /api/usuarios/conta` roda a remoção financeira na mesma transação e responde 204; espaço de dono único sai com vínculos/trilha | Parcial — `ContaApiTests`, `ExclusaoContaEspacoTests`, `EspacoFinanceiroFlagDesligadaTests`; prova de exclusão da trilha é decisão de retenção (**R2**) |
| REP4 | Uma ação importante pode ser negada? | Negar autoria de ação administrativa | `auditoria_admin` do núcleo (fora do módulo) permanece inalterada | Não aplicável (núcleo) |
| REP5 | Uma ação importante pode ser negada? | Atribuir ação a outro IP (X-Forwarded-For forjado) | `RequisicaoInfo` usa o primeiro XFF; a API fica atrás do Nginx (8080 fechada externamente); IP é dado acessório da trilha | Aceito (**R5**) — revisar no hardening do Nginx (F1-T10) |

### Information disclosure

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| I1 | Dado pode vazar para outro tenant? | Consulta financeira sem filtro de `espaco_id` devolver dado de outra pessoa | Filtro no código em todo repositório que lê tabela com `espaco_id` (ADR-0005; `EspacoRepository`/`MembroEspacoRepository`, `ContaFinanceiraRepository`, `CategoriaFinanceiraRepository`, `LancamentoFinanceiroRepository`) **e** RLS `FORCE` como segunda camada; usuário de banco não-dono; transferência busca o par por `(espaco_id, grupo_transferencia_id)` e o grupo alheio é 404 | Mitigado (PG/CI) — `PostgresRlsIsolationTests` (`contasFinanceirasPorEspaco`, `categoriasFinanceirasPorEspaco`, `lancamentosFinanceirosPorEspaco`, `transferenciasPorEspaco`), `LancamentosFinanceirosApiTests.isolamentoEntreUsuarios`/`contaECategoriaDeOutroEspacoSao404`, `TransferenciasFinanceirasApiTests.isolamentoEntreEspacos`, `PostgresIntegrationTests.transferenciasPersistem...` (B não edita/exclui o grupo de A), `RlsCoberturaMigracoesTests` |
| I2 | Dado pode vazar? | Consulta rodar sem contexto e devolver tudo | `current_setting(..., true)` nulo/`''` → política não casa nenhuma linha; `ContextoEspacoRls` falha fechado sem transação/usuário | Mitigado (PG/CI) — `PostgresRlsIsolationTests.semContextoNaoLeNada`, `ContextoEspacoRlsTests` |
| I3 | Dado pode vazar por erro/log? | 500/validação devolver stack trace, SQL, e-mail ou detalhe interno | `ErrosApi` responde 500 genérico com `correlationId`; `include-message=never`, `include-stacktrace=never`; `show-sql=false`; cliente ignora `detail`/5xx | Mitigado — `ErrosContratoComplementoTests` (500 sem detalhe), `ProblemasApiTests`, `problema-api.spec.ts` (500/502/200/302, bidi, limites) |
| I4 | Dado pode vazar por cache? | Resposta financeira ficar em cache de navegador/proxy/histórico | `Cache-Control: no-store` aplicado pelo `AutorizacaoFilter` em toda a API; F1 deve limpar estado financeiro no logout e recarregar sem cache | Parcial (F1-T01) — `ModulosApiTests` (no-store); teste de armazenamento do web falta |
| I5 | Dado pode vazar? | Módulo desligado revelar que existe por 404/405/415 | `GET`/escrita com a flag desligada respondem 404 com os mesmos campos de contrato (`status`, `code`, `title`, `type`, `message`, `detail` e `Content-Type`); **`instance` difere pelo path**. 405 (método decidido antes do handler) passa pelo `ModuloFinancasErrosResolver` e responde o mesmo 404, sem `Allow`/`Accept`. **415 de mídia é da allowlist global do `AutorizacaoFilter`**: escrita com corpo não JSON é 415 uniforme **antes do guard**, com a flag ligada ou desligada, sem revelar a rota; com a flag ligada o `ErrosApi` mantém o 415 do MVC | Mitigado — `ModulosApiTests` (mesmos campos × controle), `EspacoFinanceiroFlagDesligadaTests`, `ContasFinanceirasFlagDesligadaTests`/`CategoriasFinanceirasFlagDesligadaTests`/`LancamentosFinanceirosFlagDesligadaTests` (R7; o 405 continua 404 e o 415 de `text/plain` é uniforme) |
| I6 | Dado pode vazar para log? | Logar valor, descrição, e-mail, token ou SQL/parâmetros | `spring.jpa.show-sql=false`, `format_sql=false`; nenhum valor financeiro em log novo; a guarda estática varre o pacote `financas` e reprova log de valor/descrição/saldo/e-mail/senha/token/IP/UA; 500 registra correlação e stack no servidor, não no cliente | Mitigado — `LogFinanceiroGuardaTests` (inclui controle positivo e `show-sql`), `ErrosContratoComplementoTests` |
| I7 | Dado pode vazar? | PII da trilha (IP/UA) exposta a outro espaço ou sem prazo de guarda | RLS por `app.espaco_id`; IP cortado em 45 (`RequisicaoInfo`, igual ao `VARCHAR(45)`) e UA em 255; visível só na trilha do próprio espaço (F1); **IP/UA da trilha financeira anonimizados após 6 meses** pelo job no contexto de cada espaço (DD-03/ADR-0012), um espaço por transação e com trigger de defesa em profundidade; a trilha em si segue na F3-T07. **Fora do escopo desta tarefa:** IP/UA guardados em `sessoes`, `auditoria_admin` e `tentativas_login` (núcleo) continuam sem expurgo — risco **R16**, F3-T07; a política da F1-T15-web (rodada 1) foi corrigida para **não** prometer 6 meses a essas tabelas | Parcial (**R2**) — `RequisicaoInfoTests.ipComXForwardedForLongoEhLimitadoA45Caracteres`, `ExpurgoPiiAuditoriaTests`, `PostgresRlsIsolationTests.expurgoDePiiDaTrilhaPorIdade`, `PostgresIntegrationTests.aplicacaoConectadaComoUsuarioRestritoExecutaFluxoFinanceiro`; retenção da trilha na F3-T07 |
| I8 | Dado pode vazar? | Backup com `BYPASSRLS` contém todos os espaços | Role dedicada só de leitura, fora da aplicação; senha em ambiente; acesso ao arquivo restrito à VM; **desde a F1-T14/DD-10** o dump é cifrado com `age` (chave privada fora da VM) e só o `.age` vai ao B2; o dump em claro é apagado após a cifra | Parcial (**F1-T14**) — artefatos versionados + `BackupCriptografadoTests`; instalação/restauração e retenção completa da trilha na F3-T07 |
| I9 | Dado pode vazar? | `chaves_idempotencia` guarda a resposta (dado financeiro) por tempo indeterminado | RLS por espaço; PK por espaço; expurgo de 24 h no contexto do espaço a cada nova chave | Mitigado — `ExpurgoChavesIdempotenciaTests` (25 h sai, recente e de outro espaço ficam); a chave só é removida quando o espaço volta a escrever |
| I10 | Dado pode vazar? | Conta autenticada descobre o roadmap por `GET /api/modulos` | Exige Bearer e conta ativa; a flag não é segredo e o corpo só diz `tarefas`/`financas`; `no-store` | Aceito (**R10**) — revisar no checklist 4.0 (F1-T10) |
| I11 | Dado pode vazar? | Enumeração de contas, lockout remoto, cadastro sem rate limit (núcleo, pré-existente) | Login devolve o mesmo 401 sem revelar existência; bloqueio temporário existe; cadastro não tem rate limit | Aceito (**R11**) — tarefa de segurança do núcleo até 2026-12-15 |
| I12 | Dado pode vazar na exportação? | Exportação CSV/XLSX/PDF vazar de outro espaço ou injetar fórmula | Futuro: mesma resolução de espaço/RLS, prefixo `'` em `=+-@`, sem link público, arquivo de vida curta | Futuro (F3-T03) |
| I13 | Dado pessoal pode vazar para terceiro? | IA de categorização enviar descrição/valor a um provedor sem controle | Futuro: opt-out, payload mínimo (descrição normalizada + valor), sem PII, contrato/RIPD | Futuro (F4-T02) |
| I14 | Credencial de terceiro pode vazar? | Open Finance expor token do agregador ou permitir escopo excessivo | Futuro: agregador homologado, criptografia em nível de campo, revogação, escopo mínimo | Futuro (F4-T05) |
| I15 | Dado pode vazar por anexo? | Anexo de lançamento com URL pública ou tipo falsificado (F2) | Futuro: armazenamento privado, acesso autenticado, validação de tipo real/tamanho, sem bucket público | Futuro (F2-T11) |

### Denial of service

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| D1 | Dá para esgotar recurso? | Corpo/valor gigante, quantidade enorme de parcelas ou lista de rateio grande | Dinheiro em `long` com estouro de domínio e **teto de negócio de R$ 100 bi** (`LimiteValorLancamento`, 400 acima); limite de corpo de 64 KB no declarado (`Content-Length` → 413 `CORPO_MUITO_GRANDE`) **e no chunked** (filtro drena 64 KB + 1 e responde o mesmo 413); o 413 consulta a cota das escritas e, com a cota esgotada, responde 429 `MUITAS_REQUISICOES` + `Retry-After` (sem contar duas vezes), então não há flood grátis; o `FormContentFilter` está desligado e a **allowlist JSON recusa form, multipart, texto, mídia ausente/malformada em escrita com corpo** com 415 pelos cabeçalhos, sem ler o corpo (além do IDOR, evita o parse de form/multipart antes do 401/limite); PUT/PATCH de formulário sem token é 401 **sem** drenar o corpo (DoS pré-auth); descrição/observação limitadas (200/2000, sem `<>`); o teto de parcelas entra com a F2-T04 (ainda não há parcelamento) | Mitigado (F1-T03) — `LancamentosFinanceirosApiTests.corpoAcimaDoLimiteEh413`/`corpoChunkedAcimaDoLimiteEh413`/`limitesDeTextoEDatas`/`valorCentavosNosLimites`, `LancamentoValorPropriedadesTests` (teto), `LimiteEscritasFinanceirasApiTests.corpoGrandeConsomeCota`/`formDeclaradoAutenticadoEh415`/`formChunkedAutenticadoEh415`, `LimiteCorpoFinancasFiltroTests`/`LimiteCorpoChunkedCotaTests`, `AutorizacaoFilterSegurancaTests.formSemTokenNaoDrenaOCorpo`; teto de parcelas em F2-T04 |
| D2 | Dá para esgotar recurso? | Importação gigante (OFX/CSV) | Futuro: limite de tamanho/linhas, processamento em lote assíncrono, lote desfazível | Futuro (F3-T04) |
| D3 | Dá para esgotar recurso? | Busca/relatório caro sem paginação | Consulta paginada por cursor `(data,id)` com `limite` 50/100 e busca limitada à página (`Locate` full scan do espaço); a rota legada sem filtros tem teto de 1.000 (422 acima) e não carrega além disso; índices começam por `espaco_id` (V011/V008) | Mitigado parcialmente (F1-T06) — `/consulta` + teto legado (`LancamentosConsultaApiTests.volumeDaLista`); a remoção da rota legada e a medição de busca/relatórios ficam com F1-T10/F3 |
| D4 | Dá para esgotar recurso? | Rajada de escritas financeiras sem limite por conta/IP | Rate limit em memória de 60 escritas/min por conta (DD-02) em `/api/financas/**`, 429 `MUITAS_REQUISICOES` + `Retry-After`; leituras fora; a PK de idempotência limita o efeito | Mitigado — `LimiteEscritasFinancasTests`, `LimiteEscritasFinanceirasApiTests` (429, `Retry-After`, GET fora, cota por conta); multi-instância é decisão futura (R6) |
| D5 | Dá para esgotar recurso? | Flood na mesma `Idempotency-Key` segurando conexões | Transação curta (efeito + 1 `INSERT`); PK decide; perdedora faz rollback; corrida de 6 threads testada | Parcial (F1-T01) — **R6**; `IdempotenciaFinanceiraApiTests.corridaComMesmaChaveExecutaUmaVez` |
| D6 | Dá para esgotar recurso? | Job/importação segurando transação e esgotando o pool | Futuro: jobs idempotentes, lotes pequenos, ADR de trava distribuída antes da F2-T05 | Futuro (F2-T05/F3-T04) |
| D7 | Dá para esgotar recurso? | Primeiro acesso (`GET /api/financas/espaco`) criar espaço em massa | Uma criação por conta (UNIQUE `dono_usuario_id`), rota autenticada e sob a flag; corrida resolvida por releitura | Mitigado — `EspacoPessoalServiceTests` (6 threads), `EspacoPessoalClassificacaoTests` |
| D8 | Dá para esgotar recurso? | Restauração de backup lenta/indisponibilidade | Runbook de backup/restauração e smoke test documentados; o teste do **arquivo baixado** e o RTO ≤ 4 h estão no guia §7; monitoramento é operação | Parcial (F1-T14) — validar no checklist de release 4.0 (§2.1) |

### Elevation of privilege

| ID | Pergunta | Ameaça identificada | Mitigação | Status |
|---|---|---|---|---|
| E1 | Usuário comum pode executar ação de admin ou de outro tenant? | Acessar `/api/admin/**` ou dados de outro espaço | `AutorizacaoFilter` exige papel administrativo; RLS e filtro por espaço; bypass de path fechado | Mitigado — `AutorizacaoFilterSegurancaTests`, `AdminApiTests`, `PostgresRlsIsolationTests` |
| E2 | Usuário comum pode virar dono de espaço alheio? | Auto-vínculo `DONO` com `app.espaco_id` alheio | `WITH CHECK` exige espaço em contexto **e** o próprio usuário **e** que ele seja dono do espaço; `definirEspaco` confirma a associação antes de aplicar o contexto | Mitigado (PG/CI) — `PostgresRlsIsolationTests.autoVinculoEmEspacoAlheioFalha`, `ContextoEspacoRlsTests` |
| E3 | Membro pode assumir/apagar o espaço? | `LEITOR`/`EDITOR` apagar espaço ou trocar o dono | `espacos` lê só o dono (ou o espaço marcado em `app.transferencia_posse` durante a troca, porque o `SELECT` também vale para a linha nova do `UPDATE`), altera/apaga só o dono; troca de dono exige `app.transferencia_posse` do próprio espaço | Mitigado (PG/CI) — `PostgresRlsIsolationTests.membroNaoApagaNemAssumeEspacoAlheio`, `transferenciaDePosseExigeMarca`, `ExclusaoContaEspacoTests` |
| E4 | Um bug/comprometimento da API escala privilégio? | Contexto definido no servidor com espaço errado (ou papel ignorado) | `definirEspaco` confere a associação no banco; a RLS protege o *tenant*, não o papel dentro do espaço; papel é regra de aplicação | Aceito (**R8**) — revisar em F4-T01 |
| E5 | Cliente pode forçar o módulo? | Editar `localStorage`/estado do app para "ligar" Finanças ou abrir `/financas` | O servidor decide (404 com a flag desligada); o guard do web redireciona para `/home` em falha/desligado; a preferência local só escolhe módulo já habilitado | Mitigado — `financas.guard.spec.ts`, `modulos.service.spec.ts`, `ModulosApiTests` |
| E6 | Configuração pode desligar a defesa? | `app.rls.exigir-usuario-restrito=false` em produção | Padrão `true`; teste estático guarda o padrão e os runbooks; desligar é decisão de teste/diagnóstico | Aceito (**R13**) — checklist de deploy (F1-T10) |
| E7 | Entrada malformada vira execução? | SQL injection por header `Idempotency-Key`, query ou id | Header validado por charset/tamanho, hash e comandos parametrizados; DTOs `record` + `jakarta.validation` (criação/atualização de conta); nenhuma entidade na borda; JSON de trilha/replay só com header token válido | Mitigado para contas — `ContasFinanceirasApiTests.validacoesDeEntrada`, `ChaveIdempotenciaTests`/`IdempotenciaFinanceiraApiTests`, `JsonFinanceiroTests.headersDoEnvelopeSaoValidados`; os próximos DTOs seguem o padrão |
| E8 | Credencial de banco vira escalada? | Segredo de role privilegiada no repositório/bundle | Segredos só em ambiente (`.env` nunca lido/commitado); runbooks usam `<segredo>`; verificação de startup barra role ampla; na **F1-T14** a senha da role de backup e a application key do B2 ficam `0600` e a chave privada do `age` **não** está na VM | Parcial (F1-T14) — `ConfiguracaoRlsTests` + `BackupCriptografadoTests`; **R3** para o backup |

### Supply chain (transversal às seis categorias)

Não é uma categoria STRIDE, mas é vetor de **T**ampering/**I**nformation disclosure/**E**levation: uma dependência
ou Action comprometida executa com o mesmo privilégio da API. Controles: lockfiles versionados
(`frontend/package-lock.json`; versões fixadas no `backend/pom.xml`), auditoria de dependências no CI
(`npm audit`/`mvn dependency:tree` e alertas do Dependabot), Actions com `permissions` mínimas e versões fixadas,
`DEV_STANDARDS_TOKEN` restrito ao submódulo, nenhuma dependência nova sem aprovação e conferência no registro
oficial (`dev-standards/04-security/supply-chain.md`). Status: **Parcial (F1-T10)** — conferir a auditoria e a
pinagem no checklist de release 4.0; a F0-T09 não introduziu dependência.

## 5. Riscos aceitos

| ID | Risco | Severidade | Aberto no lançamento 4.0? | Motivo | Revisar em |
|---|---|---|---|---|---|
| R1 | Token de sessão do web em `localStorage`/`sessionStorage` (e não cookie `HttpOnly`) | Baixo | Sim (aceito) | É o desenho atual do núcleo (Tarefas/Admin usam o mesmo); migrar afeta todos os clientes e exige CSRF. Mitigado por token opaco/hash, expiração, `no-store`, HSTS/frame DENY documentados, **CSP da SPA versionada e testada** (bloqueio no deploy, report-only no ensaio; aplicação na janela — F1-T13-web/DD-08), sanitização de erro e proibição de `innerHTML`. O mesmo `localStorage` guarda **nome/e-mail do perfil** e preferências (PII; a política da F1-T15-web declara o armazenamento local, a retenção até logout/expiração e o risco de XSS) | **DD-09 (2026-12-02): mantido na 4.0**, mitigado pela CSP; migrar para cookie `HttpOnly` + CSRF/BFF em tarefa de segurança do núcleo **depois da 4.0**, junto da P13/P15 |
| R2 | Retenção da `auditoria_financeira` (e da PII IP/UA) sem prazo definido; a cascata de `espaco_id` apaga a trilha | Médio | Sim (retenção completa); escritor, cascata e expurgo de PII cobertos | A trilha nasce na V008; o escritor (`AuditoriaFinanceiraService`) e o teste da cascata entraram na F1-T01, e o **expurgo de IP/UA após 6 meses** na F1-T03 (DD-03/ADR-0012, por espaço e com grant de coluna). Resta a retenção completa da trilha e a decisão `SET NULL`/pseudonimização do `espaco_id` × `RESTRICT` + expurgo na exclusão; na Fase 4 a cascata apagaria a trilha de todos os membros | F3-T07 (retenção) e F4-T01 (trilha do espaço compartilhado); PII ✅ F1-T03 |
| R3 | Backup com `BYPASSRLS`, sem criptografia em repouso definida | Médio | **Sim, até a instalação/restauração pelo dono** — artefatos entregues e testados na F1-T14 | É a única forma de dump completo sob `FORCE`; a role é dedicada, só de leitura e fora da aplicação. O script cifra com `age` **antes de sair da VM**, apaga o dump em claro, envia só o `.age` ao B2 e mantém 14 dias local (lifecycle remoto recomendado em 30). A chave privada do `age` fica **fora da VM, com o dono**; perdê-la perde os backups (por desenho). **Falta o dono instalar, rodar o primeiro backup e restaurar o arquivo baixado** (guia §7) para o risco fechar de fato | F1-T14 (artefatos + `BackupCriptografadoTests`); dono na janela (checklist §2.1/§5.5); retenção completa da trilha na F3-T07 |
| R4 | Sem auditoria de leitura, exportação e respostas 401/403 | Baixo | Sim (trilha completa na F3-T07); mínimo na F1-T01 | Minimização de dados e custo; a trilha cobre escrita (ADR-0008). Mínimo: registrar exclusão/exportação no log de aplicação na F1-T01 | F1-T01 (mínimo) e F3-T07 (trilha de leitura/exportação) |
| R5 | `X-Forwarded-For` forjável na trilha (primeiro valor) | Baixo | Sim (baixo, aceito) | A API fica atrás do Nginx e a porta 8080 não responde externamente, mas o Nginx acrescenta o IP do proxy ao header e o primeiro valor pode vir do cliente; IP é acessório e truncado. A trilha da F1-T01 já grava IP/UA via `RequisicaoInfo` (45/255) | F1-T10 / hardening do Nginx (`real_ip`/`X-Real-IP`) |
| R6 | Sem rate limit nas rotas de escrita financeira | Médio | Não — implementado na F1-T01 (uma instância) | A partir da F1-T01, 60 escritas/min por conta em `/api/financas/**` (DD-02), contador em memória, 429 + `Retry-After`, leituras fora do limite. Com mais de uma instância do backend o contador é por instância — trava distribuída é decisão futura | F1-T01 ✅ (`LimiteEscritasFinancasTests`, `LimiteEscritasFinanceirasApiTests`); multi-instância no ADR de jobs/multi-instância antes da F2-T05 |
| R7 | 405/415 revelam que a rota `/api/financas/**` existe com a flag desligada | Médio | Não — ajustado na F1-T01/F1-T03 | 405 do mapping vira o mesmo 404 do guard pelo `ModuloFinancasErrosResolver`, sem `Allow`/`Accept`. **415 de mídia não depende da rota nem da flag**: a allowlist JSON do `AutorizacaoFilter` responde 415 uniforme antes do guard para escrita com corpo não JSON; com a flag ligada o contrato segue o do MVC | F1-T01 ✅ (`ContasFinanceirasFlagDesligadaTests.metodoEMidiaNaoVazamORecurso`) e F1-T03 ✅ (`CategoriasFinanceirasFlagDesligadaTests`/`LancamentosFinanceirosFlagDesligadaTests`; `text/plain` agora é 415 da borda) |
| R8 | O contexto de RLS é confiado ao servidor; papel (`DONO`/`EDITOR`/`LEITOR`) no espaço é regra de aplicação | Médio | Não — inalcançável até F4-T01 | A RLS protege *tenant*; um bug que abra contexto de espaço ao qual o usuário pertence não é revalidado por política dentro do espaço | F4-T01 (espaço compartilhado) |
| R9 | `chaves_idempotencia` guarda a resposta financeira sem expurgo agendado | Médio | Não — expurgo implementado na F1-T01 | A cada nova chave do espaço, as chaves com mais de 24 h do mesmo espaço são apagadas na mesma transação (contexto de `app.espaco_id`, sem job nem contexto privilegiado). Espaço sem novas escritas mantém as chaves antigas até a próxima escrita (dado do próprio usuário, inacessível a outros) | F1-T01 ✅ — `ExpurgoChavesIdempotenciaTests`; retenção da trilha segue na F3-T07 |
| R10 | `GET /api/modulos` revela a existência do módulo a qualquer conta ativa | Baixo | Sim (aceito) | A flag não é segredo; exige autenticação e o corpo não traz dado pessoal | F1-T10 — checklist de release 4.0 (2026-12) |
| R11 | Enumeração no login, lockout remoto e cadastro sem rate limit (núcleo) | Médio | Sim — depende de tarefa do núcleo | Pré-existentes e fora do módulo; login já devolve 401 sem revelar existência | Tarefa de segurança do núcleo (criar no roadmap até 2026-12-15) |
| R12 | `IllegalArgumentException` refletida em 400 e stack trace no log de 500 | Baixo | Sim — depende de tarefa do núcleo | Pré-existentes do núcleo; nenhum valor financeiro passa por esse caminho hoje | Tarefa de segurança do núcleo (criar no roadmap até 2026-12-15) |
| R13 | `app.rls.exigir-usuario-restrito=false` desliga a verificação de startup | Médio | Não — checklist de deploy (F1-T10) | Kill switch de diagnóstico; padrão `true` e runbooks proíbem em produção | F1-T10 / janela de deploy 4.0 (2026-12) |
| R14 | App sem certificate pinning | Baixo | **Sim (aceito até o 4.0)** — ratificado pelo dono em 2026-11-29; revisado na F1-T10 em 2026-12-01 | HTTPS + trust store do SO é o padrão atual; pinning mal mantido derruba o app na renovação do certificado (Let's Encrypt, 90 dias); o app ainda não exibe dado financeiro real. A F1-T10 manteve o aceite e deixou a decisão final no build 4.0 do `organiza-ai` (`CHECKLIST-RELEASE-4.0.md` §10.1) | **Build 4.0 do app** (F1-T01-mobile/3.4) — checklist de release 4.0 §10 |
| R15 | PostgreSQL 17 sem TLS entre API e banco | Baixo | **Não — dispensado pela DD-10** (2026-12-02) | A conexão é loopback (`127.0.0.1`/`::1`) e o PostgreSQL não escuta fora da máquina (`DEPLOY-VM-SECURITY`); sniff exige root local. O dono decidiu que TLS e gestão de certificado/rotação não se justificam nesta topologia; reavaliar se o banco sair da mesma máquina | DD-10 (`DECISOES-DONO.md`); revisão de infraestrutura se a topologia mudar |
| R16 | IP/user-agent guardados em `sessoes`, `auditoria_admin` e `tentativas_login` sem prazo de expurgo | Baixo | Sim (aceito até a F3-T07) | O expurgo desta fase cobre só a PII da `auditoria_financeira` (DD-03); as tabelas do núcleo guardam IP/UA para segurança/sessão e entram na retenção completa (F3-T07) junto da trilha financeira. Não há rota que leia essas colunas no módulo. **F1-T15-web (rodada 1):** o texto público foi corrigido para dizer a verdade (tentativas removidas por e-mail na exclusão, autoria da auditoria administrativa anonimizada, sessões até expirar/revogar; **6 meses só** para a PII da trilha financeira) e a **5.2b** lista `tentativas_login`/`auditoria_admin`/`sessoes` como pendência do dono antes de ligar a flag | F3-T07 (retenção/expurgo de PII e da trilha); checklist §5.2b/§5.4 |
| R17 | Stack trace de um 500 pode conter a linha SQL com valores em `PSQLException` (ex.: um INSERT/UPDATE que falhe de forma inesperada) | Baixo | Sim (aceito; log global do núcleo não muda nesta tarefa) | O log completo fica no servidor (não vai ao cliente: `server.error.include-stacktrace=never`, Problem Details sem detalhe) e o caminho é raro/induzido; o guarda de log cobre as chamadas explícitas, não a mensagem de exceção do driver. Desligar/sanitizar o stack trace global é mudança de diagnóstico do núcleo e será avaliada com o dono | F1-T10 / dono do produto (revisar no checklist de release 4.0, 2026-12) |
| R18 | Estrutura legada de `@RequestParam Long usuarioId` em Tarefas/Hábitos/Categorias: o usuário ainda é aceito do cliente, não derivado da sessão; a segurança depende da borda (query × corpo) e de futuros carve-outs | Médio | Não — mitigado pela allowlist JSON; dívida estrutural registrada | A allowlist JSON do `AutorizacaoFilter` recusa form/multipart/mídia inválida em escrita com corpo, e a query divergente é 403; porém um carve-out futuro (ex.: importação multipart) ou uma rota nova que leia `getParameter` pode reabrir a impersonação. Trocar os controllers/serviços para `request.getAttribute("usuarioAutenticado")` (e ajustar o contrato com Web/Mobile) remove a dependência da borda | **F1-T10 ou tarefa própria de segurança** (registrada em `DECISOES-F1` D107 e na spec F1-T03 §11) |
| R19 | Busca textual da F1-T06 é full scan do espaço e a leitura não tem rate limit | Baixo | Sim (aceito) | A consulta é limitada a 100 linhas por página e o volume é pessoal; não há índice de texto nesta fase. A ferramenta de medição da F1-T12 (`scripts/carga-financas.sql` + `scripts/medir-p95-financas.mjs`) mede o pior caso com 10 mil lançamentos; a decisão de `pg_trgm`/`unaccent`/limite de leitura só sai com o número do ensaio (DD-06) | **F1-T12** (ferramenta entregue; medição no ensaio é do dono); D195 |
| R20 | Cursor de paginação e ids do histórico são forjáveis/globais | Baixo | Sim (aceito) | O cursor é opaco mas construído de `data:id`; forjá-lo só devolve linhas do **próprio espaço** (sem vazamento). Os ids de `auditoria_financeira` são globais e o histórico os expõe; não há conteúdo de outro espaço. O autor aparece como `Usuário #id`; a **F4** revisa numeração/escopo e passa a exibir nome/apelido do autor (D213) | F4 (espaço compartilhado; D195/D213) |
| R21 | Texto de busca (`?texto=`) pode ser registrado no `access.log` do Nginx | Baixo | Sim (aceito) | O texto não vai para a URL do SPA/bookmark/histórico do navegador (D196/W4), mas a chamada `GET /api/financas/lancamentos/consulta?texto=...` é feita pela API e o Nginx registra a query string; não há como mascarar no cliente sem mudar o contrato. O dado é do próprio espaço e o log fica no servidor. **Mitigação decidida (DD-07) e versionada na F1-T13-web:** `log_format` sem query + `access_log` dedicado em `/api/financas/` (`docs/deploy/nginx/financas-*`); o risco só fecha quando o dono aplicar na janela. **Residual (M2):** o `error.log` em 5xx/timeout/499 ainda registra a linha inteira (com a query) — suprimir exigiria baixar o nível/reescrever a mensagem e perderia o detalhe do erro de upstream; a **P6** exige conferir os dois logs e o residual fica **aceito (baixo)** enquanto o log não for centralizado/exportado | **Infraestrutura/F1-T13-web** (`log_format` versionado; aplicação + conferência do `error.log` na janela), registrado em D204 |
| R22 | Resumo financeiro (F1-T08) agrega por conta/categoria em várias consultas de leitura, sem rate limit de leitura | Baixo | Sim (aceito) | Leitura pura, escopada ao espaço e sem carregar lançamento (exceto as ≤10 próximas); o custo cresce com o número de contas (2 chamadas ao cálculo de saldos × 2–3 agregações por conta + 3 agregações fixas) e o volume pessoal do MVP é pequeno. A medição de p95 com 10 mil lançamentos (RNF-02) e a avaliação de consulta única/limite são da F1-T12 (ferramenta entregue; o número é do dono no ensaio) | **F1-T12** (ferramenta entregue; medição no ensaio é do dono — DD-06; D155/D248) |

## 6. Itens que dependem de decisão do dono

1. ✅ **Decidido (DD-09, 2026-12-02).** **Autenticação do web:** mantido o **Bearer em `localStorage`** na 4.0
   (mitigado pela CSP da DD-08/P8); a migração para cookie `HttpOnly` + CSRF/BFF é **tarefa própria do núcleo
   depois da 4.0**, junto da P13/P15. Afeta Tarefas e Admin, então não é decisão do módulo.
2. ✅ **Decidido e implementado (DD-03/ADR-0012).** **Retenção da trilha e da PII (IP/UA), a cascata de `espaco_id` e o que deve acontecer com a trilha na
   exclusão de conta:** a PII é anonimizada após 6 meses pelo job por espaço (F1-T03); a decisão completa da
   retenção da trilha, `SET NULL`/pseudonimização × `RESTRICT` + expurgo na exclusão e o espaço compartilhado é
   F3-T07/F4-T01. O escritor da trilha já existe (F1-T01/F1-T02/F1-T03).
3. ✅ **Decidido em `DECISOES-DONO.md` (DD-02).** **Rate limit das escritas financeiras:** limite por conta/IP, janela, resposta 429 e bloqueio (F1-T01, R6).
4. ✅ **Decidido (DD-10) e implementado no repositório na F1-T14.** **TLS entre API e PostgreSQL e criptografia do
   backup em repouso:** TLS **dispensado** (PostgreSQL só em loopback na mesma VM) e backup cifrado com `age` +
   cópia diária no B2 (S3), chave privada fora da VM. **Falta o dono instalar, rodar e restaurar o arquivo baixado**
   (`DEPLOY-VM-BACKUP.md` §2–§9); até lá a criptografia não conta como mitigação ativa no status.
5. ✅ **Decidido (DD-08) e versionado/testado na F1-T13-web.** **CSP da SPA:** a política está em
   `docs/deploy/nginx/csp-spa-{report-only,bloqueio}.conf` (bloqueio × ensaio), com runbook em
   `docs/financas/CSP-E-NGINX.md` e verificação `cd frontend && npm run build && npm run build:verificar-csp`
   (build de produção aberto no Chrome sob a política + controle negativo). A DD-09 manteve o Bearer em
   `localStorage`, mitigado pela CSP. **Resta a aplicação no host e a validação no ensaio** (dono, janela de
   deploy) — até lá ela **não** conta como mitigação ativa no status.
6. ✅ **Decidido (DD-11, 2026-12-02).** **IA (F4-T02) e Open Finance (F4-T05):** fora da 4.0; fornecedor, base
   legal/consentimento, payload permitido e RIPD são decisão da Fase 4. O texto público (`/privacidade`, `/termos`)
   declara que a versão 4.0 não se conecta a bancos, não movimenta dinheiro e não usa Open Finance (F1-T15-web).
7. **Habilitação de Finanças em produção:** executar a janela `roles/GRANT` → V006 → V008/V009/V010 → backend 4.0 com
   `organiza_ai_app` → V007 → smoke test, com backup validado (`docs/DEPLOY-VM-POSTGRESQL.md` §3.1).
8. ✅ **Decidido em `DECISOES-DONO.md` (DD-01): mantida a chave única por espaço.** **Escopo da `Idempotency-Key`:** manter chave única por espaço (RN-100, 422 em outra operação) ou permitir a
   mesma chave em operações diferentes (exigiria mudar a PK e a RN).

## 7. Web (`frontend/src/app/financas/` e shell)

**O que já existe:** `ModulosService` lê `GET /api/modulos` uma vez por sessão com timeout de 5 s e falha fechada;
`financasGuard` manda para `/home` com a flag desligada; o seletor não reserva espaço nem altera Tarefas; a
preferência do último módulo é local ao aparelho; `traduzirErroApi` só usa `message` de 4xx, ignora `detail`/5xx,
higieniza controles/bidi e limita campos; os campos de dinheiro/data não usam ponto flutuante nem `Date`;
`chaveIdempotencia` usa `crypto.randomUUID` → `crypto.getRandomValues` e só cai em tempo + contador local num
ambiente sem Web Crypto (A1).

| ID | Ameaça específica do web | Mitigação/estado | Teste |
|---|---|---|---|
| W1 | XSS (dependência, erro do servidor, conteúdo colado) rouba o token (R1) | Angular escapa interpolação; nenhum `innerHTML`; `message` sanitizada; HSTS/frame DENY documentados e **CSP da SPA versionada e testada** (bloqueio no deploy/report-only no ensaio; aplicação na janela — F1-T13-web); API com `default-src 'none'` | `problema-api.spec.ts` (sanitização/limites), `resumo.component.spec.ts` (descrição/categoria com HTML são exibidas como texto), revisão de template; `scripts/verificar-csp-financas.mjs` (build de produção sob a CSP + controle negativo) |
| W2 | Clickjacking induz uma ação financeira | `frame DENY` documentado no Nginx; **CSP versionada e testada** com `frame-ancestors 'none'` (aplicação na janela — F1-T13-web); a API nega frame | `scripts/verificar-csp-financas.mjs` (exige `frame-ancestors 'none'` e abre o build sob a política); `docs/financas/CSP-E-NGINX.md` §4 (operação) |
| W3 | Usuário adultera o estado local para "ligar" Finanças | O servidor decide; guard e seletor leem `GET /api/modulos`; preferência local não autoriza | `financas.guard.spec.ts`, `modulos.service.spec.ts`, `modulo-seletor.component.spec.ts` |
| W4 | Dado financeiro fica no storage/cache depois do logout ou 401 | `authInterceptor` remove token/`usuario` e navega para `/login` no 401; `ModulosService.limpar()` no `ngOnDestroy`; as telas de contas (F1-T01) e de lançamentos (F1-T03, com a transferência da F1-T04, a consulta/histórico da F1-T06 e o ajuste da F1-T07) mantêm lista/formulário/histórico só em memória, não usam `localStorage`/`sessionStorage` e recarregam do servidor (sem cache); no 401 a própria tela reseta formulário/chave e, nas leituras da F1-T06, descarta listas/seleção/histórico e fecha o diálogo (D211). Na F1-T07 o ajuste é criado/editado/excluído por `/api/financas/ajustes/{id}`, fica fora do lote e o 401 em qualquer ação (inclusive exclusão do ajuste, transferência ou lote) limpa listas, seleção, confirmações, formulário, chave pendente e a busca/filtros (D233–D241). O resumo (F1-T08) mantém os números só em memória, não usa storage e, no 401, descarta o resumo (D260). O lançamento rápido (F1-T09) guarda **só ids de conta/categoria** em campos do componente, atualizados apenas no sucesso de uma criação simples, com 401 limpando essa memória junto de formulário/chave/estado do rápido (D267/D269); `Alt+N`, o botão "Lançamento rápido" e `?novo=1` não gravam nada e a URL leva só `novo=1` (o preparo pendente é descartado se o formulário já foi digitado). Na F1-T06 só os filtros **estruturados** vão para a URL; o texto de busca (descrição/observação) fica em memória e não é serializado (D196), então não vai a histórico do navegador/bookmark. **A consulta à API ainda leva `?texto=` e pode aparecer no access log do Nginx — risco aceito R21 (D204);** não há como mascarar no cliente sem mudar o contrato | `contas.component.spec.ts` ("não grava valor financeiro em localStorage/sessionStorage na carga, criação e exclusão confirmada", "não persiste o formulário no 401 e nada vai ao storage ao destruir", com `Storage.prototype.setItem` espionado e `length` zero nos dois storages), `lancamentos.component.spec.ts` (os mesmos cenários para lançamento/transferência/ajuste, 401 na leitura/histórico e em ação/exclusão — "em 401 na exclusão do ajuste limpa listas, formulário, chave, seleção e busca (W4)" —, URL sem `texto` e histórico sem IP/UA; F1-T09: "em 401 no rápido limpa formulário, chave, memória e não grava nada no storage (W4/CA-web-8)", "mantém a Idempotency-Key no 5xx e gera outra depois do 401 no rápido" e "não aplica o ?novo=1 por cima do que a pessoa digitou"), `resumo.component.spec.ts` ("no 401 descarta o resumo da memória e não deixa valor financeiro na tela", "não grava nada no storage ao carregar nem ao destruir"), `app-shell.component.spec.ts` ("encerra a sessão", "limpa o estado de módulos") |
| W5 | CSRF | Bearer em header não é enviado automaticamente pelo navegador; sem cookie de sessão, não se aplica. Se R1 mudar para cookie, CSRF passa a ser obrigatório | — (decisão do dono) |
| W6 | Erro do servidor exibido cru (HTML/stack) | `traduzirErroApi` usa texto local para 5xx/rede/2xx-3xx e nunca `detail`; em **4xx desconhecido** a `message` é exibida sanitizada (controles/bidi removidos, espaços normalizados, 300 caracteres) e os `errors[]` limitados a 50 campos — contrato compartilhado com a F0-T08 (A2) | `problema-api.spec.ts` |
| W7 | Valor/data digitados geram número errado (arredondamento/precisão) | Formatação e leitura por inteiros; sem `parseFloat`/`toFixed`; data sem fuso; o backend revalida na F1 | `dinheiro.spec.ts`, `data.spec.ts`, `campo-dinheiro.component.spec.ts`, `campo-data.component.spec.ts` |
| W8 | Exportação (F3) vaza ou injeta fórmula | Futuro: mesma sessão/espaço, prefixo `'`, sem link público | Futuro (F3-T03) |
| W9 | Extensão/malware no dispositivo lê `localStorage` | Fora do controle da aplicação; R1 e orientação de uso | Aceito (R1) |
| W10 | Logout/expiração em uma aba não encerra a sessão já carregada nas outras abas | Aceito (baixo, **A7**): `SessionService.limpar`/`authInterceptor` removem o token do storage e a próxima requisição de outra aba vai sem Bearer → 401 → `/login`; o guard barra navegação nova. O que resta é o dado já renderizado na aba aberta (memória) até navegar/recarregar, e o `no-store` impede cache. Sem listener de `storage`/`BroadcastChannel` hoje; **revisar na tarefa de sessão do núcleo/F1-T10** | `app-shell.component.spec.ts` (logout limpa estado) |
| W11 | Chave `Idempotency-Key` previsível em ambiente sem Web Crypto (A1) | Aceito (baixo): `randomUUID` → `getRandomValues` (16 bytes/32 hex) e, só sem Web Crypto nenhuma, tempo + contador local; a chave não é segredo, a API a vincula a usuário/espaço + hash do payload e conteúdo divergente com a mesma chave → 422 (não duplica); **revisar no checklist da F1-T10** ou se a matriz de navegadores suportados deixar de ter Web Crypto (hoje nenhum) | `idempotencia.spec.ts` |
| W12 | Chave de idempotência da transferência/ajuste só em memória: fechar/recarregar a aba depois de uma queda (sem resposta) e reenviar pode criar o registro duas vezes (A2) | Aceito (baixo): a chave é guardada só no componente, reusada na retentativa do **mesmo** payload e descartada no sucesso/401; não vai para `localStorage`/`sessionStorage` (W4) e recarregar preserva a lista como fonte da verdade. Na **F1-T06-web** a decisão foi **manter em memória** (D202) e a **F1-T07-web** reusa a mesma regra para o ajuste (D234/D240): persistir em `sessionStorage` com TTL continua em avaliação no mobile e no checklist da F1-T10; o usuário deve conferir a lista antes de reenviar | `lancamentos.component.spec.ts` (reuso e renovação da chave na transferência e no ajuste; chave nova depois do 401; nenhuma escrita em storage) |
| W13 | Histórico de lançamento expõe PII da trilha (IP/UA) ou dado de outro espaço | A rota `GET /{id}/historico` só lê `LANCAMENTO_FINANCEIRO`/`entidade_id`/`espaco_id` em contexto, **não seleciona** `ip`/`user_agent` e exige o lançamento existente (404 para alheio/excluído); a leitura não grava trilha. `antes`/`depois` são dados do próprio espaço | `LancamentosConsultaApiTests.historicoDoLancamento` (sem `ip`/`userAgent`/`espacoId`; 404 alheio), cenário PG equivalente |

**Auditoria da F1-T04-web (A1–A5, sem achado bloqueante/alto):** **A1** (fallback da chave sem Web Crypto) é o W11,
já registrado; **A2** (chave só em memória) é o W12, aceito com dono F1-T06-web/-mobile/F1-T10; **A3/A5** são
baixos/informativos da rodada, sem ação de código nesta parte — ficam cobertos pelos controles W4/W6/W11 e pela
decisão de filtros/paginação da F1-T06, para revisão no checklist da F1-T10; **A4** foi fechado com a asserção do
`Content-Type` JSON (`detectContentTypeHeader`) nos specs de escrita de transferência e de lançamento.

## 8. Mobile (`organiza-ai`) — revisada e assinada na F0-T09-mobile

> **Assinatura:** `organiza-ai/docs/financas/THREAT-MODEL-MOBILE.md` (revisão item a item com evidência no código e
> nos testes do app; achados SM1–SM10 e gaps com fase dona). R14 ratificado pelo dono em 2026-11-29: aceito até o 4.0,
> com revisão obrigatória na F1-T10. A revisão da F1-T10 (2026-12-01) registrou o aceite e as ações do app no
> `CHECKLIST-RELEASE-4.0.md` §10 (dono `organiza-ai`: pinning/ATS, token/backup, caches, escrita online, guarda de
> build e revisão humana). A nota abaixo descreve o estado **antes** da revisão e fica como histórico.

> O app ainda **não tem Finanças**. A parte `F0-T04-mobile` (seletor e casca) e `F0-T08-mobile` (dinheiro/data) estão
> pendentes no repositório `organiza-ai`; quando forem implementadas, a parte **`F0-T09-mobile`** revisa esta seção,
> confirma o que existe no código e assina os testes. Até lá, os itens abaixo são **requisitos de ameaça**, não
> controles provados — o status é `Planejado`/`Futuro` de propósito, e a tarefa F0-T09 fica 🟨 no roadmap.

**O que já se sabe do app (base para a revisão):** sessão em `SecureStore` nativo (memória na web de desenvolvimento,
`src/services/sessionStorage.ts`); API por `src/services/config.ts`/`api.ts`; último módulo em `AsyncStorage`
(preferência por aparelho); sem fila offline de escrita; sem notificações de negócio; sem anexos.

| ID | Ameaça específica do app | Controle esperado | Status |
|---|---|---|---|
| M1 | Token em armazenamento inseguro (AsyncStorage/backup do aparelho) | Token só em `SecureStore` (Keychain/Keystore), nunca em `AsyncStorage`, log ou notificação; limpar no logout/401 | Parcial (F1-T01-mobile) — 401 nas chamadas diretas (SM10) |
| M2 | Saldo/lançamento persistido no aparelho (perda/roubo, backup, shared device) | Dado financeiro só em memória/estado; nada em `AsyncStorage` sem ADR (SEGURANCA-LGPD §2) | Planejado (F1-T01-mobile) |
| M3 | Deep link (`expo-router`) abre tela/ID de outra pessoa ou injeta `espacoId`/token | Deep link só com ids opacos; **nunca** aceitar `espacoId`/token por parâmetro; toda leitura resolve o espaço no servidor; rota protegida por sessão e flag | Planejado (F1-T01-mobile) |
| M4 | Offline/retry cria lançamento duplicado ou "finge" sucesso | Escrita financeira só online; uma `Idempotency-Key` por envio, reutilizada no retry; sem fila offline de escrita; erro visível quando não há rede | Planejado (F1-T01-mobile) |
| M5 | Screenshot/app switcher expõe valores | Proteção de tela sensível é decisão de UX/plataforma; por padrão, não persistir e não colocar valor em notificação | Futuro (F1-T01-mobile) |
| M6 | Câmera/anexos (F2-T11) com URL pública, tipo falso ou EXIF | Futuro: armazenamento privado autenticado, validação de tipo real/tamanho, remoção de EXIF/GPS | Futuro (F2-T11) |
| M7 | Notificação/lembrete (F2-T09) mostra valor/descrição na lock screen | Futuro: notificação sem valor/descrição; abrir o app para ver o detalhe | Futuro (F2-T09) |
| M8 | MITM no app (Wi-Fi hostil, proxy) | HTTPS obrigatório em produção; sem pinning (**R14**) | Aceito até o 4.0 (R14) — revisar na F1-T10; ATS efetivo no checklist do build 3.4 |
| M9 | Aparelho com root/jailbreak ou malware | Fora do controle da aplicação; `SecureStore` e não persistir dado financeiro reduzem o impacto | Aceito (plataforma) |
| M10 | App aponta para servidor arbitrário (dev/build errado) | `config.ts` com HTTPS em produção; sem campo livre de servidor no build de produção; revisar no repositório do app | Parcial (3.4) — falta a guarda de build `!IS_PRODUCTION_API` |

## 9. Testes de segurança derivados

### 9.1 Existentes — provam a mitigação hoje

- [x] **Isolamento e RLS (PG/CI):** `PostgresRlsIsolationTests` (**23 `@Test`**; herdados por
  `PostgresIntegrationTests`, que soma **47 no gate** com os 24 próprios de fluxo/Spring+JPA) — sem contexto zero
  linhas; contexto próprio lê só o próprio; contexto alheio não lê/escreve; bootstrap; `INSERT` de espaço/vínculo/chave
  em espaço alheio → `42501`; membro não apaga/assume; transferência exige marca; trilha append-only; ator do contexto;
  `23505` da chave.
- [x] **Carga e p95 (PG/CI):** `PostgresIntegrationTests.cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` — executa os
  scripts `scripts/carga-financas.sql`/`carga-financas-limpar.sql` com o role `organiza_ai_app`: 10 mil linhas com o
  marcador no espaço, sem autoria/trilha, conta e 6 categorias uma única vez; segunda carga e dono errado falham sem
  gravar; a limpeza remove só o marcador do espaço (lançamento real e carga de outro espaço intactos, segunda
  execução inofensiva); `/consulta`, `/saldos` (RN-010/011/014) e `/resumo` (RN-060) consomem a carga. A latência do
  ensaio é medida pelo dono (`scripts/medir-p95-financas.mjs`, DD-06).
- [x] **CSP da SPA e log sem query (F1-T13-web):** `scripts/verificar-csp-financas.mjs` (W1/W2/R21, DD-07/DD-08) —
  confere os trechos versionados em `docs/deploy/nginx/` (política de bloqueio × report-only idênticas e **exatamente**
  as 12 diretivas, sem extra/repetida/`script-src-elem`/`script-src-attr` e `unsafe-inline` só em `style-src`, com um
  header ativo por arquivo e extratores que ignoram comentários; `log_format` sem
  `$request`/`$request_uri`/`$args`/`$query_string`; `location ^~ /api/financas/` com `proxy_pass` sem URI), o
  build de produção (sem script/estilo/handler inline) e o **runtime real** (Chrome headless abre `/login` do
  `dist/` sob a política de bloqueio; controle negativo `default-src 'none'` bloqueia; report-only não bloqueia) —
  **79 verificações, 0 falhas** (D328–D340). A aplicação no host, a validação no ensaio com a flag ligada e a
  conferência do residual do `error.log` (P6) são do dono (`docs/financas/CSP-E-NGINX.md` §4/§5/§7).
- [x] **Fluxo E2E e isolamento do MVP (H2/PG):** `FinanceiroE2EApiTests` (1 teste, HTTP real no H2 com relógio fixo:
  espaço/36 categorias → contas com idempotência e `versao` → lançamentos → transferência → ajuste → consulta/lote →
  histórico → saldos/resumo com valores exatos → arquivamento → exclusões), `FinanceiroIsolamentoApiTests` (2: 404
  idêntico ao inexistente em todas as rotas, referências de A no corpo e a mesma `Idempotency-Key` por espaço) e
  `PostgresIntegrationTests.fluxoE2EIsolamentoSobRlsNoPostgreSQL` (o mesmo fluxo e o 404 de B com a aplicação
  conectada como `organiza_ai_app`, `FORCE` + política, contagem/`UPDATE` alheio em 0 linhas).
- [x] **Fluxo real com a role de aplicação (PG/CI):** `PostgresIntegrationTests` — `GET /api/financas/espaco` 200 e
  `DELETE /api/usuarios/conta` 204 com `current_user = organiza_ai_app` e `app.rls.exigir-usuario-restrito=true`.
- [x] **Contexto fail closed (H2):** `ContextoEspacoRlsTests` — no-op fora de PostgreSQL, sem transação, id nulo,
  `definirEspaco` sem usuário/associação/inexistente.
- [x] **Guarda estática das políticas:** `RlsMigrationTests` (V007: `ENABLE`/`FORCE`, políticas, `GRANT` mínimo,
  dono-only, marca de transferência, sem DDL destrutivo).
- [x] **Guarda estática da trilha/idempotência:** `IdempotenciaBaseTests` (V008: colunas, índices por `espaco_id`,
  `FORCE`, políticas, `REVOKE UPDATE/DELETE/TRUNCATE`, `resposta NOT NULL`, lista única do startup, espelho H2).
- [x] **Cobertura de RLS nas migrations (M5):** `RlsCoberturaMigracoesTests` — toda `CREATE TABLE` com `espaco_id`
  precisa estar em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS`, e toda tabela da lista precisa de `ENABLE`/`FORCE`
  e ao menos uma `CREATE POLICY` em alguma migration; falha nomeando a tabela (inclui os casos sintéticos).
- [x] **Backup criptografado (F1-T14, DD-10):** `BackupCriptografadoTests` — o script cifra com `age` antes de
  qualquer envio, apaga o dump em claro, envia só o `.age` por `copyto` de um arquivo, calcula/grava o **SHA-256**
  (`*.sha256` 0600 + log, hash guardado fora da VM), verifica `pg_restore -l` + `espacos`/`contas_financeiras`/
  `lancamentos`, usa `flock`, mantém 14 dias local e não apaga no B2; recusa chave privada/`--passphrase`/
  `age-keygen`/decifra e `AGE_SECRET_KEY`/`AGE_IDENTITY`; segredos `0600` e exemplos só com marcadores; serviço
  `oneshot` endurecido pelo valor efetivo e timer 02:30 persistente; guia com chave fora da VM, `sha256sum -c`,
  `--no-owner --no-acl`, limpeza de sessões e trigger da auditoria. **7 testes** + mutação. A instalação, a
  application key sem `deleteFiles`, o Versioning/Object Lock e a restauração real são do dono (`DEPLOY-VM-BACKUP.md` §7).
- [x] **Configuração de banco:** `ConfiguracaoRlsTests` — `DB_USERNAME` sem default, verificação ligada por padrão,
  runbooks com `organiza_ai_app` e backup sem o usuário da aplicação;
  `RequisicaoInfoTests.ipComXForwardedForLongoEhLimitadoA45Caracteres` (IP da trilha ≤ `VARCHAR(45)`).
- [x] **Esquema e migrações:** `EspacoMapeamentoTests` (tipos JDBC de `espacos` batem com o DDL da V006) e
  `MigrationTests` (V006 aplicada em H2 preservando dados) — impedem divergência silenciosa entre código e banco,
  que viraria erro de tipo/validação em produção.
- [x] **Idempotência:** `IdempotenciaFinanceiraApiTests` (replay, conteúdo/operação divergente 422, header inválido
  400, chave por espaço, unicidade do efeito ≠ replay, 6 threads), `JsonFinanceiroTests` (hash por operação,
  decimais grandes, 64 hex), `ChaveIdempotenciaTests` (formato 8–80).
- [x] **Dinheiro/erros:** `DinheiroTests` (centavos, estouro, moeda incompatível, parcelas/rateio, formatação),
  `ErrosFinancasDominioTests` (códigos/status).
- [x] **Módulo/flag:** `ModulosApiTests` (flag padrão, 401, 404 com os mesmos campos de contrato do controle —
  `instance` difere pelo path —, 401 antes da flag, Tarefas 200), `ModulosComFlagLigadaTests`,
  `ModulosControllerTests` (ids normalizados/reservados), `FeatureFlagFinancasTests` (vazio/inválido),
  `EspacoFinanceiroFlagDesligadaTests` (404 da flag e exclusão de conta com a flag desligada),
  `ArquiteturaModulosTests` (núcleo não importa `financas`; domínio puro).
- [x] **Espaço pessoal/exclusão de conta:** `EspacoFinanceiroApiTests` (mesmo id, isolamento por sessão, **401**),
  `EspacoPessoalServiceTests` + `EspacoPessoalClassificacaoTests` (corrida e classificação de constraint),
  `ExclusaoContaEspacoTests` (dono único, dois `DONO`, espaço alheio preservado, transferência imediata),
  `ContaApiTests` (204 e erros inalterados). O **404** da flag é de `EspacoFinanceiroFlagDesligadaTests`.
- [x] **Borda/erros:** `AutorizacaoFilterSegurancaTests` (bypass por path e 415 da allowlist), `PremiumApiTests`
  (403 com `usuarioId` divergente e IDOR por form/multipart/mídia malformada), `AdminApiTests` (RBAC),
  `ErrosContratoComplementoTests` (500 sem detalhe, 404 sem vazar e-mail/token, CORS com `Idempotency-Key`),
  `ProblemasApiTests`.
- [x] **F1-T03 (API):** lançamentos com `Idempotency-Key`/`versao`/trilha, FK composta por espaço, RLS/4
  políticas, limites de corpo/texto, expurgo de PII e guarda de log — `LancamentosFinanceirosApiTests` (25),
  `LancamentosFinanceirosConcorrenciaTests` (1), `LancamentosFinanceirosExclusaoConcorrenciaTests` (1),
  `LancamentosFinanceirosFlagDesligadaTests` (3), `LancamentosFinanceirosMapeamentoTests` (2),
  `LancamentosBaseTests` (7), `LancamentoValorPropriedadesTests` (3), `ExpurgoPiiAuditoriaTests` (2),
  `ExpurgoPiiAuditoriaServiceTests` (4), `ExpurgoPiiAuditoriaJobTests` (2), `LogFinanceiroGuardaTests` (7),
  `LimiteEscritasFinanceirasApiTests` (7, incluindo formulário 70 KB/chunked → 415), `LimiteCorpoFinancasFiltroTests`
  (5, fronteira 65 536/65 537), `LimiteCorpoChunkedCotaTests` (1, 413 → 429), `AutorizacaoFilterParametrosTests`
  (7, parser da query, allowlist e detecção de corpo), `AutorizacaoFilterSegurancaTests` (8, form/mídia sem token
  sem drenar e escrita não JSON autenticada → 415) e os cenários PG
  (`lancamentosFinanceirosPorEspaco` com as duas colunas de autoria, `expurgoDePiiDaTrilhaPorIdade`,
  `trilhaSomentePiiPorTrigger`, `lancamentosFinanceirosPersistemComAuditoriaECascadeNoPostgreSQL`,
  `exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido` e
  `exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito`, que prova o `SET NULL` sob RLS com o role da aplicação).
- [x] **Web:** `modulos.service.spec.ts` (falha fechada, timeout, geração/limpeza), `financas.guard.spec.ts`,
  `modulo-seletor.component.spec.ts`, `app-shell.component.spec.ts` (logout limpa estado), `problema-api.spec.ts`
  (nunca exibe 5xx/`detail`/protótipo/controle), `dinheiro.spec.ts`, `data.spec.ts`, `idempotencia.spec.ts`,
  `campo-dinheiro.component.spec.ts`, `campo-data.component.spec.ts`, `contas.component.spec.ts` (W4 sem storage,
  foco/aria, erros de escrita), `lancamentos.component.spec.ts` (F1-T03: lista/valores assinados, `Idempotency-Key`,
  `versao`, pago/pendente, RN-014, conta/categoria arquivada, aviso de categoria ativa, foco com recarga
  assíncrona (`Subject`), 401/W4; F1-T04: transferência em par, estado parcial/divergente, 409 do `DELETE`,
  422 `TRANSFERENCIA_MESMA_CONTA`/`MOEDAS_DIFERENTES` e foco no campo marcado), `transferencias.spec.ts` (consolidação
  e propriedade de 200 rodadas), `transferencia.service.spec.ts` (método/URL/`Idempotency-Key` e JSON — evita 415)
  e `financas.routes.spec.ts` (as quatro telas, flag on/off; `/financas` continua abrindo `contas`).
- [x] **F1-T08 (web):** `resumo.component.spec.ts` (32 = 17 da entrega + 15 da rodada: carga/valores e datas do
  servidor, prova de que nada é somado com fixture incoerente, zero, centavo ímpar/negativo, categorias/cor/link,
  próximas/sinal/link, conta e categoria nulas **ou omitidas**, loading, resposta antiga descartada, 5xx/retry,
  4xx/`message`, 401/W4 sem storage, shape inválido em tabela (datas com controle/bidi, listas acima dos tetos
  10/1.000, item inválido) com retry, `formatarData` = `—` para data inválida, moeda fora da escala/valor inseguro
  = `—`, HTML do servidor não interpretado, a11y/`aria-live` e o nome acessível "Ver na lista: …" com o texto visível),
  `resumo-financeiro.service.spec.ts` (2: GET sem parâmetros/`Idempotency-Key` e propagação de erro) e o nav com
  Resumo; `/financas/resumo` e a flag desligada cobertos em `financas.routes.spec.ts`.
- [x] **F1-T06 (API):** consulta paginada/filtrada com cursor e busca, histórico sem PII e ações em lote atômicas —
  `LancamentosConsultaApiTests` (7: cursor/paginação, última página cheia, filtros/acento, validação por campo,
  histórico sem `ip`/`userAgent`, volume de 1.001 com teto legado/`Deprecation` e leitura sem efeito),
  `LancamentosLoteApiTests` (8: pago/pendente, categoria, atomicidade/409/404, exclusão, recusa de transferência,
  validação com item nulo, 405 e 401), `LancamentosLoteCotaApiTests` (2: cota por item e item nulo),
  `LancamentosLoteConcorrenciaTests` (corrida real do `@Version` no flush), `LancamentoFinanceiroLoteServiceTests`
  (defesa do serviço), `CursorLancamentosTests` (5), `LimiteEscritasFinancasTests` (+3) e o cenário PG
  `consultaFiltradaHistoricoELoteNoPostgreSQL`.
- [x] **F1-T06 (web):** `lancamentos.component.spec.ts` (15 novos: URL estruturada sem `texto`, voltar/avançar,
  aplicar/limpar, período inválido, cursor/dedupe, vazio de filtro, seleção só de lançamentos simples e teto 100,
  lote pago/pendente/categoria/exclusão, 409 × 429 e histórico sem IP/UA com `Escape`/cursor/perna),
  `lancamento-financeiro.service.spec.ts` (consulta/histórico/lote e ausência de `Idempotency-Key`),
  `filtros-lancamentos.spec.ts` (6), `historico-lancamento.spec.ts` (5) e `data.spec.ts`
  (`formatarDataHoraApi`); os cenários anteriores de W4/foco/401/Problem Details continuam verdes.
- [x] **F1-T07 (web):** `lancamentos.component.spec.ts` (entrega + rodada: exibição do ajuste com sinal e “Sem
  categoria”, direção nula neutra, criação positiva/negativa pendente, `Idempotency-Key` e renovação após 401,
  edição/exclusão por `/ajustes/{id}` com `versao`/409, 400 da direção com campo/foco, validação local da direção,
  dica/`aria-describedby`, “data do ajuste”, fora do lote e W4 sem storage; 401 em ação limpa
  listas/formulário/chave/seleção/busca) e `ajuste-saldo.service.spec.ts` (3: POST com `Idempotency-Key`, PUT com
  `versao`, DELETE sem corpo); `historico-lancamento.spec.ts` cobre `direcaoAjuste`. Os cenários anteriores de
  W4/foco/401/Problem Details continuam verdes.
- [x] **F1-T09 (web):** `lancamentos.component.spec.ts` (entrega + rodada 1: `?novo=1` com defaults e URL
  canonicalizada, atalho `Alt+N` com foco/dica, atalho/botão ignorados em campo editável, `Ctrl`/`Meta`/`Shift`/
  repique/`defaultPrevented` e `select`/`textarea`/`contenteditable`, edição, rascunho de transferência/ajuste,
  operação em voo e histórico aberto — sem `preventDefault` quando recusam —, memória de conta/categoria só no
  componente, categoria por natureza, 401 limpando formulário/chave/memória com `Storage.prototype.setItem`
  espionado, chave renovada depois do 401, `?novo=1` descartado sobre rascunho e pós-salvamento sem regressão; W4).
  Sem backend, migration, endpoint, dependência ou alteração de CI/gate; a URL do rápido leva só `novo=1`.

### 9.2 Faltantes — derivados deste threat model

- [x] **F1-T01 (API):** cada endpoint novo responde 404 para recurso de outro espaço e tem cenário de isolamento no
  Testcontainers (repositório/serviço), além do teste HTTP no H2 — `ContasFinanceirasApiTests.isolamentoEntreUsuarios`
  e `PostgresRlsIsolationTests.contasFinanceirasPorEspaco`.
- [x] **F1-T01 (API):** trilha gravada na mesma transação da criação/edição/exclusão, com ator do contexto e
  imutáveis bloqueados; 409 de `@Version` na segunda gravação — `ContasFinanceirasApiTests`, `ContasBaseTests`.
- [x] **F1-T01 (API):** `405` com a flag desligada também responde o 404 com os mesmos campos de contrato
  (apenas `instance` difere) — R7. **Nota F1-T03:** o **415 de mídia** passou a ser uniforme da allowlist JSON do
  `AutorizacaoFilter` antes do guard (não revela a rota); o 405 continua 404.
- [x] **F1-T01 (API):** rate limit das escritas financeiras (429 + `Retry-After`, R6) e validação dos inteiros de
  dinheiro na borda (centavos estritamente inteiros). O limite de payload e o teto de parcelas são do **lançamento**
  (F1-T03; o teto de parcelas fica com a F2-T04) — contas não têm parcelamento.
- [x] **F1-T01 (API):** replay idêntico ao original inclusive headers próprios (ex.: `Location`).
- [x] **F1-T03 (API):** CRUD de lançamento com `Idempotency-Key`/`versao`/trilha `LANCAMENTO_FINANCEIRO`,
  validação de conta/categoria/natureza/moeda/arquivamento, 409 de conta/categoria em uso, FK composta por espaço
  `RESTRICT`, RLS/4 políticas, limites de corpo/texto e expurgo de PII — `LancamentosFinanceirosApiTests`,
  `LancamentosFinanceirosConcorrenciaTests`, `LancamentosFinanceirosExclusaoConcorrenciaTests`,
  `LancamentosFinanceirosFlagDesligadaTests`, `LancamentosFinanceirosMapeamentoTests`, `LancamentosBaseTests`,
  `LancamentoValorPropriedadesTests`, `ExpurgoPiiAuditoriaTests`, `LogFinanceiroGuardaTests`,
  `LimiteCorpoFinancas*`, `LimiteEscritasFinanceirasApiTests`, `AutorizacaoFilterParametrosTests` e os cenários PG.
- [x] **F1-T03 (API, verificação final):** escrita com corpo não JSON (form, **multipart**, `text/plain`, ausente ou
  malformado) recusada com 415 antes do controller pela **allowlist JSON** — fecha o IDOR de `usuarioId` no corpo
  (`PremiumApiTests.formComUsuarioIdDeOutroNaoRestauraTarefaAlheia`, `multipartComUsuarioIdDeOutroNaoRestauraTarefaAlheia`,
  `midiaMalformadaNaoRestauraTarefaAlheia`, `multipartNaoAlteraHabitosNemCategoriasDeOutroUsuario`;
  `AutorizacaoFilterSegurancaTests.escritaComFormularioEh415`), com JSON `charset`/`chunked` e `DELETE` sem corpo
  intactos; a exclusão de conta anulando `ator_usuario_id`/`criado_por`/`atualizado_por` pela FK **sob RLS com o
  role da aplicação** (`PostgresRlsIsolationTests.exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito`), com o outro
  espaço intacto.
- [x] **F1-T03 (API):** limite de tamanho do corpo/descrição (R6/D1) com teste; o teto de parcelas fica com a
  F2-T04, quando o parcelamento existir (não há campo/endpoint nesta tarefa).
- [x] **F1-T06 (API):** consulta paginada/filtrada com isolamento (`contaId`/`categoriaId` de outro espaço → 404,
  B não vê A), teto de 1.000 na rota legada sem truncamento, histórico sem IP/UA e exigindo o lançamento no espaço,
  ação em lote atômica com `versao` por item e **cota por item** (429 + `Retry-After`), item nulo recusado antes do
  controller — `LancamentosConsultaApiTests`, `LancamentosLoteApiTests`, `LancamentosLoteCotaApiTests`,
  `LancamentosLoteConcorrenciaTests`, `LancamentoFinanceiroLoteServiceTests`, `CursorLancamentosTests` e o cenário
  PG; a remoção da rota legada/migração dos clientes é F1-T06-web/-mobile/F1-T10.
- [x] **F1-T01/F1-T03 (API):** guarda estática que reprove log de valor/descrição/e-mail/senha/token/IP/UA (além
  do `show-sql=false`) — `LogFinanceiroGuardaTests`.
- [x] **F1-T01 (API):** tabelas novas entram automaticamente na guarda `RlsCoberturaMigracoesTests` e no teste de
  isolamento (`contas_financeiras`).
- [x] **F1-T02 (API):** `categorias_financeiras` (V010) nasce com o mesmo `FORCE`/políticas por `app.espaco_id`,
  `GRANT` mínimo e índices únicos (parcial para raízes); `CategoriasFinanceirasApiTests`/`CategoriasBaseTests`
  cobrem isolamento, duplicidade, 409/422 e a guarda de RLS, e `PostgresIntegrationTests` cobre o PostgreSQL.
- [x] **F1-T02 (API):** a criação de categoria usa `Idempotency-Key` e a edição exige `versao`; o conjunto padrão
  é semeado sem trilha (inicialização de sistema) e a exclusão de conta remove as categorias antes do espaço
  (FK autorreferente `RESTRICT`, sem cascata silenciosa).
- [ ] **F1-T01/F4-T01 (API):** decidir e testar o comportamento da cascata de `auditoria_financeira` na exclusão de
  conta: `SET NULL`/pseudonimização × `RESTRICT` + expurgo explícito; o teste da cascata já existe
  (`ContasFinanceirasApiTests.exclusaoDeContaRemoveTrilhaDoEspaco`), a decisão segue na F4-T01 (DD-03).
- [x] **F1-T01 (API):** expurgo de `chaves_idempotencia` após 24 h, no contexto do espaço, com teste (R9).
- [x] **F1-T01 (web):** nenhum valor financeiro em `localStorage`/`sessionStorage`; limpar cache/estado no logout e
  no 401; recarregar tela financeira sem cache. Evidência: `contas.component.spec.ts` espiona
  `Storage.prototype.setItem` na carga, na criação, na exclusão **confirmada** e no 401, confere
  `localStorage.length`/`sessionStorage.length` iguais a zero (pega escrita por propriedade) e destrói o fixture; no
  401 a tela também reseta o formulário e a chave pendente. O `authInterceptor` limpa a sessão no 401, o shell limpa o
  estado de módulos e a lista é recarregada do servidor.
- [ ] **F1-T01 (mobile, `organiza-ai`):** deep link não aceita `espacoId`/token; sem saldo em `AsyncStorage`;
  `Idempotency-Key` por envio; erro 5xx genérico; sem fila offline de escrita.
- [ ] **F3-T03:** exportação com escopo pelo espaço, prefixo `'` contra fórmula, sem link público e com expiração.
- [ ] **F3-T04:** importação com limite de tamanho/linhas, validação de tipo e dedup; a rota de importação
  (multipart/CSV) precisa de **carve-out explícito** da allowlist JSON do `AutorizacaoFilter` **e** do limite de
  64 KB do módulo (o limite padrão continua valendo para JSON), com `consumes = MULTIPART_FORM_DATA` próprio,
  limite próprio e sem `@RequestParam` de usuário (dono/usuário vem da sessão).
- [ ] **F3-T07:** retenção/expurgo da trilha e da PII, exportação LGPD e decisão sobre a trilha na exclusão de conta.
- [ ] **F4-T01:** papéis `EDITOR`/`LEITOR` sem escalada; leitura de espaço compartilhado; unicidade por índice parcial
  antes de `DONO` adicional (D46).
- [ ] **F4-T02:** IA com opt-out, payload mínimo e registro no RIPD.
- [ ] **F4-T05:** Open Finance com escopo mínimo, tokens cifrados por campo e revogação.
- [ ] **F0-T09-mobile:** revisão/assinatura desta seção no repositório `organiza-ai` (M1–M10).
- [ ] **CI/release:** `bash scripts/verify-premium.sh --postgres` verde antes do PR da fase — é a
  evidência de RLS/`FORCE`/`42501`/`23505`/Spring+JPA que não roda neste ambiente (a contagem PG varia com a
  suíte/filtro; o gate exige 0 falhas, 0 erros e 0 ignorados).

## 10. Manutenção

- Atualizar este documento quando: nascer tabela financeira nova (F1+), rota de escrita, job, exportação/importação,
  anexo, espaço compartilhado, IA/Open Finance, supply chain (dependência/Actions) ou mudar
  autenticação/armazenamento do cliente.
- Regra: toda ameaça aqui tem **mitigação com teste** (seção 9.1), **fase dona** (9.2/status) ou **risco aceito com
  "revisar em"** (seção 5). Ameaça sem um dos três não pode entrar no documento.
- Revisores: `reviewer` + `security-auditor` no modo autônomo; a parte mobile é assinada no repositório `organiza-ai`.
- Referências: `docs/financas/SEGURANCA-LGPD.md`, `docs/DEPLOY-VM-POSTGRESQL.md`, `docs/DEPLOY-VM-BACKUP.md`,
  `docs/DEPLOY-VM-NGINX.md`, `docs/DEPLOY-VM-SECURITY.md`, ADR-0005/0006/0007/0008, specs F0-T03 a F0-T08.
