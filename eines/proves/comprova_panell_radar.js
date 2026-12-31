// Comprovació automàtica: obre el panell Radar amb 40 ofertes d'exemple i busca problemes.
const { chromium } = require('playwright');
const carpeta = process.argv[2];
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 960, height: 540 } });
  const errors = [];
  p.on('pageerror', e => errors.push('Error de programa: ' + e.message));
  p.on('console', m => { if (m.type() === 'error') errors.push('Consola: ' + m.text()); });
  await p.addInitScript(() => {
    const avui = new Date();
    const dia = n => new Date(avui - n * 864e5).toISOString().slice(0, 10);
    const mods = ['Feines', 'ONG', 'Hackatons', 'Formació', 'Viatges'];
    window.PERS_PREVIA = { registrat: true, obert: true, radar: true };
    window.RADAR_PREVIA = { ok: true, items: Array.from({ length: 40 }, (_, i) => ({
      id: 'x' + i, codi: 'f' + (100 + i), modul: mods[i % 5], estat: 'PER REVISAR',
      titol: 'Oferta d\'exemple número ' + i + ' amb un títol prou llarg per ocupar dues línies a la llista',
      deteccio: dia(i % 9), limit: dia(-20), url: 'https://exemple.cat/' + i, resum: 'Resum curt.' })) };
  });
  await p.goto('file://' + carpeta + '/tv.html?proves=1');
  await p.waitForTimeout(2500);
  await p.evaluate(() => obrePanellRadar());
  await p.waitForTimeout(1500);
  const informe = await p.evaluate(() => {
    const r = [], vis = e => { const s = getComputedStyle(e), c = e.getBoundingClientRect(); return s.display !== 'none' && s.visibility !== 'hidden' && c.width > 0 && c.height > 0; };
    const nom = e => (e.id ? '#' + e.id : '') + (e.className && typeof e.className === 'string' ? '.' + e.className.trim().split(/\s+/).join('.') : '') || e.tagName;
    const arrel = document.getElementById('prad');
    // 1. Llistes amb coses a dins que no hi caben i no es poden moure
    arrel.querySelectorAll('*').forEach(e => {
      if (!vis(e)) return; const s = getComputedStyle(e);
      const tallat = /hidden|clip/.test(s.overflowY) && e.scrollHeight > e.clientHeight + 4;
      const clicables = [...e.children].filter(f => getComputedStyle(f).cursor === 'pointer' || f.tabIndex >= 0);
      if (tallat && clicables.length > 1) {
        const c = e.getBoundingClientRect();
        const fora = clicables.filter(f => f.getBoundingClientRect().top >= c.bottom - 1).length;
        if (fora) r.push(`LLISTA SENSE DESPLAÇAMENT: ${nom(e)} té ${fora} elements que no es veuen i no es pot moure amb la rodeta (overflow ${s.overflowY})`);
      }
    });
    // 2. Textos que se'n surten de la seva caixa sense punts suspensius
    arrel.querySelectorAll('h4,b,span,div,p,small').forEach(e => {
      if (!vis(e) || !e.childNodes.length || ![...e.childNodes].some(n => n.nodeType === 3 && n.textContent.trim())) return;
      const s = getComputedStyle(e);
      if (e.scrollWidth > e.clientWidth + 2 && s.textOverflow !== 'ellipsis' && s.overflowX !== 'visible')
        r.push(`TEXT TALLAT: ${nom(e)} «${e.textContent.trim().slice(0, 40)}»`);
    });
    // 3. Textos que en tapen d'altres
    const fulles = [...arrel.querySelectorAll('*')].filter(e => vis(e) && [...e.childNodes].some(n => n.nodeType === 3 && n.textContent.trim()));
    const area = e => { const g = document.createRange(); g.selectNodeContents(e); return g.getBoundingClientRect(); };
    for (let i = 0; i < fulles.length; i++) for (let j = i + 1; j < fulles.length; j++) {
      const a = fulles[i], c = fulles[j]; if (a.contains(c) || c.contains(a)) continue;
      const x = area(a), y = area(c);
      const w = Math.min(x.right, y.right) - Math.max(x.left, y.left), h = Math.min(x.bottom, y.bottom) - Math.max(x.top, y.top);
      if (w > 3 && h > 3) {
        // si un dels dos és amagat per un contenidor que el talla, no compta
        const visible = e => { let q = e.parentElement; const t = area(e); while (q && q !== document.body) { const s = getComputedStyle(q); if (/hidden|clip|auto|scroll/.test(s.overflowY)) { const k = q.getBoundingClientRect(); if (t.top >= k.bottom || t.bottom <= k.top) return false; } q = q.parentElement; } return true; };
        if (visible(a) && visible(c)) r.push(`TEXT DAMUNT D'UN ALTRE: «${a.textContent.trim().slice(0, 30)}» i «${c.textContent.trim().slice(0, 30)}»`);
      }
    }
    return r;
  });
  // 4. Rodeta del ratolí damunt la llista
  const ll = await p.$('#prad .rd-llista');
  let rodeta = 'no hi ha llista';
  if (ll) {
    const abans = await ll.evaluate(e => e.scrollTop); const c = await ll.boundingBox();
    await p.mouse.move(c.x + c.width / 2, c.y + c.height / 2); await p.mouse.wheel(0, 600); await p.waitForTimeout(800);
    const despres = await ll.evaluate(e => e.scrollTop);
    rodeta = despres > abans ? `la llista es mou (${abans} -> ${despres})` : 'LA RODETA NO MOU LA LLISTA';
  }
  // 5. Comandament: baixa 25 vegades i mira si la triada es veu
  await p.evaluate(() => columnaRadarPanell('l'));
  for (let i = 0; i < 25; i++) { await p.keyboard.press('ArrowDown'); await p.waitForTimeout(60); }
  await p.waitForTimeout(600);
  const fletxes = await p.evaluate(() => { const t = document.querySelector('#prad .rd-it.triat'), l = document.querySelector('#prad .rd-llista');
    if (!t) return 'cap oferta triada'; const a = t.getBoundingClientRect(), c = l.getBoundingClientRect();
    return (a.top >= c.top - 2 && a.bottom <= c.bottom + 2) ? 'la triada es veu' : 'LA TRIADA QUEDA FORA DE LA PANTALLA'; });
  await p.screenshot({ path: carpeta + '/panell.png' });
  console.log('--- ' + carpeta);
  [...errors, ...informe, 'Rodeta: ' + rodeta, 'Fletxes: ' + fletxes].forEach(x => console.log(' ' + x));
  await b.close();
})();
