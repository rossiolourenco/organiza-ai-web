#!/usr/bin/env node
// Organiza Aí 4.0 — verificação da CSP da SPA e do access log sem query (F1-T13-web).
//
// Decisões do dono: DD-07 (P6, `?texto=` no access log) e DD-08 (P8, CSP da SPA) em
// docs/financas/DECISOES-DONO.md. Runbook: docs/financas/CSP-E-NGINX.md.
//
// Uso (depois de `npm run build`):
//   cd frontend && npm run build:verificar-csp
//   node scripts/verificar-csp-financas.mjs [--chrome <caminho-do-chrome>]
//
// O que este teste prova:
//   1. os trechos versionados em docs/deploy/nginx/ existem e têm o conteúdo exigido —
//      política de bloqueio e report-only idênticas, **exatamente** as 12 diretivas (extra,
//      repetida, `script-src-elem`/`script-src-attr` e `unsafe-inline` fora de `style-src`
//      reprovam), um header CSP ativo por arquivo (comentado não conta), sem
//      `*`/`unsafe-eval`/host externo, `frame-ancestors 'none'`, `object-src 'none'`,
//      `base-uri 'self'`, e `log_format` sem `$request`/`$request_uri`/`$args`/
//      `$query_string` (só `$uri`) em um `location ^~ /api/financas/` (sem `^~` reprova);
//      os extratores ancoram `^add_header`/`^log_format`/`^location` e ignoram `#`;
//   2. o build de produção (frontend/dist/frontend/browser) não tem script/estilo inline
//      nem origem externa em `<script>`/`<link>`/CSS — o que quebraria sob a política;
//   3. a SPA **roda de verdade** com a política de bloqueio servida como header HTTP:
//      Chrome headless abre o build de produção e o login é renderizado. Um controle
//      negativo (`default-src 'none'`) prova que o teste detectaria um bloqueio, e o
//      modo report-only (ensaio) não bloqueia nada.
//
// Sem dependências novas: só Node >= 18 (módulos nativos) e o Chrome que o projeto já
// exige para o Karma. Chrome: `--chrome`, `CHROME_BIN` ou o caminho padrão do sistema.
// Os perfis temporários do Chrome são removidos no fim e também em SIGINT/SIGTERM.
// NÃO altera a aplicação, o banco ou o Nginx; NÃO faz deploy.

