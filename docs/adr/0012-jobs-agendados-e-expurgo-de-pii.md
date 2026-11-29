# ADR 0012: Primeiro job agendado e expurgo de PII da trilha (exceção estreita ao append-only)

- **Status:** Aceita (modo autônomo, 2026-11-29)
- **Data:** 2026-11-29
- **Decisores:** dono do produto (DD-03) + agente autônomo (implementação)
- **Relacionadas:** ADR-0006 (RLS), ADR-0008 (trilha append-only), DD-03 (`DECISOES-DONO.md`), F1-T03

## Contexto

A `auditoria_financeira` (V008) nasceu **append-only por privilégio**: o role da aplicação tem só
`SELECT`/`INSERT` e o banco recusa `UPDATE`/`DELETE`/`TRUNCATE` (ADR-0008). A DD-03, de 2026-11-29, decidiu que
**IP e user-agent da trilha são anulados após 6 meses** por rotina agendada do próprio backend (`@Scheduled`,
sem dependência nova; ADR curta por ser o primeiro job). A F1-T03 é a dona da implementação.

O ambiente de produção usa `FORCE ROW LEVEL SECURITY` e o role `organiza_ai_app` **não é dono e não tem
`BYPASSRLS`**. Um job global não pode ler nem atualizar a trilha de todos os espaços: a RLS filtra por
`app.espaco_id` e o contexto é definido por transação, sempre a partir de um usuário/espaço resolvido no servidor.
Abrir um contexto privilegiado/global (GUC de manutenção, role extra com `BYPASSRLS`, função `SECURITY DEFINER`
com superusuário) ampliaria a superfície e exigiria infraestrutura/segredo — proibido no modo autônomo e ruim
para o isolamento.

## Decisão

1. **Primeiro job agendado do módulo:** `ExpurgoPiiAuditoriaJob` (`@Scheduled` com primeira execução 1 h após o
   start e depois a cada 24 h), ligado somente com `app.modulos.financas.habilitado=true`
   (`FinancasAgendamentoConfig`). Sem dependência nova (Spring Scheduling já está no Boot).
2. **Expurgo por espaço, no contexto de RLS:** `ExpurgoPiiAuditoriaService` lista os ids de `usuarios` (tabela do
   núcleo, sem RLS), define `app.usuario_id`, lista os espaços do usuário (política de `espacos`), define
   `app.espaco_id` e executa
   `UPDATE auditoria_financeira SET ip = NULL, user_agent = NULL WHERE espaco_id = ? AND ocorrido_em < ? AND
   (ip IS NOT NULL OR user_agent IS NOT NULL)`.
3. **Exceção mínima no banco (V011):** `GRANT UPDATE (ip, user_agent) ON auditoria_financeira TO organiza_ai_app`
   (privilégio **de coluna**, nunca de tabela) e política
   `auditoria_financeira_expurgo_pii FOR UPDATE TO organiza_ai_app` com
   `USING (espaco_id = app.espaco_id AND ocorrido_em < now() - interval '6 months' AND (ip IS NOT NULL OR
   user_agent IS NOT NULL))` e `WITH CHECK (ip IS NULL AND user_agent IS NULL)`.
   **Defesa em profundidade:** o trigger `trg_auditoria_financeira_somente_pii` (`BEFORE UPDATE`, `FOR EACH ROW`)
   recusa qualquer coluna diferente de `ip`/`user_agent` (comparação `IS DISTINCT FROM`, inclusive os JSONB
   `antes`/`depois`) e recusa escrever uma PII nova (só anular) — mesmo um role com `UPDATE` de tabela não
   consegue reescrever o conteúdo. `UPDATE` de qualquer outra coluna, `DELETE` e `TRUNCATE` continuam negados; a
   trilha segue imutável no resto.
4. **Sem linha de trilha para o expurgo** (manutenção de sistema; a trilha não audita a si mesma) e sem log de
   IP/UA/valor/descrição — só a contagem quando houver linha anonimizada.
5. **Corte de 6 meses em dois pontos:** `RETENCAO_MESES` no serviço e `interval '6 months'` na política. Mudar a
   retenção exige migration (política) + alteração do serviço + teste; o banco é a autoridade (um desvio de
   relógio da aplicação só adia uma linha, nunca antecipa). O serviço **recusa corte nulo ou posterior a
   agora − 6 meses**: um corte errado de operação/teste não antecipa a anonimização; ampliar a retenção é
   migration/ADR.
6. **Uma transação por espaço:** o job lista usuários → espaços e, para cada espaço, abre uma transação própria
   (`REQUIRES_NEW`) com o contexto de RLS. Um espaço com problema desfaz só a própria transação, o run continua
   e a contagem agregada vai para o log — antes o run inteiro era uma transação.
7. **Duas instâncias:** o UPDATE é condicional e idempotente; a segunda execução encontra 0 linhas. A trava
   distribuída da F2-T05 não é necessária para este job.
8. **Bean do job condicional:** além do `@EnableScheduling` com a flag, o próprio `ExpurgoPiiAuditoriaJob` é
   `@ConditionalOnProperty` — com o módulo desligado não existe job nem `@Scheduled` remanescente.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Job externo/cron na VM | Não ocupa a API | Exige acesso ao banco/role, outro deploy e segredo; fora do modo autônomo | Infraestrutura/credencial nova |
| Role de manutenção com `BYPASSRLS` | Update global simples | Role privilegiada + senha em ambiente; SQL injection/comprometimento ganha leitura global | Contraria ADR-0006 e o menor privilégio |
| Função `SECURITY DEFINER` | Encapsula o UPDATE | O dono (`organiza_ai`) também está sob `FORCE`; exigiria superusuário ou `row_security=off` (erro sem `BYPASSRLS`) | Não funciona no deploy atual sem privilégio extra |
| Trigger no banco | Sem job | `NOW()`/janela no trigger, difícil de testar no H2; trigger em tabela append-only e manutenção por DBA | Complexidade e portabilidade |
| Expurgo oportunista na escrita do espaço | Sem job, contexto garantido | Não cumpre a DD-03 ("rotina agendada"); espaço sem escrita fica com PII | Não atende à decisão do dono |
| Apagar as linhas | Remove a PII de vez | Perde a trilha (retenção completa é F3-T07) | Viola ADR-0008 |

## Consequências

- **Positivas:** cumpre a DD-03 sem contexto privilegiado; a RLS e o privilégio de coluna continuam isolando o
  tenant; o trigger impede até um role com `UPDATE` de tabela de reescrever a trilha; o job é observável e
  testável; um espaço com problema não derruba o run; nenhuma dependência nova.
- **Negativas / débito assumido:** exceção estreita ao "append-only" do ADR-0008 (documentada aqui e no modelo);
  o job percorre usuários/espaços e abre uma transação por espaço (volume do MVP; se crescer, processar em lote é
  tarefa de performance); a retenção está em dois lugares (serviço + política) e precisa mudar junta; a leitura de
  `usuarios` ids é uma tabela do núcleo (sem PII financeira).
- **O que fica mais difícil de mudar:** remover a exceção depois que a política/grants existirem exige migration e
  revisão de retenção; o F4-T01 revisa a trilha do espaço compartilhado (quem é o dono dos espaços listados).
- **Segurança:** um comprometimento da aplicação pode anular a PII antiga (isso é o objetivo), mas não alterar
  outra coluna, linha recente, linha de outro espaço, apagar ou truncar a trilha.

## Regras para o agente de IA

- O job/expurgo só pode tocar `ip` e `user_agent`, linhas do espaço em contexto e com mais de 6 meses; qualquer
  outra alteração na `auditoria_financeira` é proibida (a política, o `GRANT` de coluna e o trigger
  `trg_auditoria_financeira_somente_pii` são as três camadas).
- Não criar role nova, `BYPASSRLS`, contexto global/GUC de manutenção ou função `SECURITY DEFINER` para este fim.
- O corte de 6 meses é uma decisão do dono (DD-03); mudá-lo exige nova decisão em `DECISOES-DONO.md`, migration e
  teste. O serviço nunca aceita corte posterior a agora − 6 meses.
- O job não pode logar IP, user-agent, valor, descrição, e-mail, senha ou token; um espaço com falha é logado sem
  dado do titular e o run continua.

## Referências

- `docs/financas/DECISOES-DONO.md` DD-03; `docs/financas/REGRAS-DE-NEGOCIO.md` RN-112; ADR-0008; ADR-0006
- `database/migrations/V011__financas_lancamentos.sql`; `ExpurgoPiiAuditoriaService`/`ExpurgoPiiAuditoriaJob`
- `docs/financas/THREAT-MODEL.md` R2/I6/I7/T1; `docs/specs/F1-T03-lancamentos.md`
