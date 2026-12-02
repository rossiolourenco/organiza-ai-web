# Inventário de dados pessoais — Organiza Aí

> **Documento interno**, não é a política pública. Referência pública: `/privacidade` (texto em
> `frontend/src/app/pages/legal/legal.component.html`). Mantido conforme
> `dev-standards/13-privacy-lgpd/lgpd-guidelines.md` §1 e o checklist de PR da skill `ds-privacy`.
> **Criado na F1-T15-web (2026-12-02)** porque o repositório ainda não tinha o inventário e a publicação da
> política financeira exige a base interna coerente. **Revisado na rodada 1 da auditoria (2026-12-02):** retenção
> do núcleo (tentativas/login, auditoria administrativa e sessões) fiel ao código, armazenamento local, logs do
> Nginx, `chaves_idempotencia`, observação livre e backup em claro na falha de cifra.
>
> Orientação técnica: base legal e RIPD **não** são definidos pelo agente; as pendências do dono estão na última
> seção. Nenhum dado real de usuário é usado neste documento.

## 1. Dados e tratamentos

| Dado | Categoria | Finalidade | Base legal (art. 7º) | Onde fica | Retenção | Quem acessa |
|---|---|---|---|---|---|---|
| Nome, e-mail e senha (hash BCrypt) | Cadastral | Criar conta, autenticar, comunicar | Execução de contrato (V) | `usuarios` | Enquanto a conta existir | API/app; suporte com acesso restrito |
| Conteúdo de Tarefas (tarefas, notas, categorias, hábitos e registros, planejamento, sessões de foco) | Conteúdo | Entregar o módulo Tarefas e sincronizar | Execução de contrato (V) | `tarefas`, `categorias`, `habitos`, `habito_registros`, `planejamentos`, `sessoes_foco` | Enquanto a conta existir | API/app do titular |
| Contas financeiras (nome, tipo, saldo inicial em centavos, moeda, cor, ícone, data do saldo inicial, arquivamento) | Financeiro | Registrar/exibir contas e calcular saldos | Execução de contrato (V) | `contas_financeiras` | Enquanto a conta existir | API/app do titular |
| Categorias financeiras (nome, natureza, categoria pai, cor, ícone) | Financeiro | Classificar lançamentos | Execução de contrato (V) | `categorias_financeiras` | Enquanto a conta existir | API/app do titular |
| Lançamentos, transferências e ajustes (descrição, valor em centavos, datas, situação, conta, categoria, direção, motivo do ajuste e **observação livre até 2.000 caracteres**) | Financeiro | Registrar/exibir lançamentos, calcular saldos e resumos, sincronizar | Execução de contrato (V) | `lancamentos` | Enquanto a conta existir | API/app do titular |
| Trilha de auditoria financeira (operação, data/hora, **snapshot dos campos antes/depois, inclusive observação**, autoria) | Auditoria/segurança | Comprovar operações, prevenir fraude e abuso | Legítimo interesse (IX) | `auditoria_financeira` | Enquanto a conta existir; a retenção completa é definida na F3-T07 | API; acesso restrito |
| Endereço IP e user-agent da trilha **financeira** | PII de segurança | Segurança e auditoria das operações financeiras | Legítimo interesse (IX) | `auditoria_financeira` | **Anonimizados após 6 meses** (DD-03/ADR-0012) | API/operação com acesso restrito |
| Chaves de idempotência (chave, hash da requisição e **resposta JSON** da operação) | Técnico/operacional | Evitar duplicidade e responder replay seguro | Execução de contrato (V) | `chaves_idempotencia` | **24 horas** (R9/RN-100), expurgadas no contexto do espaço | API |
| Sessões (hash do token, IP, user-agent, criação, último uso, expiração e revogação) | Segurança/sessão | Autenticar e manter a sessão | Execução de contrato (V); legítimo interesse (IX) | `sessoes` | Válidas até expirarem ou serem revogadas; **removidas na exclusão da conta** (cascata de `usuarios`) | API/operação |
| Tentativas de login (e-mail, sucesso/falha, motivo, IP e user-agent) | Segurança | Bloquear abuso e investigar acessos | Legítimo interesse (IX) | `tentativas_login` | Enquanto a conta existir; **removidas por e-mail na exclusão da conta**; não há expurgo por idade (R16/F3-T07) | API/operação |
| Auditoria administrativa (ator, ação, recurso, resultado, IP, user-agent, detalhes) | Auditoria/segurança | Auditar ações administrativas | Legítimo interesse (IX) | `auditoria_admin` | Enquanto a conta existir; na exclusão, **autoria anonimizada** e IP/UA mantidos até a retenção do núcleo (R16/F3-T07) | Admin/operação com acesso restrito |
| Armazenamento local do navegador (token de sessão, nome/e-mail do perfil e preferências de tema, módulo e foco) | Sessão/preferência | Manter login e experiência de uso | Execução de contrato (V) | `localStorage` do navegador | Até logout/expiração ou limpeza dos dados do navegador; **risco de XSS** mitigado por CSP/escape (R1/DD-08/DD-09) | O próprio titular; scripts da origem (risco XSS) |
| Logs do Nginx (`access.log`, `error.log`, `financas-access.log`: IP, user-agent, caminho e status) | Segurança/operação | Segurança, diagnóstico e auditoria de acesso | Legítimo interesse (IX) | Servidor (Nginx) | Conforme a rotação/retenção do host; **DD-07 remove a query do `financas-access.log`** (aplicação pendente) e o `error.log` mantém a query em 5xx/timeout/499 (residual aceito/R21) | Operação/infraestrutura |
| Cópia de segurança do banco (dump completo) | Cópia/segurança | Recuperação e continuidade do serviço | Execução de contrato (V) + legítimo interesse (IX) — **RIPD do dono** | Backup local da VM e bucket **Backblaze B2** (cifrado com `age`) | **14 dias local**; remoto **conforme o ciclo de vida configurado** (recomendado/condição de release: 30 dias); exclusão não imediata, com reconciliação na restauração | Operação; o B2 só recebe o `.age` |
| Dump em claro residual (quando a cifra falha) | Cópia/segurança | Preservar o único backup até a próxima execução | Execução de contrato (V) + legítimo interesse (IX) | `/var/backups/organiza-ai/*.dump` (`0600`) | No máximo um arquivo, até a próxima execução bem-sucedida | Operação/root |