import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { extname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const RAIZ = resolve(fileURLToPath(new URL('..', import.meta.url)));
const DIR_NGINX = join(RAIZ, 'docs/deploy/nginx');
const DIST = join(RAIZ, 'frontend/dist/frontend/browser');
const ANGULAR_JSON = join(RAIZ, 'frontend/angular.json');
const DOC_DEPLOY = join(RAIZ, 'docs/DEPLOY-VM-NGINX.md');

const ARQUIVO_BLOQUEIO = join(DIR_NGINX, 'csp-spa-bloqueio.conf');
const ARQUIVO_REPORT_ONLY = join(DIR_NGINX, 'csp-spa-report-only.conf');
const ARQUIVO_LOG_FORMAT = join(DIR_NGINX, 'financas-log-sem-query.conf');
const ARQUIVO_LOCATION = join(DIR_NGINX, 'financas-location-sem-query.conf');

const NOME_LOG_FORMAT = 'financas_sem_query';
const ARQUIVO_ACCESS_LOG = '/var/log/nginx/financas-access.log';

/** Diretivas e valores exigidos pela DD-08 (comparação sem ordem). */
const DIRETIVAS_EXIGIDAS = new Map([
  ['default-src', ["'self'"]],
  ['script-src', ["'self'"]],
  ['style-src', ["'self'", "'unsafe-inline'"]],
  ['img-src', ["'self'"]],
  ['font-src', ["'self'"]],
  ['connect-src', ["'self'"]],
  ['media-src', ["'none'"]],
  ['object-src', ["'none'"]],
  ['frame-src', ["'none'"]],
  ['frame-ancestors', ["'none'"]],
  ['base-uri', ["'self'"]],
  ['form-action', ["'self'"]],
]);

let verificacoes = 0;
let falhas = 0;

/** Perfis temporários do Chrome em uso (removidos também em SIGINT/SIGTERM). */
const perfisTemporarios = new Set();

function limparPerfisTemporarios() {
  for (const perfil of perfisTemporarios) {
    try {
      rmSync(perfil, { recursive: true, force: true });
    } catch {
      // melhor esforço na saída
    }
  }
  perfisTemporarios.clear();
}

for (const [sinal, codigo] of [['SIGINT', 130], ['SIGTERM', 143]]) {
  process.on(sinal, () => {
    limparPerfisTemporarios();
    console.error(`\nInterrompido (${sinal}) — perfis temporários do Chrome removidos.`);
    process.exit(codigo);
  });
}

function secao(titulo) {
  console.log(`\n== ${titulo} ==`);
}

function ok(mensagem) {
  verificacoes += 1;
  console.log(`  ok  ${mensagem}`);
}

function falhar(mensagem) {
  verificacoes += 1;
  falhas += 1;
  console.error(`  FALHOU  ${mensagem}`);
}

function verificar(condicao, mensagemOk, mensagemFalha) {
  if (condicao) ok(mensagemOk);
  else falhar(mensagemFalha ?? mensagemOk);
}

function relativo(caminho) {
  return caminho.startsWith(RAIZ + sep) ? caminho.slice(RAIZ.length + 1) : caminho;
}

function lerObrigatorio(caminho) {
  if (!existsSync(caminho)) {
    falhar(`arquivo versionado ausente: ${relativo(caminho)}`);
    return null;
  }
  return readFileSync(caminho, 'utf8');
}

function normalizarPolitica(politica) {
  return politica.replace(/\s+/g, ' ').trim();
}

/** Extrai o header CSP (`Content-Security-Policy` ou `-Report-Only`) de um include (ignora comentários). */
function extrairCsp(texto) {
  const achado = /^add_header\s+(Content-Security-Policy(?:-Report-Only)?)\s+"([^"]+)"\s+always\s*;/im.exec(texto);
  if (!achado) return null;
  return { nome: achado[1], politica: normalizarPolitica(achado[2]) };
}

