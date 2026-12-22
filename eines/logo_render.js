const {chromium}=require('playwright');const fs=require('fs');
(async()=>{const b=await chromium.launch();const svg=fs.readFileSync('/tmp/logo/logo.svg','utf8');
const p=await b.newPage({viewport:{width:512,height:512}});
await p.setContent('<html><body style="margin:0;background:transparent">'+svg.replace('<svg ','<svg width="512" height="512" ')+'</body></html>');
await p.screenshot({path:'/tmp/logo/logo512.png',omitBackground:true});
const q=await b.newPage({viewport:{width:640,height:360}});
await q.setContent(`<html><body style="margin:0;width:640px;height:360px;background:linear-gradient(135deg,#16244a,#070d22);display:flex;align-items:center;gap:34px;padding-left:46px;box-sizing:border-box;font-family:Inter,'Segoe UI',Roboto,Arial,sans-serif">
${svg.replace('<svg ','<svg width="230" height="230" ')}
<div style="color:#fff"><div style="font-size:104px;font-weight:700;letter-spacing:-2px;line-height:1">Cuina</div><div style="font-size:30px;color:#ffb347;margin-top:10px;font-weight:500">Receptes i més</div></div></body></html>`);
await q.screenshot({path:'/tmp/logo/banner640.png'});await b.close();})();
