// Revisió automàtica de maite TV (pas 1 de la proposta del 31/12/2026).
// Obre la vista prèvia en un navegador sense pantalla, a la mida de la tele, i per a cada botó de l'inici
// (a la principal i a Proves, amb diverses persones) mira, com ho faria una persona:
//   - errors de programa
//   - llistes amb coses que no es veuen i que no es poden moure (ni amb la rodeta)
//   - si la rodeta del ratolí mou les llistes que en tenen de més
//   - si, baixant amb les fletxes, la part triada queda a la vista
//   - textos que en tapen d'altres, textos tallats i imatges trencades (només avís)
//   - si amb Enrere es torna a l'inici
// i desa una captura de cada pantalla. Els ERRORS aturen la publicació; els AVISOS només s'apunten.
//
// Ús: python3 eines/vista_previa.py CARPETA && node eines/comprova/comprova.js CARPETA [SORTIDA]
const { chromium } = require('playwright');
const http = require('http'), fs = require('fs'), path = require('path');

const carpeta = path.resolve(process.argv[2] || 'sortida-previa');
const sortida = path.resolve(process.argv[3] || 'comprova-resultat');
fs.mkdirSync(sortida, { recursive: true });

// Servidor petit perquè la pàgina es comporti com a la web (no com un fitxer)
const TIPUS = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.json': 'application/json', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.css': 'text/css' };
const servidor = http.createServer((q, r) => {
  const f = path.join(carpeta, decodeURIComponent(q.url.split('?')[0]));
  if (!f.startsWith(carpeta) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { r.writeHead(404); r.end(); return; }
  r.writeHead(200, { 'Content-Type': TIPUS[path.extname(f)] || 'application/octet-stream' }); fs.createReadStream(f).pipe(r);
});

// Dades d'exemple: Radar amb 40 ofertes, perquè les llistes tinguin més coses de les que hi caben
function dadesExemple() {
  const avui = new Date(), dia = n => new Date(avui - n * 864e5).toISOString().slice(0, 10);
  const mods = ['Feines', 'ONG', 'Hackatons', 'Formació', 'Viatges', 'Cotxes'];
  window.PERS_PREVIA = { registrat: true, obert: true, radar: true };
  window.RADAR_PREVIA = { ok: true, items: Array.from({ length: 40 }, (_, i) => ({
    id: 'x' + i, codi: 'f' + (100 + i), modul: mods[i % mods.length], estat: i % 7 === 0 ? 'INTERESSA' : 'PER REVISAR',
    titol: 'Oferta d\'exemple número ' + i + ' amb un títol prou llarg per ocupar dues línies a la llista',
    deteccio: dia(i % 9), limit: dia(-20), url: 'https://exemple.cat/' + i,
    resum: 'Resum d\'exemple amb prou text per omplir unes quantes línies de la fitxa. '.repeat(6),
    camps: [['Lloc', 'Barcelona'], ['Sou', '30.000 €'], ['Jornada', 'Completa'], ['Idiomes', 'Català, anglès']] })) };
}

// Tot el que es mira dins la pàgina, sobre el que es veu de debò (el que queda a sobre de tot)
function revisaPantalla() {
  const err = [], avis = [];
  const W = innerWidth, H = innerHeight;
  const vis = e => { const s = getComputedStyle(e), c = e.getBoundingClientRect(); return s.display !== 'none' && s.visibility !== 'hidden' && +s.opacity > 0.05 && c.width > 2 && c.height > 2 && c.bottom > 0 && c.right > 0 && c.top < H && c.left < W; };
  const nom = e => { let n = e.tagName.toLowerCase(); if (e.id) n += '#' + e.id; if (typeof e.className === 'string' && e.className.trim()) n += '.' + e.className.trim().split(/\s+/).slice(0, 3).join('.'); return n; };
  const text = e => (e.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 45);
  // Un element es veu si, al seu mig (o a prop), el que hi ha a sobre de tot és ell o un dels seus fills
  const aSobre = (e, r) => { r = r || e.getBoundingClientRect(); const rw = r.right - r.left, rh = r.bottom - r.top; const x = Math.min(W - 1, Math.max(0, r.left + rw / 2)), y = Math.min(H - 1, Math.max(0, r.top + Math.min(rh / 2, 12))); const t = document.elementFromPoint(x, y); return !!t && (t === e || e.contains(t)); };
  const clicable = f => f.tabIndex >= 0 || getComputedStyle(f).cursor === 'pointer' || f.matches('button,a[href],[data-clau],[data-i]');

  const tots = [...document.body.querySelectorAll('*')].filter(vis);
  // 1. Llistes que no es poden moure
  tots.forEach(e => {
    const s = getComputedStyle(e); if (!aSobre(e)) return;
    const c = e.getBoundingClientRect();
    if (/hidden|clip/.test(s.overflowY) && e.scrollHeight > e.clientHeight + 8 && !s.webkitLineClamp || /hidden|clip/.test(s.overflowY) && e.scrollHeight > e.clientHeight + 8 && s.webkitLineClamp === 'none') {
      const fills = [...e.children].filter(f => getComputedStyle(f).display !== 'none' && clicable(f));
      const amagats = fills.filter(f => f.getBoundingClientRect().top >= c.bottom - 2).length;
      if (fills.length > 1 && amagats) err.push(`Llista que no es mou: «${nom(e)}» té ${amagats} elements a sota que no es veuen i no es pot moure amb la rodeta`);
    }
    if (/hidden|clip/.test(s.overflowX) && e.scrollWidth > e.clientWidth + 8) {
      const fills = [...e.children].filter(f => getComputedStyle(f).display !== 'none' && clicable(f));
      const amagats = fills.filter(f => f.getBoundingClientRect().left >= c.right - 2).length;
      if (fills.length > 1 && amagats) avis.push(`Fila que no es mou amb el ratolí: «${nom(e)}» té ${amagats} elements a la dreta que no es veuen`);
    }
  });
  // 2. Textos tallats sense punts suspensius, i textos que en tapen d'altres
  const fulles = tots.filter(e => [...e.childNodes].some(n => n.nodeType === 3 && n.textContent.trim().length > 1));
  const caixes = [];
  fulles.forEach(e => {
    const s = getComputedStyle(e);
    const g = document.createRange(); g.selectNodeContents(e);
    let r = g.getBoundingClientRect(); const b = e.getBoundingClientRect();
    // el que queda dins de la caixa (els títols retallats a dues línies no compten sencers)
    if (/hidden|clip/.test(s.overflow)) r = { left: Math.max(r.left, b.left), right: Math.min(r.right, b.right), top: Math.max(r.top, b.top), bottom: Math.min(r.bottom, b.bottom) };
    if (r.right - r.left < 3 || r.bottom - r.top < 3) return;
    if (!aSobre(e, r)) return;
    if (/hidden|clip/.test(s.overflowX) && e.scrollWidth > e.clientWidth + 3 && s.textOverflow !== 'ellipsis' && s.webkitLineClamp === 'none')
      avis.push(`Text tallat: «${text(e)}» (${nom(e)})`);
    if (r.right > W + 2 || r.left < -2) avis.push(`Text que surt de la pantalla: «${text(e)}»`);
    caixes.push({ e, r });
  });
  for (let i = 0; i < caixes.length; i++) for (let j = i + 1; j < caixes.length; j++) {
    const a = caixes[i], c = caixes[j]; if (a.e.contains(c.e) || c.e.contains(a.e)) continue;
    const w = Math.min(a.r.right, c.r.right) - Math.max(a.r.left, c.r.left), h = Math.min(a.r.bottom, c.r.bottom) - Math.max(a.r.top, c.r.top);
    const petit = Math.min(a.r.bottom - a.r.top, c.r.bottom - c.r.top);
    if (w > 4 && h > Math.max(4, petit * 0.35)) avis.push(`Text damunt d'un altre: «${text(a.e)}» i «${text(c.e)}»`);
  }
  // 3. Imatges trencades (pot ser la xarxa: només avís)
  tots.filter(e => e.tagName === 'IMG' && e.complete && e.naturalWidth === 0 && aSobre(e)).slice(0, 3).forEach(e => avis.push(`Imatge que no carrega: ${(e.src || '').slice(0, 80)}`));
  // 4. Llistes que sí es poden moure (per provar la rodeta des de fora)
  const mobils = tots.filter(e => /auto|scroll/.test(getComputedStyle(e).overflowY) && e.scrollHeight > e.clientHeight + 8 && aSobre(e))
    .map(e => { const c = e.getBoundingClientRect(); return { nom: nom(e), x: c.left + c.width / 2, y: c.top + Math.min(c.height / 2, 40) }; });
  return { err: [...new Set(err)], avis: [...new Set(avis)].slice(0, 12), mobils: mobils.slice(0, 4) };
}

// On és la part triada (focus o «triat») i si es veu
function triada() {
  const H = innerHeight, W = innerWidth;
  const cands = [...document.querySelectorAll('.focus, .triat, :focus')].filter(e => { const c = e.getBoundingClientRect(); return c.width > 2 && c.height > 2 && getComputedStyle(e).visibility !== 'hidden'; });
  if (!cands.length) return null;
  // la més petita i de més a sobre: normalment és la que es mou
  const aSobre = e => { const c = e.getBoundingClientRect(); const x = Math.min(W - 1, Math.max(0, c.left + c.width / 2)), y = Math.min(H - 1, Math.max(0, c.top + c.height / 2)); const t = document.elementFromPoint(x, y); return !!t && (t === e || e.contains(t) || t.contains(e)); };
  const sob = cands.filter(aSobre); const e = (sob.length ? sob : cands)[(sob.length ? sob : cands).length - 1];
  const c = e.getBoundingClientRect();
  let dins = c.top >= -2 && c.bottom <= H + 2 && c.left >= -2 && c.right <= W + 2;
  // dins d'una llista que es mou, ha de quedar dins la llista
  let p = e.parentElement; while (p && p !== document.body) { const s = getComputedStyle(p); if (/auto|scroll|hidden/.test(s.overflowY) && p.scrollHeight > p.clientHeight + 8) { const k = p.getBoundingClientRect(); if (c.bottom > k.bottom + 4 || c.top < k.top - 4) dins = false; break; } p = p.parentElement; }
  return { dins, tapada: sob.length === 0, text: (e.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 40) };
}

async function prova(navegador, base, modeProves, sessio) {
  const res = [];
  const ctx = await navegador.newContext({ viewport: { width: 960, height: 540 } });
  await ctx.addInitScript(dadesExemple);
  // El temps sempre igual (i llarg: «Mig ennuvolat»), perquè la revisió doni el mateix amb xarxa o sense
  await ctx.route(/api\.open-meteo\.com/, r => r.fulfill({ contentType: 'application/json', body: JSON.stringify({
    current: { temperature_2m: 10.4, weather_code: 2, is_day: 1 }, daily: { temperature_2m_max: [13.2], temperature_2m_min: [4.8] } }) }));
  await ctx.addInitScript(s => { try { sessionStorage.setItem('sessio', s); } catch (e) {} }, sessio);
  const pg = await ctx.newPage();
  let errorsPagina = [];
  pg.on('pageerror', e => errorsPagina.push(String(e.message).slice(0, 200)));
  const url = base + '/tv.html?prova=1' + (modeProves ? '&proves=1' : '');
  const etiqueta = (modeProves ? 'Proves' : 'Principal') + ' · ' + sessio;
  // No s'espera que acabin de baixar les fotos i els vídeos de fora: només que la pàgina hi sigui
  const obre = () => pg.goto(url, { waitUntil: 'domcontentloaded', timeout: 20000 }).catch(() => {});
  pg.setDefaultTimeout(15000);
  await obre(); await pg.waitForTimeout(2500);
  const botons = await pg.evaluate(() => window.PROVA_MAITE ? window.PROVA_MAITE.botons() : null);
  if (!botons) { res.push({ pantalla: etiqueta, err: ['La revisió no troba maite TV (falta PROVA_MAITE)'], avis: [] }); await ctx.close(); return res; }
  const ini = revisaPantalla.toString();
  const revisa = async (nomP, fitxer) => {
    const r = await pg.evaluate(`(${ini})()`);
    for (const m of r.mobils) {   // rodeta
      const abans = await pg.evaluate(p => { const e = document.elementFromPoint(p.x, p.y); let q = e; while (q && !(q.scrollHeight > q.clientHeight + 8 && /auto|scroll/.test(getComputedStyle(q).overflowY))) q = q.parentElement; return q ? q.scrollTop : null; }, m);
      if (abans === null) continue;
      await pg.mouse.move(m.x, m.y); await pg.mouse.wheel(0, 400); await pg.waitForTimeout(700);
      const despres = await pg.evaluate(p => { const e = document.elementFromPoint(p.x, p.y); let q = e; while (q && !(q.scrollHeight > q.clientHeight + 8 && /auto|scroll/.test(getComputedStyle(q).overflowY))) q = q.parentElement; return q ? q.scrollTop : null; }, m);
      if (despres === abans) r.err.push(`La rodeta no mou «${m.nom}»`);
    }
    await pg.screenshot({ path: path.join(sortida, fitxer + '.png') });
    const e = errorsPagina.splice(0); e.forEach(x => r.err.push('Error de programa: ' + x));
    res.push({ pantalla: nomP, err: r.err, avis: r.avis, captura: fitxer + '.png' });
  };
  await revisa(etiqueta + ' · inici', (modeProves ? 'proves' : 'principal') + '-' + sessio + '-00-inici');
  for (const b of botons) {
    if (b.tipus === 'app' || b.tipus === 'proves') continue;   // obre una aplicació de fora, o només canvia de mode
    await obre(); await pg.waitForTimeout(2000); errorsPagina = [];
    const nomP = etiqueta + ' · ' + (b.nom || b.id);
    const fitxer = (modeProves ? 'proves' : 'principal') + '-' + sessio + '-' + String(b.i + 1).padStart(2, '0') + '-' + String(b.id).replace(/[^a-z0-9]+/gi, '-');
    await pg.evaluate(i => window.PROVA_MAITE.obre(i), b.i); await pg.waitForTimeout(1800);
    await revisa(nomP, fitxer);
    // fletxes: baixa 12 vegades i mira que la triada es vegi sempre
    const fl = res[res.length - 1];
    for (const [tecla, cops] of [['ArrowDown', 12], ['ArrowRight', 4]]) {
      let fora = 0;
      for (let k = 0; k < cops; k++) { await pg.keyboard.press(tecla); await pg.waitForTimeout(120); const t = await pg.evaluate(`(${triada.toString()})()`); if (t && (!t.dins || t.tapada)) fora++; }
      if (fora) fl.err.push(`Amb ${tecla === 'ArrowDown' ? 'avall' : 'dreta'}, la part triada queda fora de la vista o tapada ${fora} de ${cops} vegades`);
    }
    await pg.waitForTimeout(500);
    await pg.screenshot({ path: path.join(sortida, fitxer + '-fletxes.png') });
    errorsPagina.splice(0).forEach(x => fl.err.push('Error de programa (amb les fletxes): ' + x));
    // Enrere fins a l'inici (com a molt 5 vegades)
    let inici = false;
    for (let k = 0; k < 5 && !inici; k++) {
      await pg.keyboard.press('Escape'); await pg.waitForTimeout(500);
      inici = await pg.evaluate(() => { const r = [...document.querySelectorAll('.raj')].filter(e => { const c = e.getBoundingClientRect(); return c.width > 20 && c.top < innerHeight && c.bottom > 0; }); return r.some(e => { const c = e.getBoundingClientRect(); const t = document.elementFromPoint(c.left + c.width / 2, c.top + c.height / 2); return t && (t === e || e.contains(t)); }); });
    }
    if (!inici && b.tipus !== 'web') fl.avis.push('Amb Enrere (5 vegades) no es torna a l\'inici');
  }
  await ctx.close();
  return res;
}

(async () => {
  await new Promise(r => servidor.listen(0, '127.0.0.1', r));
  const base = 'http://127.0.0.1:' + servidor.address().port;
  const navegador = await chromium.launch();
  // COMPROVA_NOMES=proves:jordi limita la revisió a una combinació (per provar-la de pressa)
  let combis = [[false, 'maite'], [true, 'maite'], [true, 'jordi']];
  if (process.env.COMPROVA_NOMES) combis = combis.filter(([p, s]) => (p ? 'proves' : 'principal') + ':' + s === process.env.COMPROVA_NOMES);
  const tot = [].concat(...await Promise.all(combis.map(([proves, sessio]) => prova(navegador, base, proves, sessio))));
  await navegador.close(); servidor.close();
  const nErr = tot.reduce((n, r) => n + r.err.length, 0), nAv = tot.reduce((n, r) => n + r.avis.length, 0);
  let md = `# Revisió automàtica de maite TV\n\n${tot.length} pantalles revisades: **${nErr} errors** i ${nAv} avisos.\n\n`;
  tot.filter(r => r.err.length || r.avis.length).forEach(r => {
    md += `## ${r.pantalla}\n\n` + r.err.map(x => `- ERROR: ${x}`).join('\n') + (r.err.length ? '\n' : '') + r.avis.map(x => `- Avís: ${x}`).join('\n') + (r.captura ? `\n- Captura: ${r.captura}` : '') + '\n\n';
  });
  if (!nErr && !nAv) md += 'Tot correcte.\n';
  fs.writeFileSync(path.join(sortida, 'informe.md'), md);
  fs.writeFileSync(path.join(sortida, 'informe.json'), JSON.stringify(tot, null, 1));
  console.log(md);
  process.exit(nErr ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });
