# Decisões do dono do produto — Organiza Aí 4.0

> Decisões que o modo autônomo **não** toma sozinho (`docs/financas/THREAT-MODEL.md` §6, `DECISOES-F0.md` D77).
> Valem para todas as fases e têm precedência sobre escolhas do agente. Mudança aqui só com nova decisão datada.

| # | Data | Tema | Decisão | Onde implementar |
|---|---|---|---|---|
| DD-01 | 2026-11-29 | Escopo da `Idempotency-Key` (§6.8) | **Mantida a chave única por espaço** (RN-100): a mesma chave em outra operação responde **422**; não muda PK nem RN. | Já implementado (F0-T07); toda criação financeira da F1 usa o serviço existente. |
| DD-02 | 2026-11-29 | Rate limit das escritas financeiras (§6.3, R6) | **60 escritas por minuto por conta** (criar, editar, excluir, arquivar, transferir) em `/api/financas/**`; contador **em memória** (uma instância), **sem dependência nova**; ao exceder, **429** Problem Details `MUITAS_REQUISICOES` com `Retry-After`; leituras não entram no limite. | F1-T01-api (mecanismo + testes); demais tarefas da F1 só registram a rota no limite. |
| DD-03 | 2026-11-29 | Retenção da trilha e da PII (§6.2, R2) | **Excluir a conta apaga espaço e trilha** (mantém o `ON DELETE CASCADE` no espaço pessoal). **IP e user-agent da `auditoria_financeira` são anulados após 6 meses** por rotina agendada do próprio backend (`@Scheduled`, sem dependência nova; ADR curta se for o primeiro job). **Revisão obrigatória na F4-T01** (espaço compartilhado: a cascata atingiria outros membros). | F1-T03-api (escritor da trilha + expurgo de IP/UA com teste); F4-T01 revisa. |

Pendentes (antes do lançamento da 4.0, F1-T10): §6.1 token no web, §6.4 TLS app↔banco e criptografia do backup,
§6.5 CSP, §6.6 IA/Open Finance (Fase 4), §6.7 janela de habilitação em produção.
