# Segurança e LGPD — módulo Finanças

> O genérico vale integralmente: `dev-standards/04-security/security-core.md` (sempre carregado),
> `security-checklist.md`, `ai-agent-security.md`, `supply-chain.md`, `13-privacy-lgpd/lgpd-guidelines.md`,
> e os documentos de segurança já existentes do Organiza Aí (`docs/SECURITY-REVIEW.md`, `docs/ADMIN-SECURITY.md`,
> `docs/USER-ACCOUNT-SECURITY.md`). Aqui ficam só os requisitos **específicos do módulo**.
> Threat model: `docs/financas/THREAT-MODEL.md` (F0-T09).

## 1. Isolamento entre usuários (risco nº 1)
- Toda consulta financeira filtra por `espaco_id` resolvido no servidor (`EspacoAtual`) — nunca por um ID livre do cliente (ADR-0005).
- RLS como segunda barreira, com `SET LOCAL app.espaco_id` por transação e usuário de banco sem `BYPASSRLS` (ADR-0006).
- IDs do cliente (conta financeira, categoria, cartão, fatura) verificados no espaço antes de gravar; recurso de outro espaço → 404.
- Teste de isolamento com Testcontainers em todo repositório financeiro novo.
- O `AutorizacaoFilter` existente continua barrando sessão inválida e conta inativa; o parâmetro legado `usuarioId` não é usado nas rotas financeiras.

## 2. Dados financeiros
- Logs nunca contêm valores, descrições de lançamentos, e-mails completos ou tokens (`spring.jpa.show-sql=false` já em produção); a guarda estática `LogFinanceiroGuardaTests` reprova log financeiro no pacote `financas`.
- Exportação CSV/XLSX: prefixar com `'` células que começam com `=`, `+`, `-`, `@`.
- Anexos (Fase 2): validar tipo real e tamanho; armazenamento privado com acesso autenticado.
- App: dados financeiros só em memória/estado; nada de saldo ou lista de lançamentos em AsyncStorage sem decisão em ADR.

## 3. Operações financeiras
- Criação com `Idempotency-Key` (RN-100/101); concorrência com `FOR UPDATE`/`@Version` (RN-102/103).
- Trilha `auditoria_financeira` append-only (ADR-0008).
- Rate limit nas rotas de escrita financeira (reaproveitar o mecanismo de tentativas de login como referência).

## 4. Integrações (fases futuras)
- IA de categorização: só descrição normalizada e valor; opt-out; registrar no RIPD.
- Open Finance: agregador homologado, escopo mínimo, tokens criptografados em nível de campo, revogação.

## 5. LGPD
- Base legal: execução de contrato; consentimento para marketing e uso de IA com dados.
- Política de privacidade e termos existentes (`/privacidade`, `/termos`) **atualizados** para mencionar dados financeiros antes do 4.0.
- Exclusão de conta (fluxo existente) remove os dados financeiros conforme `MODELO-DE-DADOS.md`.
- **IP e user-agent da trilha são anonimizados após 6 meses** (DD-03/ADR-0012): job `@Scheduled` por espaço, com
  grant de coluna e política de UPDATE restrita; a trilha em si (valor, descrição, operação) segue a retenção da
  F3-T07.
- Exportação dos dados financeiros e retenção da auditoria (F3-T07).
- Minimização: CPF só se/quando necessário (carnê-leão).

## Checklist por PR (além do `security-checklist.md`)
- [ ] Consultas novas filtram por `espaco_id` e rodam dentro do `ContextoEspacoRls`
- [ ] Tabela nova com `espaco_id` + política RLS + teste de isolamento (Testcontainers)
- [ ] Nenhum valor/descrição financeira em log
- [ ] Criação financeira com `Idempotency-Key`; edição/exclusão com auditoria
- [ ] Erros via `ErroDominio` → Problem Details (sem detalhe interno)
- [ ] Rotas e telas respeitam a feature flag
- [ ] Módulo Tarefas sem regressão
