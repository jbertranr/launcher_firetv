// Icona i bàner de «maite TV» (el mateix logotip de traç de l'aplicació). Ús: node eines/logo_maite.js
const {chromium}=require('playwright'), fs=require('fs'), path=require('path');
const svg=fs.readFileSync(process.argv[2]||'/tmp/maite.svg','utf8').replace('class="logo-tv"','style="color:#fff;width:100%;height:auto;display:block"');
const res=path.join(__dirname,'..','app','src','main','res');
const fons='linear-gradient(160deg,#16306a,#0b1e46)';
// La «m» sola per a la icona quadrada
const m='<svg viewBox="-4 -4 40 42" fill="none" stroke-linecap="round" stroke-linejoin="round" style="width:62%;display:block"><path d="M0,30 V10 M0,18 A8,8 0 0 1 16,18 V30 M16,18 A8,8 0 0 1 32,18 V30" stroke="#f2a93b" stroke-width="6"/></svg>';
(async()=>{const b=await chromium.launch();
 const p=await b.newPage({viewport:{width:480,height:270}});
 await p.setContent(`<body style="margin:0;width:480px;height:270px;background:${fons};display:flex;align-items:center;justify-content:center"><div style="width:330px">${svg}</div></body>`);
 for (const [d,w,h] of [['drawable-xxhdpi',480,270],['drawable-xhdpi',320,180],['drawable',320,180]]) {
   await p.setViewportSize({width:480,height:270}); const buf=await p.screenshot();
   fs.writeFileSync(`/tmp/ban_${d}.png`,buf);
 }
 const q=await b.newPage({viewport:{width:512,height:512}});
 await q.setContent(`<body style="margin:0;background:transparent"><div style="width:512px;height:512px;border-radius:112px;background:${fons};display:flex;flex-direction:column;align-items:center;justify-content:center;gap:24px">${m}<div style="font:800 96px/1 Inter,Arial,sans-serif;color:#fff;letter-spacing:4px">TV</div></div></body>`);
 fs.writeFileSync('/tmp/icona_512.png',await q.screenshot({omitBackground:true}));
 await b.close();})();
