#!/usr/bin/env node
// Organiza Aí 4.0 — medição de p95 das rotas financeiras no ensaio (F1-T12, DD-06/P4, RNF-02).
//
// Uso:
//   FINANCAS_API_URL=https://ensaio.exemplo \
//   FINANCAS_EMAIL=demo@demo.invalid FINANCAS_SENHA='<senha>' \
//   node scripts/medir-p95-financas.mjs
//
// Opcionais:
//   FINANCAS_REPETICOES=30      medições por rota (5..200)
//   FINANCAS_AQUECIMENTO=3      requisições descartadas por rota (0..20)
//   FINANCAS_LIMIAR_MS=300      limiar de p95 (50..10000)
//   FINANCAS_TIMEOUT_MS=15000   timeout por requisição (1000..120000)
//   FINANCAS_DEADLINE_MS=600000 deadline total da execução (10000..3600000)
//   FINANCAS_LIMITE_RESPOSTA_KB=2048 teto do corpo por resposta, em KB (64..16384)
//   FINANCAS_DATA=AAAA-MM-DD    data pedida em /saldos (omitida = "hoje" do servidor, RN-080)
//   FINANCAS_TEXTO=CARGA4.0     termo da busca em /lancamentos/consulta (até 100; use termo SINTÉTICO —
//                               ele vai para o access log do servidor, risco R21/S8)
//   FINANCAS_RELATORIO=...      salva a tabela em JSON (sem token, e-mail ou corpo de resposta)
//
// O roteiro é EXCLUSIVO do ensaio: recusa o host de produção, recusa http:// fora de localhost e recusa URL com
// caminho ou credenciais. Não cria/edita **dado financeiro**: faz um login (a API cria a sessão), GETs e um logout
// best-effort em `finally`; nunca imprime token/e-mail/corpo. O login/GET usam `redirect: 'error'` (a senha nunca
// é reenviada a outro host) e o corpo tem teto de bytes e prazo total. Encerra com código 1 quando o p95 de alguma
// rota passa do limiar.
//
// Sem dependências: Node >= 18 (fetch e AbortSignal.timeout nativos).
// `--autoteste` roda as asserções offline (percentis, veredito, data, alvo, redirect, limites e prazo), sem rede.
//
// Runbook completo: docs/financas/CARGA-E-P95.md.

import { chmodSync, writeFileSync } from 'node:fs';

/** Produção nunca é alvo da medição (DD-06). */
const HOST_PRODUCAO = 'organizaai.evox.net.br';
const LIMIAR_PADRAO_MS = 300;

/** Percentil por posto mais próximo (nearest-rank), o mesmo critério da evidência de p95. */
function percentil(amostras, p) {
  if (!Array.isArray(amostras) || amostras.length === 0) return null;
  const ordenadas = [...amostras].sort((a, b) => a - b);
  const indice = Math.min(ordenadas.length - 1, Math.max(0, Math.ceil(p * ordenadas.length) - 1));
  return ordenadas[indice];
}

/** Resumo de uma rota a partir das amostras em milissegundos. */
function resumir(amostras) {
  if (!Array.isArray(amostras) || amostras.length === 0) {
    return { n: 0, p50: null, p95: null, p99: null, maximo: null, minimo: null, media: null };
  }
  const soma = amostras.reduce((total, valor) => total + valor, 0);
  return {
    n: amostras.length,
    p50: percentil(amostras, 0.5),
    p95: percentil(amostras, 0.95),
    p99: percentil(amostras, 0.99),
    maximo: Math.max(...amostras),
    minimo: Math.min(...amostras),
    media: soma / amostras.length,
  };
}

/** Veredito: todas as rotas precisam de p95 dentro do limiar (RNF-02). */
function veredito(resultados, limiarMs) {
  return resultados.every((resultado) => resultado.p95 !== null && resultado.p95 <= limiarMs);
}

/** Veredito de uma rota: sem amostra (p95 nulo) nunca é `OK`. */
function vereditoDaRota(p95, limiarMs) {
  return p95 !== null && p95 <= limiarMs ? 'OK' : 'ACIMA';
}

/** Opções do login: `redirect: 'error'` impede reenviar a senha a outro host (S3). */
function opcoesLogin(email, senha) {
  return {
    method: 'POST',
    redirect: 'error',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ email, senha }),
  };
}

/** Opções das leituras: mesmo bloqueio de redirect; o token vai só no cabeçalho (S3). */
function opcoesGet(token) {
  return {
    redirect: 'error',
    headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
  };
}

