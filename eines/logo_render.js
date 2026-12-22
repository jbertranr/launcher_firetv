const {chromium}=require('playwright');
const V={
 a:{bg:'#ea5b2a',fg:'#ffffff',dot:'#1b2340'},
 b:{bg:'#f6f0e6',fg:'#1b2340',dot:'#ea5b2a'},
 c:{bg:'#14203f',fg:'#ffffff',dot:'#ff8a3d'}};
(async()=>{const b=await chromium.launch();
for(const [k,v] of Object.entries(V)){
 const p=await b.newPage({viewport:{width:960,height:540}});
 await p.setContent(`<html><body style="margin:0;width:960px;height:540px;background:${v.bg};display:flex;align-items:center;justify-content:center;font-family:Inter,'Segoe UI',Roboto,Arial,sans-serif">
 <div style="position:relative;font-size:250px;font-weight:800;letter-spacing:-12px;color:${v.fg};line-height:1;padding-bottom:20px">cu<span style="position:relative">ı<span style="position:absolute;left:50%;top:46px;width:56px;height:56px;margin-left:-28px;border-radius:50%;background:${v.dot}"></span></span>na</div>
 </body></html>`);
 await p.screenshot({path:`/tmp/logo2/banner_${k}.png`});
 const q=await b.newPage({viewport:{width:512,height:512}});
 await q.setContent(`<html><body style="margin:0;background:transparent"><div style="width:512px;height:512px;border-radius:112px;background:${v.bg};display:flex;align-items:center;justify-content:center;font-family:Inter,'Segoe UI',Roboto,Arial,sans-serif">
 <div style="font-size:380px;font-weight:800;color:${v.fg};line-height:1;position:relative;margin-top:-30px;margin-left:-70px">c<span style="position:absolute;right:-96px;bottom:52px;width:80px;height:80px;border-radius:50%;background:${v.dot}"></span></div></div></body></html>`);
 await q.screenshot({path:`/tmp/logo2/icona_${k}.png`,omitBackground:true});}
await b.close();})();
