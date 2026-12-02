# Inventário de dados pessoais — Organiza Aí

> **Documento interno**, não é a política pública. Referência pública: `/privacidade` (texto em
> `frontend/src/app/pages/legal/legal.component.html`). Mantido conforme
> `dev-standards/13-privacy-lgpd/lgpd-guidelines.md` §1 e o checklist de PR da skill `ds-privacy`.
> **Criado na F1-T15-web (2026-12-02)** porque o repositório ainda não tinha o inventário e a publicação da
> política financeira exige a base interna coerente.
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
| Lançamentos, transferências e ajustes (descrição, valor em centavos, datas, situação, conta, categoria, direção e motivo do ajuste) | Financeiro | Registrar/exibir lançamentos, calcular saldos e resumos, sincronizar | Execução de contrato (V) | `lancamentos` | Enquanto a conta existir | API/app do titular |
| Trilha de auditoria financeira (operação, data/hora, valores antes/depois, autoria) | Auditoria/segurança | Comprovar operações, prevenir fraude e abuso | Legítimo interesse (IX) | `auditoria_financeira` | Enquanto a conta existir; a retenção completa é definida na F3-T07 | API; acesso restrito |
| Endereço IP e user-agent da trilha | PII de segurança | Segurança e auditoria das operações | Legítimo interesse (IX) | `auditoria_financeira` | **Anonimizados após 6 meses** (DD-03/ADR-0012) | API/operação com acesso restrito |
| Token de sessão (hash SHA-256), IP/user-agent de sessão, tentativas de login e auditoria administrativa | Segurança/sessão | Autenticar, manter sessão, bloquear abuso e auditar ações administrativas | Execução de contrato (V); legítimo interesse (IX) | `sessoes`, `tentativas_login`, `auditoria_admin` | Sessão expira/é revogada; tentativas de login por **6 meses**; a retenção da auditoria administrativa e o expurgo de IP/UA do núcleo (**R16**) ficam com a **F3-T07** | API/operação |
| Preferências locais (tema, metas e preferências de foco) | Preferência | Experiência de uso no dispositivo | Execução de contrato (V) | `localStorage` do navegador / armazenamento local do app | Até o usuário limpar ou o dispositivo trocar | O próprio usuário |
| Cópia de segurança do banco (dump completo) | Cópia/segurança | Recuperação e continuidade do serviço | Execução de contrato (V) + legítimo interesse (IX) — **RIPD do dono** | Backup local da VM e bucket **Backblaze B2** (cifrado com `age`) | **14 dias local / 30 dias remoto**; exclusão não imediata, com reconciliação na restauração | Operação; o B2 só recebe o `.age` |

## 2. Operadores e transferências

- **Provedor de infraestrutura:** hospeda a API e o banco no **Brasil**.
- **Backblaze B2:** **operador** da cópia externa; recebe o dump **completo e cifrado** (todos os espaços e a
  trilha) e **não** tem a chave privada do `age`, que fica com o dono fora da infraestrutura. A região contratada
  caracteriza **transferência internacional** e deve ser registrada no RIPD antes de ligar a flag.
- Não há analytics, publicidade, IA ou Open Finance na 4.0 (DD-11). Nenhum número de cartão ou credencial bancária
  é coletado.

## 3. Direitos do titular (implementação)

- **Acesso/correção:** perfil e telas do produto.
- **Eliminação:** exclusão de conta remove o espaço, os dados financeiros e a trilha (DD-03); backups expiram em
  14/30 dias e a restauração reaplica exclusões posteriores.
- **Portabilidade/exportação:** os dados de Tarefas já são visíveis no produto; a exportação estruturada dos dados
  financeiros é a **F3-T03**. Até lá, o pedido é atendido pelo canal de contato (prazo de 15 dias).
- **Revogação de consentimento:** notificações locais, quando ativadas.

## 4. Pendências do dono (produto/jurídico)

- Validar a base legal e o **RIPD**, incluindo o backup externo (operador, transferência internacional, retenção
  e exclusão não imediata) e a região do bucket.
- Definir a **retenção completa** da trilha de auditoria e da PII do núcleo (F3-T07/R16) e o prazo da trilha no
  espaço compartilhado (F4-T01).
- Revisar e assinar a política/termos antes de ligar a flag (checklist 5.2b/§11).