/** Lê o corpo com teto de bytes (S4): `Content-Length` quando declarado e o fluxo, se preciso. */
async function lerComLimite(resposta, limiteBytes) {
  const cabecalho = resposta.headers.get('content-length');
  const declarado = cabecalho === null ? null : Number(cabecalho);
  if (declarado !== null && Number.isFinite(declarado) && declarado > limiteBytes) {
    throw new Error(`Resposta acima do limite de ${limiteBytes} bytes.`);
  }
  if (!resposta.body) return '';
  const leitor = resposta.body.getReader();
  const pedacos = [];
  let total = 0;
  for (;;) {
    const { done, value } = await leitor.read();
    if (done) break;
    total += value.byteLength;
    if (total > limiteBytes) {
      await leitor.cancel();
      throw new Error(`Resposta acima do limite de ${limiteBytes} bytes.`);
    }
    pedacos.push(value);
  }
  leitor.releaseLock();
  return Buffer.concat(pedacos.map((pedaco) => Buffer.from(pedaco))).toString('utf8');
}

/** Deadline total (S4): a execução falha em vez de rodar sem fim. */
function prazoEsgotado(inicioMs, limiteMs, agoraMs = performance.now()) {
  return agoraMs - inicioMs > limiteMs;
}

function verificarPrazo(inicioMs, opcoes) {
  if (prazoEsgotado(inicioMs, opcoes.deadlineMs)) {
    throw new Error(`Tempo total da medição excedido (${opcoes.deadlineMs} ms).`);
  }
}

