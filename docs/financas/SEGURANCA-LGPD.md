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
- Base legal: execução de contrato; legítimo interesse para segurança, prevenção a fraude e trilha de auditoria;
  consentimento para notificações locais. **IA e Open Finance ficam fora da 4.0** (DD-11); o consentimento para
  marketing/IA não é coletado nesta versão.
- Política de privacidade e termos (`/privacidade`, `/termos`) **atualizados na F1-T15-web (2026-12-02)** para
  mencionar os dados financeiros, a trilha, a retenção, a exclusão de conta, o backup externo (B2/transferência
  internacional) e a exportação (F3-T03); a página `/excluir-conta` lista os dados financeiros removidos e explica a
  exclusão assistida (e-mail cadastrado, verificação de identidade, 15 dias e registro). Evidência:
  `frontend/src/app/pages/legal/legal.component.html` + testes `legal.component.spec.ts`/`excluir-conta.component.spec.ts`.
  Inventário interno: `docs/privacy/data-inventory.md`. **A revisão jurídica/base legal/RIPD e a assinatura são do
  dono** (checklist 5.2b/§11) antes de ligar a flag.
- **Retenção do núcleo (R16/F3-T07):** `tentativas_login` e `auditoria_admin` não têm expurgo por idade; na exclusão
  da conta, as tentativas do e-mail são removidas e a autoria da auditoria administrativa é anonimizada, mas o IP/UA
  permanece. Só a **PII da trilha financeira** é anonimizada após 6 meses (DD-03). O texto público foi ajustado para
  refletir esse estado (a rodada 1 da auditoria reprovou a promessa de 6 meses para tentativas/login).
- Exclusão de conta (fluxo existente) remove os dados financeiros conforme `MODELO-DE-DADOS.md` e a DD-03.
- **IP e user-agent da trilha são anonimizados após 6 meses** (DD-03/ADR-0012): job `@Scheduled` por espaço, com
  grant de coluna e política de UPDATE restrita; a trilha em si (valor, descrição, operação) segue a retenção da
  F3-T07.
- Exportação dos dados financeiros e retenção da auditoria (F3-T07).
- Minimização: CPF só se/quando necessário (carnê-leão).

### 5.1 Backups externos (DD-10) — operador, transferência e exclusão
- O **Backblaze B2** é **operador/subprocessador** do backup: recebe o dump **completo** (todos os espaços e a
  trilha), cifrado com `age`; a chave privada fica só com o dono, fora da VM.
- A região do bucket é uma **transferência internacional** de dados pessoais. O dono registra a região escolhida e a
  base contratual (cláusulas do provedor) no RIPD antes de ligar a flag.
- **Retenção:** 14 dias local (VM) e 30 dias remoto (lifecycle do bucket, compatível com o Object Lock). O hash
  SHA-256 de cada `.age` é guardado fora da VM para provar integridade na restauração.
- **Exclusão nos backups não é imediata:** apagar a conta remove os dados da API/banco, mas as cópias já feitas
  seguem até expirarem (14/30 dias). Restaurar uma cópia pode **ressuscitar** dados de conta excluída; a restauração
  real exige reconciliação (apagar de novo o que foi excluído depois do dump) e registro no incidente.
- **Base legal e RIPD do backup externo** (operador, transferência internacional, retenção e exclusão) são
  **pendência do dono** (produto/jurídico) antes de ligar a flag; este documento registra o desenho, não substitui o
  RIPD.
- A application key da VM é **sem `deleteFiles`** e o bucket exige **Versioning + Object Lock** (condição de release);
  o script não apaga nada no B2.

## Checklist por PR (além do `security-checklist.md`)
- [ ] Consultas novas filtram por `espaco_id` e rodam dentro do `ContextoEspacoRls`
- [ ] Tabela nova com `espaco_id` + política RLS + teste de isolamento (Testcontainers)
- [ ] Nenhum valor/descrição financeira em log
- [ ] Criação financeira com `Idempotency-Key`; edição/exclusão com auditoria
- [ ] Erros via `ErroDominio` → Problem Details (sem detalhe interno)
- [ ] Rotas e telas respeitam a feature flag
- [ ] Módulo Tarefas sem regressão
- [ ] Backup externo: operador/transferência/retenção/exclusão revisados no RIPD e application key sem `deleteFiles`