/** Quantos `add_header Content-Security-Policy*` ativos (não comentados) existem no texto. */
function contarHeadersCsp(texto) {
  return [...texto.matchAll(/^add_header\s+Content-Security-Policy(?:-Report-Only)?\s+"/gim)].length;
}

/** Converte a política em diretivas, registrando nomes repetidos. */
function analisarPolitica(politica) {
  const mapa = new Map();
  const repetidas = [];
  for (const parte of politica.split(';')) {
    const partes = parte.trim().split(/\s+/).filter(Boolean);
    if (partes.length === 0) continue;
    const [nome, ...valores] = partes;
    const chave = nome.toLowerCase();
    if (mapa.has(chave)) repetidas.push(chave);
    mapa.set(chave, valores);
  }
  return { mapa, repetidas };
}

function mesmosValores(esperados, obtidos) {
  if (esperados.length !== obtidos.length) return false;
  const conjunto = new Set(obtidos.map((valor) => valor.toLowerCase()));
  return esperados.every((valor) => conjunto.has(valor.toLowerCase()));
}

/** Extrai `{ nome, valor }` do `log_format` (ignora comentários; concatena os segmentos entre aspas simples). */
function extrairLogFormat(texto) {
  const achado = /^log_format\s+([A-Za-z0-9_]+)\s+([\s\S]*?);/im.exec(texto);
  if (!achado) return null;
  const valor = achado[2]
    .split("'")
    .filter((_, indice) => indice % 2 === 1)
    .join('');
  return { nome: achado[1], valor };
}

/** Extrai o corpo do `location ^~ /api/financas/ { ... }` (ignora comentários; exige o modificador `^~`). */
function extrairLocation(texto) {
  const achado = /^location\s+\^~\s+\/api\/financas\/\s*\{/im.exec(texto);
  if (!achado) return null;
  const abre = texto.indexOf('{', achado.index);
  const fecha = texto.indexOf('}', abre);
  if (abre < 0 || fecha < 0) return null;
  return texto.slice(abre + 1, fecha);
}

// ---------------------------------------------------------------------------------
// 0. Extratores: âncoras e comentários (não casar `# add_header`, `# log_format`, `# location`)
// ---------------------------------------------------------------------------------

function verificarExtratores() {
  secao('Extratores (âncoras e comentários)');

  const cspComentada = '# add_header Content-Security-Policy "default-src \'none\';" always;';
  const logComentado = "# log_format financas_sem_query '$args';";
  const locationComentada = '# location ^~ /api/financas/ { access_log off; }';

  verificar(extrairCsp(cspComentada) === null, '`# add_header` comentado é ignorado',
    'extrator de CSP casou linha comentada');
  verificar(extrairLogFormat(logComentado) === null, '`# log_format` comentado é ignorado',
    'extrator de log_format casou linha comentada');
  verificar(extrairLocation(locationComentada) === null, '`# location` comentado é ignorado',
    'extrator de location casou linha comentada');
  verificar(contarHeadersCsp(cspComentada) === 0, 'header CSP comentado não conta como ativo',
    'contagem de headers CSP casou linha comentada');

  // Positivos: o extrator continua funcionando quando a diretiva está ativa.
  verificar(extrairCsp("add_header Content-Security-Policy \"default-src 'self';\" always;") !== null,
    'extrator de CSP lê a diretiva ativa', 'extrator de CSP não lê diretiva ativa');
  verificar(extrairLogFormat("log_format financas_sem_query '$uri $status';") !== null,
    'extrator de log_format lê a diretiva ativa', 'extrator de log_format não lê diretiva ativa');
  verificar(extrairLocation('location ^~ /api/financas/ {\n  proxy_pass http://127.0.0.1:8080;\n}') !== null,
    'extrator de location lê a diretiva ativa com `^~`', 'extrator de location não lê diretiva ativa');
  verificar(extrairLocation('location /api/financas/ {\n  proxy_pass http://127.0.0.1:8080;\n}') === null,
    'location sem `^~` é reprovado', 'location sem `^~` passou pelo extrator');
}

// ---------------------------------------------------------------------------------
// 1. Trechos versionados de Nginx/CSP
// ---------------------------------------------------------------------------------

function verificarTrechosVersionados() {
  secao('Trechos de Nginx/CSP versionados (DD-07/DD-08)');

  const textoBloqueio = lerObrigatorio(ARQUIVO_BLOQUEIO);
  const textoReportOnly = lerObrigatorio(ARQUIVO_REPORT_ONLY);
  const textoLogFormat = lerObrigatorio(ARQUIVO_LOG_FORMAT);
  const textoLocation = lerObrigatorio(ARQUIVO_LOCATION);
  if (!textoBloqueio || !textoReportOnly || !textoLogFormat || !textoLocation) return null;

  const bloqueio = extrairCsp(textoBloqueio);
  const reportOnly = extrairCsp(textoReportOnly);

  verificar(bloqueio !== null, 'csp-spa-bloqueio.conf tem `add_header Content-Security-Policy "..." always;`',
    'csp-spa-bloqueio.conf sem `add_header Content-Security-Policy "..." always;`');
  verificar(reportOnly !== null, 'csp-spa-report-only.conf tem `add_header Content-Security-Policy-Report-Only "..." always;`',
    'csp-spa-report-only.conf sem `add_header Content-Security-Policy-Report-Only "..." always;`');
  if (!bloqueio || !reportOnly) return null;

  verificar(bloqueio.nome === 'Content-Security-Policy', 'o include de produção usa o header de bloqueio');
  verificar(reportOnly.nome === 'Content-Security-Policy-Report-Only', 'o include de ensaio usa o header Report-Only');
  verificar(bloqueio.politica === reportOnly.politica,
    'as políticas de bloqueio e report-only são idênticas (só muda o header)',
    'as políticas de bloqueio e report-only divergem');

  const headersAtivos = [
    [ARQUIVO_BLOQUEIO, textoBloqueio],
    [ARQUIVO_REPORT_ONLY, textoReportOnly],
  ];
  for (const [caminho, texto] of headersAtivos) {
    const total = contarHeadersCsp(texto);
    verificar(total === 1, `${relativo(caminho)} declara um único header CSP ativo`,
      `${relativo(caminho)} tem ${total} headers CSP ativos (só um por arquivo; headers comentados não contam)`);
  }

  const politica = bloqueio.politica;
  const { mapa: diretivas, repetidas } = analisarPolitica(politica);

  verificar(repetidas.length === 0, 'nenhuma diretiva CSP repetida',
    `diretivas repetidas: ${[...new Set(repetidas)].join(', ')} (o navegador aplicaria a primeira e o verificador veria a última)`);
  const extras = [...diretivas.keys()].filter((nome) => !DIRETIVAS_EXIGIDAS.has(nome));
  const faltando = [...DIRETIVAS_EXIGIDAS.keys()].filter((nome) => !diretivas.has(nome));
  verificar(extras.length === 0 && faltando.length === 0,
    'o conjunto de diretivas é exatamente o esperado (sem extras nem faltando)',
    `diretivas fora do contrato: ${extras.join(', ') || '—'}; faltando: ${faltando.join(', ') || '—'}`);
  for (const nome of ['script-src-elem', 'script-src-attr']) {
    verificar(!diretivas.has(nome), `sem \`${nome}\` (script só por \`script-src\`)`,
      `política com \`${nome}\` — pode afrouxar o \`script-src\``);
  }

  for (const [nome, esperados] of DIRETIVAS_EXIGIDAS) {
    const obtidos = diretivas.get(nome);
    verificar(
      obtidos !== undefined && mesmosValores(esperados, obtidos),
      `diretiva \`${nome}\` = ${esperados.join(' ')}`,
      `diretiva \`${nome}\` ausente ou diferente do exigido (esperado: ${esperados.join(' ')}; obtido: ${
        obtidos === undefined ? 'ausente' : obtidos.join(' ')
      })`,
    );
  }

  const valoresDeTodas = [...diretivas.values()].flat();
  verificar(!valoresDeTodas.includes('*'), 'nenhuma diretiva usa o curinga `*`', 'política com curinga `*`');
  verificar(!valoresDeTodas.some((valor) => /^https?:\/\//i.test(valor)),
    'nenhuma diretiva aponta para host externo (só a própria origem)',
    'política com host externo (`http(s)://`)');
  const script = diretivas.get('script-src') ?? [];
  for (const proibido of ["'unsafe-inline'", "'unsafe-eval'", 'data:', 'blob:']) {
    verificar(!script.some((valor) => valor.toLowerCase() === proibido.toLowerCase()),
      `script-src sem ${proibido}`, `script-src com ${proibido}`);
  }
  const comUnsafeInline = [...diretivas]
    .filter(([, valores]) => valores.some((valor) => valor.toLowerCase() === "'unsafe-inline'"))
    .map(([nome]) => nome);
  verificar(comUnsafeInline.length === 1 && comUnsafeInline[0] === 'style-src',
    "`unsafe-inline` só em `style-src` (estilos de componente do Angular, sem script)",
    `\`unsafe-inline\` fora de \`style-src\`: ${comUnsafeInline.filter((nome) => nome !== 'style-src').join(', ')
      || '(ausente do style-src)'}`);
  const comUnsafeEval = [...diretivas]
    .filter(([, valores]) => valores.some((valor) => valor.toLowerCase() === "'unsafe-eval'"))
    .map(([nome]) => nome);
  verificar(comUnsafeEval.length === 0, 'nenhuma diretiva usa `unsafe-eval`',
    `\`unsafe-eval\` em: ${comUnsafeEval.join(', ')}`);
  verificar(!politica.includes('report-uri') && !politica.includes('report-to'),
    'sem `report-uri`/`report-to` (não há coletor nesta fase; violações do ensaio vão ao console)',
    'política com `report-uri`/`report-to` sem coletor definido');

  // --- log sem query (DD-07) ---
  const formato = extrairLogFormat(textoLogFormat);
  verificar(formato !== null, 'financas-log-sem-query.conf declara um `log_format`',
    'financas-log-sem-query.conf sem `log_format`');
  if (formato) {
    verificar(formato.nome === NOME_LOG_FORMAT, `o formato se chama \`${NOME_LOG_FORMAT}\``,
      `nome do formato inesperado: ${formato.nome}`);
    verificar(formato.valor.includes('$uri'), 'o formato registra o caminho (`$uri`)',
      'o formato não registra `$uri`');
    verificar(formato.valor.includes('$status'), 'o formato registra o status (`$status`)',
      'o formato não registra o status');
    // `$request` traz a linha inteira (com query); `$request_method`/`$request_time`/`$request_id` são seguros.
    const proibidos = [
      ['$request (linha inteira)', /\$request(?![A-Za-z0-9_])/],
      ['$request_uri (com query)', /\$request_uri/],
      ['$args', /\$args/],
      ['$query_string', /\$query_string/],
      ['$is_args', /\$is_args/],
    ];
    for (const [nome, padrao] of proibidos) {
      verificar(!padrao.test(formato.valor),
        `o formato não registra \`${nome}\` (sem query string)`,
        `o formato registra \`${nome}\` (query string vazaria ao log)`);
    }
  }

  const location = extrairLocation(textoLocation);
  verificar(location !== null, 'financas-location-sem-query.conf declara `location ^~ /api/financas/`',
    'financas-location-sem-query.conf sem `location ^~ /api/financas/` (o `^~` garante precedência sobre `location ~`)');
  if (location) {
    const corpo = location.replace(/\s+/g, ' ');
    verificar(
      new RegExp(`access_log\\s+${ARQUIVO_ACCESS_LOG.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\s+${NOME_LOG_FORMAT}\\s*;`).test(corpo),
      `o location usa \`${ARQUIVO_ACCESS_LOG}\` com o formato sem query`,
      'o location não usa o formato sem query (ou aponta para outro arquivo de log)',
    );
    verificar(/proxy_pass\s+http:\/\/127\.0\.0\.1:8080\s*;/.test(corpo),
      '`proxy_pass` para o loopback sem URI (caminho e query chegam intactos ao backend)',
      '`proxy_pass` ausente ou com URI (quebraria caminho/query da API)');
    for (const header of ['Host $host', 'X-Real-IP $remote_addr', 'X-Forwarded-For $proxy_add_x_forwarded_for',
      'X-Forwarded-Proto $scheme']) {
      verificar(corpo.includes(`proxy_set_header ${header}`), `o location repassa \`${header}\``,
        `o location não repassa \`${header}\` (difere do /api/ do guia)`);
    }
    verificar(/proxy_read_timeout\s+30s\s*;/.test(corpo), 'o location mantém `proxy_read_timeout 30s`',
      'o location perdeu `proxy_read_timeout 30s`');
    verificar(!corpo.includes('add_header'), 'o location não declara `add_header` (não quebra a herança do `server`)',
      'o location declara `add_header` e deixaria de herdar os headers do `server`');
    verificar(!corpo.includes('rewrite'), 'o location não reescreve o caminho', 'o location tem `rewrite`');
  }

  const docDeploy = existsSync(DOC_DEPLOY) ? readFileSync(DOC_DEPLOY, 'utf8') : '';
  verificar(docDeploy.includes('docs/deploy/nginx/'),
    'docs/DEPLOY-VM-NGINX.md aponta para os trechos versionados em docs/deploy/nginx/',
    'docs/DEPLOY-VM-NGINX.md não aponta para docs/deploy/nginx/ (trecho versionado sem uso documentado)');

  return politica;
}

// ---------------------------------------------------------------------------------
// 2. Build de produção sem inline nem origem externa
// ---------------------------------------------------------------------------------

function arquivosDoBuild(extensao) {
  if (!existsSync(DIST)) return [];
  return readdirSync(DIST).filter((nome) => nome.endsWith(extensao));
}

function verificarBuildDeProducao() {
  secao('Build de produção (frontend/dist/frontend/browser)');

  const caminhoIndex = join(DIST, 'index.html');
  if (!existsSync(caminhoIndex)) {
    falhar('build ausente: rode `cd frontend && npm run build` antes de `npm run build:verificar-csp`');
    return false;
  }
  const index = readFileSync(caminhoIndex, 'utf8');

  if (!existsSync(ANGULAR_JSON)) {
    falhar('frontend/angular.json ausente');
    return false;
  }
  const angular = JSON.parse(readFileSync(ANGULAR_JSON, 'utf8'));
  const production = angular?.projects?.frontend?.architect?.build?.configurations?.production;
  verificar(production?.optimization?.styles?.inlineCritical === false,
    'angular.json: production com `inlineCritical: false` (sem CSS crítico inline)',
    'angular.json: `inlineCritical` não é `false` — o build geraria estilo inline bloqueado pela CSP');

  const tagsScript = index.match(/<script\b[^>]*>/gi) ?? [];
  const semSrc = tagsScript.filter((tag) => !/\bsrc\s*=/i.test(tag));
  verificar(tagsScript.length > 0, 'index.html carrega os bundles por `<script src>`',
    'index.html sem `<script src>` (build inesperado)');
  verificar(semSrc.length === 0, 'index.html sem `<script>` inline',
    `index.html tem ${semSrc.length} \`<script>\` sem src (seria bloqueado por script-src 'self')`);
  verificar(!/<style\b/i.test(index), 'index.html sem `<style>` inline',
    'index.html com `<style>` inline (seria bloqueado pela CSP)');
  verificar(!/\son[a-z]+\s*=/i.test(index), 'index.html sem handler inline `on…=`',
    'index.html com handler inline `on…=` (bloqueado por script-src sem unsafe-inline)');
  verificar(!/javascript:/i.test(index), 'index.html sem URL `javascript:`',
    'index.html com URL `javascript:`');
  verificar(/<base\s+href="\/"/i.test(index), 'index.html com `<base href="/">`',
    'index.html sem `<base href="/">`');

  const tagsComSrc = index.match(/<(?:script|link)\b[^>]*>/gi) ?? [];
  const externos = [];
  for (const tag of tagsComSrc) {
    const atributo = /\b(?:src|href)\s*=\s*"([^"]+)"/i.exec(tag);
    if (!atributo) continue;
    const valor = atributo[1].trim();
    if (/^(?:https?:)?\/\//i.test(valor) || /^(?:https?|data|blob):/i.test(valor)) externos.push(valor);
  }
  verificar(externos.length === 0, 'scripts/estilos só da própria origem (caminhos relativos)',
    `scripts/estilos com origem externa/scheme: ${externos.join(', ')}`);

  const css = arquivosDoBuild('.css');
  verificar(css.length > 0, 'build com o CSS global emitido', 'build sem arquivo CSS (build inesperado)');
  const problemasCss = [];
  for (const arquivo of css) {
    const texto = readFileSync(join(DIST, arquivo), 'utf8');
    if (/@import\b/i.test(texto)) problemasCss.push(`${arquivo}: @import`);
    if (/url\(\s*['"]?(?:https?:)?\/\//i.test(texto)) problemasCss.push(`${arquivo}: url() externa`);
    if (/url\(\s*['"]?data:/i.test(texto)) problemasCss.push(`${arquivo}: url(data:) bloqueada por img-src 'self'`);
  }
  verificar(problemasCss.length === 0, 'CSS do build sem @import/URL externa/data:',
    `CSS do build exigiria mudar a política: ${problemasCss.join('; ')}`);

  return true;
}

// ---------------------------------------------------------------------------------
// 3. Runtime real: build de produção servido com a CSP de bloqueio
// ---------------------------------------------------------------------------------

function encontrarChrome() {
  const indiceArgumento = process.argv.indexOf('--chrome');
  if (indiceArgumento >= 0 && process.argv[indiceArgumento + 1]) return process.argv[indiceArgumento + 1];
  if (process.env.CHROME_BIN) return process.env.CHROME_BIN;

  const candidatos = [
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
    '/opt/google/chrome/chrome',
  ];
  for (const nome of ['google-chrome', 'google-chrome-stable', 'chromium', 'chromium-browser']) {
    for (const diretorio of (process.env.PATH ?? '').split(':')) {
      if (diretorio) candidatos.push(join(diretorio, nome));
    }
  }
  return candidatos.find((caminho) => existsSync(caminho)) ?? null;
}

function executar(comando, argumentos, limiteMs) {
  return new Promise((resolver) => {
    const filho = spawn(comando, argumentos, { stdio: ['ignore', 'pipe', 'pipe'] });
    let saida = '';
    let erro = '';
    filho.stdout.setEncoding('utf8');
    filho.stderr.setEncoding('utf8');
    filho.stdout.on('data', (parte) => {
      saida += parte;
      if (saida.length > 64 * 1024 * 1024) filho.kill('SIGKILL');
    });
    filho.stderr.on('data', (parte) => {
      erro += parte;
      if (erro.length > 4 * 1024 * 1024) erro = erro.slice(0, 4 * 1024 * 1024);
    });
    const limite = setTimeout(() => filho.kill('SIGKILL'), limiteMs);
    filho.on('close', (codigo) => {
      clearTimeout(limite);
      resolver({ codigo, saida, erro });
    });
    filho.on('error', (causa) => {
      clearTimeout(limite);
      resolver({ codigo: -1, saida, erro: `${erro}\n${causa}` });
    });
  });
}

const TIPOS = new Map([
  ['.html', 'text/html; charset=utf-8'],
  ['.js', 'text/javascript; charset=utf-8'],
  ['.mjs', 'text/javascript; charset=utf-8'],
  ['.css', 'text/css; charset=utf-8'],
  ['.ico', 'image/x-icon'],
  ['.json', 'application/json; charset=utf-8'],
  ['.svg', 'image/svg+xml'],
  ['.png', 'image/png'],
  ['.jpg', 'image/jpeg'],
  ['.webp', 'image/webp'],
  ['.woff', 'font/woff'],
  ['.woff2', 'font/woff2'],
  ['.txt', 'text/plain; charset=utf-8'],
  ['.map', 'application/json; charset=utf-8'],
]);

/** Servidor do build de produção + API falsa (401), com a CSP do cenário. */
function criarServidorDoBuild(estado) {
  return createServer((pedido, resposta) => {
    const url = new URL(pedido.url ?? '/', 'http://127.0.0.1');
    if (url.pathname.startsWith('/api/')) {
      resposta.writeHead(401, {
        'Content-Type': 'application/problem+json; charset=utf-8',
        'Cache-Control': 'no-store',
      });
      resposta.end(JSON.stringify({
        type: 'about:blank', title: 'Não autenticado', status: 401,
        code: 'NAO_AUTENTICADO', message: 'Sessão expirada.',
      }));
      return;
    }

    let caminho;
    try {
      caminho = decodeURIComponent(url.pathname);
    } catch {
      resposta.writeHead(400).end();
      return;
    }
    if (caminho.includes('\0')) {
      resposta.writeHead(400).end();
      return;
    }

    // Rota do SPA (`/login`, `/financas`, ...) cai no index.html; arquivo com extensão é servido direto.
    let absoluto = null;
    if (caminho === '/' || caminho === '' || !extname(caminho)) {
      absoluto = join(DIST, 'index.html');
    } else {
      const candidato = resolve(DIST, `.${caminho}`);
      if ((candidato === DIST || candidato.startsWith(DIST + sep)) && existsSync(candidato)
        && statSync(candidato).isFile()) {
        absoluto = candidato;
      }
    }
    if (!absoluto || !existsSync(absoluto)) {
      resposta.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }).end('não encontrado');
      return;
    }

    const cabecalhos = {
      'Content-Type': TIPOS.get(extname(absoluto)) ?? 'application/octet-stream',
      'Cache-Control': 'no-store',
    };
    const csp = estado.csp;
    if (csp) cabecalhos[csp.header] = csp.politica;
    resposta.writeHead(200, cabecalhos);
    resposta.end(readFileSync(absoluto));
  });
}

async function subirServidor(estado) {
  const servidor = criarServidorDoBuild(estado);
  await new Promise((resolver, rejeitar) => {
    servidor.once('error', rejeitar);
    servidor.listen(0, '127.0.0.1', resolver);
  });
  const { port } = servidor.address();
  return { servidor, base: `http://127.0.0.1:${port}` };
}

function argumentosChrome(perfil, url) {
  return [
    '--headless=new',
    '--disable-gpu',
    '--disable-dev-shm-usage',
    '--no-first-run',
    '--no-default-browser-check',
    '--disable-extensions',
    '--disable-background-networking',
    '--disable-sync',
    '--metrics-recording-only',
    '--mute-audio',
    `--user-data-dir=${perfil}`,
    '--virtual-time-budget=15000',
    '--dump-dom',
    url,
  ];
}

/** Roda um cenário: Chrome headless carrega a SPA com o header CSP informado. */
async function rodarCenario(nome, csp, chrome, base) {
  const perfil = mkdtempSync(join(tmpdir(), 'organiza-csp-'));
  perfisTemporarios.add(perfil);
  try {
    const url = `${base}/login`;
    const resultado = await executar(chrome, argumentosChrome(perfil, url), 90_000);
    const dom = resultado.saida ?? '';
    const renderizou = dom.includes('id="email"') && dom.includes('Bem-vindo de volta');
    const temAppRoot = /<app-root[\s>]/i.test(dom);
    if (resultado.codigo !== 0) {
      falhar(`${nome}: Chrome terminou com código ${resultado.codigo} — ${(resultado.erro ?? '').trim().split('\n').slice(-3).join(' | ')}`);
    } else {
      verificar(temAppRoot, `${nome}: documento do SPA carregado`, `${nome}: DOM sem <app-root> (a página não carregou)`);
    }
    return { nome, renderizou, dom, codigo: resultado.codigo };
  } finally {
    perfisTemporarios.delete(perfil);
    rmSync(perfil, { recursive: true, force: true });
  }
}

async function verificarRuntime(politica) {
  secao('Runtime: build de produção sob a CSP de bloqueio (Chrome headless)');

  const chrome = encontrarChrome();
  if (!chrome) {
    falhar('Chrome não encontrado — use `--chrome <caminho>` ou `CHROME_BIN` (o projeto já exige Chrome no Karma)');
    return;
  }
  const versao = await executar(chrome, ['--version'], 20_000);
  ok(`Chrome: ${(versao.saida || versao.erro).trim().split('\n')[0]} (${chrome})`);

  const estado = { csp: null };
  const { servidor, base } = await subirServidor(estado);
  try {
    const semCsp = await rodarCenario('sem CSP (linha de base)', null, chrome, base);
    verificar(semCsp.renderizou,
      'sem CSP: o login renderiza (build de produção íntegro)',
      'sem CSP: o login NÃO renderiza — o build/servidor de teste está quebrado (não é a CSP)');

    estado.csp = { header: 'Content-Security-Policy', politica };
    const bloqueio = await rodarCenario('CSP de bloqueio (arquivo versionado)', estado.csp, chrome, base);
    verificar(bloqueio.renderizou,
      'CSP de bloqueio: o login renderiza com a política versionada servida como header',
      'CSP de bloqueio: o login NÃO renderiza — a política versionada quebra o Angular');

    estado.csp = { header: 'Content-Security-Policy-Report-Only', politica };
    const reportOnly = await rodarCenario('CSP report-only (ensaio)', estado.csp, chrome, base);
    verificar(reportOnly.renderizou,
      'report-only: o login renderiza (modo de ensaio não bloqueia)',
      'report-only: o login NÃO renderiza (não deveria bloquear)');

    estado.csp = { header: 'Content-Security-Policy', politica: "default-src 'none'" };
    const controle = await rodarCenario('controle negativo (default-src none)', estado.csp, chrome, base);
    verificar(!controle.renderizou,
      'controle negativo: `default-src none` bloqueia o login (o teste detectaria uma CSP quebrada)',
      'controle negativo: o login renderizou com `default-src none` — o header não está sendo aplicado e o teste não prova nada');
  } finally {
    await new Promise((resolver) => servidor.close(resolver));
  }
}

// ---------------------------------------------------------------------------------

async function principal() {
  console.log('Verificação da CSP da SPA e do access log sem query (F1-T13-web)');
  console.log(`Repositório: ${RAIZ}`);

  verificarExtratores();
  const politica = verificarTrechosVersionados();
  const buildOk = verificarBuildDeProducao();
  if (politica && buildOk) await verificarRuntime(politica);

  console.log(`\n${verificacoes} verificações, ${falhas} falha(s).`);
  if (falhas > 0) {
    console.error('CSP/log: FALHOU — corrija os itens acima antes de aplicar no Nginx.');
    process.exitCode = 1;
    return;
  }
  console.log('CSP/log: OK — trechos versionados coerentes, build de produção sem inline e SPA rodando sob a política de bloqueio.');
}

await principal();