/** `AAAA-MM-DD` real (bissexto inclusive), sem `Date`/fuso. */
function dataValida(texto) {
  const partes = /^(\d{4})-(\d{2})-(\d{2})$/.exec(texto || '');
  if (!partes) return false;
  const ano = Number(partes[1]);
  const mes = Number(partes[2]);
  const dia = Number(partes[3]);
  const bissexto = (ano % 4 === 0 && ano % 100 !== 0) || ano % 400 === 0;
  const diasPorMes = [31, bissexto ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  return ano >= 1 && ano <= 9999 && mes >= 1 && mes <= 12 && dia >= 1 && dia <= diasPorMes[mes - 1];
}

/** Valida o alvo: raiz http(s), sem credenciais/caminho, https fora da máquina local e nunca produção. */
function validarAlvo(texto) {
  if (!texto) {
    throw new Error('Defina FINANCAS_API_URL com a raiz da API no ensaio (ex.: https://ensaio.exemplo).');
  }
  let alvo;
  try {
    alvo = new URL(texto);
  } catch {
    throw new Error('FINANCAS_API_URL inválida.');
  }
  if (alvo.protocol !== 'http:' && alvo.protocol !== 'https:') {
    throw new Error('FINANCAS_API_URL precisa ser http(s).');
  }
  if (alvo.username || alvo.password) {
    throw new Error('A URL não pode carregar credenciais; use FINANCAS_EMAIL/FINANCAS_SENHA.');
  }
  if (alvo.pathname !== '/' || alvo.search || alvo.hash) {
    throw new Error('Use a raiz da API, sem caminho/query/fragmento (ex.: https://ensaio.exemplo).');
  }
  const host = alvo.hostname.toLowerCase().replace(/^\[|\]$/g, '').replace(/\.$/, '');
  const local = host === 'localhost' || host === '127.0.0.1' || host === '::1';
  if (!local && alvo.protocol !== 'https:') {
    throw new Error('Fora da máquina local, use https:// (o ensaio é HTTPS).');
  }
  if (host === HOST_PRODUCAO || host.endsWith(`.${HOST_PRODUCAO}`)) {
    throw new Error('Este roteiro é exclusivo do ensaio; produção é proibida (DD-06).');
  }
  return alvo;
}

/** Rotas principais de leitura do 4.0 (a rota legada, depreciada, fica fora — P1/DD-04). */
function rotas(opcoes) {
  const consulta = (extras = {}) =>
    `/api/financas/lancamentos/consulta?${new URLSearchParams({ limite: '50', ...extras }).toString()}`;
  return [
    { rotulo: 'contas', caminho: '/api/financas/contas' },
    { rotulo: 'categorias', caminho: '/api/financas/categorias' },
    { rotulo: 'consulta (1a pagina)', caminho: consulta() },
    { rotulo: 'consulta com texto', caminho: consulta({ texto: opcoes.texto }) },
    {
      rotulo: 'saldos',
      caminho: opcoes.data
        ? `/api/financas/saldos?${new URLSearchParams({ data: opcoes.data }).toString()}`
        : '/api/financas/saldos',
    },
    { rotulo: 'resumo', caminho: '/api/financas/resumo' },
  ];
}

function inteiroDoAmbiente(nome, padrao, minimo, maximo) {
  const bruto = process.env[nome];
  if (bruto === undefined || bruto === '') return padrao;
  if (!/^\d+$/.test(bruto.trim())) throw new Error(`${nome} precisa ser inteiro.`);
  const valor = Number(bruto.trim());
  if (valor < minimo || valor > maximo) throw new Error(`${nome} precisa estar entre ${minimo} e ${maximo}.`);
  return valor;
}

function opcoesDoAmbiente() {
  const email = process.env.FINANCAS_EMAIL;
  const senha = process.env.FINANCAS_SENHA;
  if (!email || !senha) throw new Error('Defina FINANCAS_EMAIL e FINANCAS_SENHA da conta de demonstração do ensaio.');
  const data = process.env.FINANCAS_DATA || null;
  if (data !== null && !dataValida(data)) throw new Error('FINANCAS_DATA precisa ser AAAA-MM-DD válida.');
  const texto = process.env.FINANCAS_TEXTO || 'CARGA4.0';
  if (texto.length > 100) throw new Error('FINANCAS_TEXTO tem o limite de 100 caracteres da busca.');
  return {
    email,
    senha,
    repeticoes: inteiroDoAmbiente('FINANCAS_REPETICOES', 30, 5, 200),
    aquecimento: inteiroDoAmbiente('FINANCAS_AQUECIMENTO', 3, 0, 20),
    limiarMs: inteiroDoAmbiente('FINANCAS_LIMIAR_MS', LIMIAR_PADRAO_MS, 50, 10000),
    timeoutMs: inteiroDoAmbiente('FINANCAS_TIMEOUT_MS', 15000, 1000, 120000),
    deadlineMs: inteiroDoAmbiente('FINANCAS_DEADLINE_MS', 600000, 10000, 3600000),
    limiteRespostaBytes: inteiroDoAmbiente('FINANCAS_LIMITE_RESPOSTA_KB', 2048, 64, 16384) * 1024,
    data,
    texto,
    relatorio: process.env.FINANCAS_RELATORIO || null,
  };
}

/** Login: um POST, sem imprimir e-mail, senha ou token; redirect proibido (S3) e corpo com teto (S4). */
async function autenticar(alvo, opcoes) {
  let resposta;
  try {
    resposta = await fetch(new URL('/api/usuarios/login', alvo), {
      ...opcoesLogin(opcoes.email, opcoes.senha),
      signal: AbortSignal.timeout(opcoes.timeoutMs),
    });
  } catch (erro) {
    throw new Error(`Falha de rede no login (${erro.name}).`);
  }
  if (!resposta.ok) throw new Error(`Login falhou (HTTP ${resposta.status}).`);
  const texto = await lerComLimite(resposta, opcoes.limiteRespostaBytes);
  let corpo;
  try {
    corpo = JSON.parse(texto);
  } catch {
    throw new Error('Login sem JSON na resposta.');
  }
  const token = corpo && corpo.token;
  if (typeof token !== 'string' || token.length < 10 || token.length > 500 || /\s/.test(token)) {
    throw new Error('Login sem token válido.');
  }
  return token;
}

/** Logout best-effort (S7): revoga a sessão criada pelo login; falha aqui não derruba a medição. */
async function encerrarSessao(alvo, token, timeoutMs) {
  try {
    await fetch(new URL('/api/usuarios/logout', alvo), {
      ...opcoesGet(token),
      method: 'POST',
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch {
    // Best-effort: o token expira sozinho e a medição já terminou.
  }
}

/** Uma requisição de leitura medida do início ao fim do corpo; só o caminho aparece em erro. */
async function requisitar(url, token, opcoes) {
  const inicio = performance.now();
  let resposta;
  try {
    resposta = await fetch(url, {
      ...opcoesGet(token),
      signal: AbortSignal.timeout(opcoes.timeoutMs),
    });
  } catch (erro) {
    throw new Error(`Falha de rede em ${url.pathname} (${erro.name}).`);
  }
  const corpo = await lerComLimite(resposta, opcoes.limiteRespostaBytes);
  const ms = performance.now() - inicio;
  if (resposta.status !== 200) throw new Error(`HTTP ${resposta.status} em ${url.pathname}.`);
  try {
    JSON.parse(corpo);
  } catch {
    throw new Error(`Resposta não é JSON em ${url.pathname}.`);
  }
  return { ms, bytes: Buffer.byteLength(corpo) };
}

async function medir(alvo, opcoes) {
  const token = await autenticar(alvo, opcoes);
  try {
    const inicio = performance.now();
    const resultados = [];
    for (const rota of rotas(opcoes)) {
      verificarPrazo(inicio, opcoes);
      const url = new URL(rota.caminho, alvo);
      for (let i = 0; i < opcoes.aquecimento; i++) {
        verificarPrazo(inicio, opcoes);
        await requisitar(url, token, opcoes);
      }
      const amostras = [];
      let bytes = 0;
      for (let i = 0; i < opcoes.repeticoes; i++) {
        verificarPrazo(inicio, opcoes);
        const medida = await requisitar(url, token, opcoes);
        amostras.push(medida.ms);
        bytes = medida.bytes;
      }
      resultados.push({ rotulo: rota.rotulo, ...resumir(amostras), bytes });
    }
    return resultados;
  } finally {
    await encerrarSessao(alvo, token, opcoes.timeoutMs);
  }
}

function formatarMs(valor) {
  return valor === null ? '-' : valor.toFixed(1);
}

function imprimir(alvo, opcoes, resultados) {
  const aprovado = veredito(resultados, opcoes.limiarMs);
  console.log(
    `Alvo: ${alvo.origin} · ${opcoes.repeticoes} medições por rota (aquecimento ${opcoes.aquecimento}) · ` +
      `limiar p95 ${opcoes.limiarMs} ms`,
  );
  console.log(
    'rota'.padEnd(24) +
      'p50'.padStart(8) +
      'p95'.padStart(8) +
      'p99'.padStart(8) +
      'max'.padStart(8) +
      'min'.padStart(8) +
      'bytes'.padStart(9) +
      '  veredito',
  );
  for (const resultado of resultados) {
    console.log(
      resultado.rotulo.padEnd(24) +
        formatarMs(resultado.p50).padStart(8) +
        formatarMs(resultado.p95).padStart(8) +
        formatarMs(resultado.p99).padStart(8) +
        formatarMs(resultado.maximo).padStart(8) +
        formatarMs(resultado.minimo).padStart(8) +
        String(resultado.bytes).padStart(9) +
        '  ' +
        vereditoDaRota(resultado.p95, opcoes.limiarMs),
    );
  }
  console.log(
    aprovado
      ? `OK: p95 <= ${opcoes.limiarMs} ms em todas as rotas (RNF-02).`
      : `ACIMA: alguma rota passou de ${opcoes.limiarMs} ms; registre a medição e avalie otimizar antes de ligar a flag (DD-06).`,
  );
  return aprovado;
}

function salvarRelatorio(caminho, alvo, opcoes, resultados, aprovado) {
  const relatorio = {
    alvo: alvo.origin,
    geradoEm: new Date().toISOString(),
    repeticoes: opcoes.repeticoes,
    aquecimento: opcoes.aquecimento,
    limiarMs: opcoes.limiarMs,
    aprovado,
    rotas: resultados,
  };
  writeFileSync(caminho, `${JSON.stringify(relatorio, null, 2)}\n`, { encoding: 'utf8', mode: 0o600 });
  chmodSync(caminho, 0o600); // o `mode` só vale na criação; garante 0600 se o arquivo já existia
  console.log(`Relatório salvo em ${caminho} (sem token, e-mail ou corpo de resposta).`);
}

async function autoteste() {
  const casos = [];
  const igual = (nome, obtido, esperado) => {
    casos.push({ nome, ok: Object.is(obtido, esperado), obtido, esperado });
  };
  const lanca = (nome, acao) => {
    let lancou = false;
    try {
      acao();
    } catch {
      lancou = true;
    }
    casos.push({ nome, ok: lancou, obtido: lancou, esperado: true });
  };
  const lancaAsync = async (nome, acao) => {
    let lancou = false;
    try {
      await acao();
    } catch {
      lancou = true;
    }
    casos.push({ nome, ok: lancou, obtido: lancou, esperado: true });
  };

  igual('p95 de 1..100', percentil(Array.from({ length: 100 }, (_, i) => i + 1), 0.95), 95);
  igual('p95 de 1..4', percentil([1, 2, 3, 4], 0.95), 4);
  igual('p50 de 1..4 fora de ordem', percentil([4, 1, 3, 2], 0.5), 2);
  igual('p95 de um valor', percentil([10], 0.95), 10);
  igual('percentil de lista vazia', percentil([], 0.95), null);
  const resumo = resumir([3, 1, 2]);
  igual('mínimo', resumo.minimo, 1);
  igual('máximo', resumo.maximo, 3);
  igual('média', resumo.media, 2);
  igual('n do resumo', resumo.n, 3);
  igual(
    'veredito aprovado',
    veredito([{ p95: 299.9 }, { p95: 300 }], 300),
    true,
  );
  igual(
    'veredito reprovado',
    veredito([{ p95: 300.1 }, { p95: 10 }], 300),
    false,
  );
  igual('veredito da rota sem amostra nunca é OK', vereditoDaRota(null, 300), 'ACIMA');
  igual('veredito da rota no limiar é OK', vereditoDaRota(300, 300), 'OK');
  igual('login recusa redirect', opcoesLogin('a@b.invalid', 'x').redirect, 'error');
  igual('GET recusa redirect', opcoesGet('token').redirect, 'error');
  igual('GET não leva corpo', 'body' in opcoesGet('token'), false);
  igual('prazo esgotado', prazoEsgotado(0, 100, 101), true);
  igual('prazo dentro do limite', prazoEsgotado(0, 100, 100), false);
  igual(
    'resposta pequena é lida',
    await lerComLimite(new Response('ok', { headers: { 'Content-Length': '2' } }), 16),
    'ok',
  );
  await lancaAsync('Content-Length acima do limite é recusado', () =>
    lerComLimite(new Response('x'.repeat(64), { headers: { 'Content-Length': '64' } }), 16),
  );
  await lancaAsync('fluxo acima do limite é interrompido', () =>
    lerComLimite(new Response('x'.repeat(64)), 16),
  );
  igual('data bis sexta', dataValida('2028-02-29'), true);
  igual('data não bis sexta', dataValida('2027-02-29'), false);
  igual('data com mês 13', dataValida('2026-13-01'), false);
  igual('data com texto', dataValida('29/11/2026'), false);
  igual('alvo localhost aceito', validarAlvo('http://localhost:8080').origin, 'http://localhost:8080');
  igual('alvo https do ensaio aceito', validarAlvo('https://ensaio.exemplo/').origin, 'https://ensaio.exemplo');
  lanca('recusa produção', () => validarAlvo(`https://${HOST_PRODUCAO}`));
  lanca('recusa subdomínio de produção', () => validarAlvo(`https://app.${HOST_PRODUCAO}`));
  lanca('recusa produção com ponto final', () => validarAlvo(`https://${HOST_PRODUCAO}./`));
  lanca('recusa http remoto', () => validarAlvo('http://ensaio.exemplo'));
  lanca('recusa caminho', () => validarAlvo('https://ensaio.exemplo/api'));
  lanca('recusa credenciais na URL', () => validarAlvo('https://usuario:senha@ensaio.exemplo'));
  const lista = rotas({ texto: 'CARGA4.0', data: '2026-11-29' });
  igual('rotas com nomes únicos', new Set(lista.map((rota) => rota.rotulo)).size, lista.length);
  igual('rotas sob /api', lista.every((rota) => rota.caminho.startsWith('/api/')), true);
  igual('rota de saldos com a data', lista.some((rota) => rota.caminho.includes('data=2026-11-29')), true);
  igual('busca codificada', lista.some((rota) => rota.caminho.includes('texto=CARGA4.0')), true);

  const falhas = casos.filter((caso) => !caso.ok);
  if (falhas.length > 0) {
    console.error(`AUTOTESTE FALHOU (${falhas.length} de ${casos.length}):`);
    for (const falha of falhas) console.error(`- ${falha.nome}: obtido ${falha.obtido}, esperado ${falha.esperado}`);
    process.exit(1);
  }
  console.log(`autoteste OK (${casos.length} asserções).`);
  process.exit(0);
}

async function principal() {
  const alvo = validarAlvo(process.env.FINANCAS_API_URL);
  const opcoes = opcoesDoAmbiente();
  const resultados = await medir(alvo, opcoes);
  const aprovado = imprimir(alvo, opcoes, resultados);
  if (opcoes.relatorio) salvarRelatorio(opcoes.relatorio, alvo, opcoes, resultados, aprovado);
  process.exit(aprovado ? 0 : 1);
}

if (process.argv.slice(2).includes('--autoteste')) {
  autoteste().catch((erro) => {
    console.error(`AUTOTESTE FALHOU: ${erro.message}`);
    process.exit(1);
  });
} else {
  principal().catch((erro) => {
    console.error(`Falha: ${erro.message}`);
    process.exit(2);
  });
}