## 2. Operadores e transferências

- **Provedor de infraestrutura:** hospeda a API e o banco no **Brasil**.
- **Backblaze B2:** **operador** da cópia externa; recebe o dump **completo e cifrado** (todos os espaços e a
  trilha) e **não** tem a chave privada do `age`, que fica com o dono fora da infraestrutura. A região contratada
  caracteriza **transferência internacional**. **Pendente do dono:** DPA/cláusulas contratuais, região/país,
  mecanismo do **art. 33 da LGPD** e registro no RIPD **antes de ativar o backup**.
- Não há analytics, publicidade, IA ou Open Finance na 4.0 (DD-11). Nenhum número de cartão ou credencial bancária
  é coletado.

## 3. Direitos do titular (implementação)

- **Acesso/correção:** perfil e telas do produto.
- **Eliminação:** exclusão de conta remove o espaço, os dados financeiros e a trilha (DD-03); tentativas de login do
  e-mail são removidas, sessões são removidas e a autoria da auditoria administrativa é anonimizada (IP/UA do núcleo
  seguem na F3-T07). Backups expiram em 14/até 30 dias (conforme o lifecycle) e a restauração reaplica exclusões
  posteriores.
- **Pedido pelo suporte:** respondido ao **e-mail cadastrado**, com **verificação de identidade**, prazo de até
  **15 dias** e registro do pedido.
- **Portabilidade/exportação:** os dados de Tarefas já são visíveis no produto; a exportação estruturada dos dados
  financeiros é a **F3-T03**. Até lá, o pedido é atendido pelo canal de contato (prazo de 15 dias).
- **Revogação de consentimento:** notificações locais, quando ativadas.

## 4. Pendências do dono (produto/jurídico)

- Validar a base legal e o **RIPD**, incluindo o backup externo (operador, **DPA/cláusulas**, **região/país**,
  **mecanismo do art. 33**, retenção 14/até 30 e exclusão não imediata com reconciliação).
- Definir a **retenção completa** da trilha de auditoria e da PII do núcleo — `tentativas_login`, `auditoria_admin`
  e `sessoes` (F3-T07/R16) — e o prazo da trilha no espaço compartilhado (F4-T01).
- Registrar no RIPD os **gaps de verificação de idade** e do **encarregado (DPO)**, se aplicável, sem inventar
  contato que não exista.
- Revisar e assinar a política/termos antes de ligar a flag (checklist 5.2b/§11).
