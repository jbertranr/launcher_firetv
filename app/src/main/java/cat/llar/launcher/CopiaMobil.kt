package cat.llar.launcher

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Còpia de seguretat al mòbil: mentre la pantalla del codi és oberta, maite TV fa de petit
 * servidor només dins de la wifi de casa. El codi QR porta l'adreça de la tele amb una clau
 * que canvia cada vegada; sense la clau no es pot baixar ni enviar res. En tancar la pantalla
 * (o al cap de 15 minuts) el servidor s'atura.
 */
class CopiaMobil(private val copia: () -> String, private val rebuda: (String) -> Unit,
                 private val dirFotos: java.io.File? = null, private val fotoRebuda: (String) -> Unit = {}) {
    private var servidor: ServerSocket? = null
    /** Només a Proves: la pàgina del mòbil també deixa enviar les fotos del llibre. */
    @Volatile var ambFotos = false
    private var clau = ""
    @Volatile private var fins = 0L

    /** Engega el servidor i torna {"url", "qr"} en JSON, o "" si la tele no és a cap wifi. */
    fun engega(): String {
        atura()
        val ip = ipLocal() ?: return ""
        val bytes = ByteArray(9); SecureRandom().nextBytes(bytes)
        clau = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val s = try { ServerSocket(8765) } catch (e: Exception) { try { ServerSocket(0) } catch (e2: Exception) { return "" } }
        servidor = s
        fins = System.currentTimeMillis() + 15 * 60 * 1000
        Thread {
            while (!s.isClosed) {
                try {
                    val c = s.accept()
                    if (System.currentTimeMillis() > fins) { c.close(); atura(); break }
                    Thread { atén(c) }.start()
                } catch (e: Exception) { break }
            }
        }.start()
        val url = "http://$ip:${s.localPort}/$clau"
        return JSONObject().put("url", url).put("qr", qr(url)).toString()
    }

    fun atura() {
        try { servidor?.close() } catch (e: Exception) { }
        servidor = null
    }

    private fun atén(c: Socket) {
        try {
            c.soTimeout = 15000
            val ent = c.getInputStream().buffered()
            val linia = llegeixLinia(ent) ?: return
            var llarg = 0
            while (true) {
                val h = llegeixLinia(ent) ?: break
                if (h.isEmpty()) break
                if (h.lowercase(Locale.ROOT).startsWith("content-length:")) llarg = h.substringAfter(":").trim().toIntOrNull() ?: 0
            }
            val parts = linia.split(" ")
            val metode = parts.getOrElse(0) { "" }
            val cami = parts.getOrElse(1) { "" }
            when {
                metode == "GET" && cami == "/$clau" -> respon(c, 200, "text/html; charset=utf-8", (if (ambFotos) PAGINA else PAGINA.replace(Regex("<div class=\"c\" id=\"fotos\">.*?</div></div>", RegexOption.DOT_MATCHES_ALL), "")).toByteArray())
                metode == "GET" && cami == "/$clau/copia.json" -> {
                    val nom = "maite-tv-copia-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".json"
                    respon(c, 200, "application/json; charset=utf-8", copia().toByteArray(), "Content-Disposition: attachment; filename=\"$nom\"\r\n")
                }
                metode == "POST" && cami == "/$clau/recupera" && llarg in 1..2_000_000 -> {
                    val cos = ByteArray(llarg); var llegit = 0
                    while (llegit < llarg) { val n = ent.read(cos, llegit, llarg - llegit); if (n < 0) break; llegit += n }
                    val text = String(cos, 0, llegit, Charsets.UTF_8)
                    val ok = try { JSONObject(text); true } catch (e: Exception) { false }
                    if (ok) rebuda(text)
                    respon(c, if (ok) 200 else 400, "application/json", (if (ok) "{\"ok\":true}" else "{\"ok\":false}").toByteArray())
                }
                // Fotos del llibre (només es guarden a la tele, mai es publiquen): el nom del fitxer diu de quina recepta és
                metode == "POST" && cami.startsWith("/$clau/foto?nom=") && llarg in 1..12_000_000 && dirFotos != null && ambFotos -> {
                    val nom = java.net.URLDecoder.decode(cami.substringAfter("nom="), "UTF-8").substringAfterLast('/')
                        .lowercase(Locale.ROOT).substringBeforeLast('.').replace(Regex("[^a-z0-9-]"), "-").trim('-').take(60)
                    val cos = ByteArray(llarg); var llegit = 0
                    while (llegit < llarg) { val n = ent.read(cos, llegit, llarg - llegit); if (n < 0) break; llegit += n }
                    val esImatge = llegit == llarg && llarg > 3 && ((cos[0] == 0xFF.toByte() && cos[1] == 0xD8.toByte()) || (cos[0] == 0x89.toByte() && cos[1] == 'P'.code.toByte()))
                    val ok = nom.isNotEmpty() && esImatge
                    if (ok) {
                        dirFotos.mkdirs()
                        java.io.File(dirFotos, "$nom.jpg").writeBytes(cos)
                        fotoRebuda(nom)
                    }
                    respon(c, if (ok) 200 else 400, "application/json", (if (ok) "{\"ok\":true}" else "{\"ok\":false}").toByteArray())
                }
                else -> respon(c, 404, "text/plain; charset=utf-8", "No hi ha res aquí.".toByteArray())
            }
        } catch (e: Exception) {
        } finally { try { c.close() } catch (e: Exception) { } }
    }

    private fun llegeixLinia(e: java.io.InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val x = e.read()
            if (x < 0) return if (b.isEmpty()) null else b.toString()
            if (x == '\n'.code) return b.toString().trimEnd('\r')
            b.append(x.toChar())
            if (b.length > 8000) return null
        }
    }

    private fun respon(c: Socket, codi: Int, tipus: String, cos: ByteArray, extra: String = "") {
        val cap = "HTTP/1.1 $codi OK\r\nContent-Type: $tipus\r\nContent-Length: ${cos.size}\r\nCache-Control: no-store\r\n${extra}Connection: close\r\n\r\n"
        val o = c.getOutputStream(); o.write(cap.toByteArray()); o.write(cos); o.flush()
    }

    private fun ipLocal(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        } catch (e: Exception) { null }
    }

    private fun qr(text: String): String {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 360, 360, mapOf(EncodeHintType.MARGIN to 1))
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        private val PAGINA = """<!DOCTYPE html><html lang="ca"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Còpia de maite TV</title><style>
body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#0f1a33;color:#fff;padding:28px 22px;line-height:1.45}
h1{font-size:26px;margin:0 0 6px}h1 b{color:#ea5b2a}p{color:#c7cfdd;margin:0 0 18px}
.c{background:#1b2a4d;border-radius:16px;padding:20px;margin-bottom:18px}
h2{font-size:19px;margin:0 0 8px}a.b,button{display:block;width:100%;box-sizing:border-box;text-align:center;border:0;border-radius:12px;padding:15px;font-size:17px;font-weight:600;color:#fff;background:#ea5b2a;text-decoration:none;margin-top:12px}
button{background:#4f6bd8}input{width:100%;color:#c7cfdd;margin-top:6px}#m{margin-top:12px;font-weight:600}
</style></head><body><h1><b>m</b>aite TV</h1><p>Còpia de les teves coses: receptes amb cor, webs, canals i el que has mirat.</p>
<div class="c"><h2>Guarda la còpia al mòbil</h2><p>Es baixa un fitxer que pots guardar on vulguis.</p><a class="b" href="copia.json" id="baixa">Baixa la còpia</a><button id="sh" style="display:none">Envia-la per correu</button><p id="ajc">Per enviar-te-la per correu: obre el fitxer baixat a l'aplicació Fitxers (o Descàrregues), prem Comparteix i tria el correu.</p></div>
<div class="c"><h2>Recupera una còpia a la tele</h2><p>Tria el fitxer que havies guardat. El que hi ha ara a la tele se substituirà per la còpia.</p>
<input type="file" id="f" accept=".json,application/json"><button id="r">Recupera-la a la tele</button><div id="m"></div></div>
<div class="c" id="fotos"><h2>Fotos del llibre de batuts i de la Ninja</h2><p>Tria les fotos de les pàgines (els fitxers amb el nom de cada recepta) o les de les instruccions de la Ninja (ninja-ordre.jpg i ninja-guia.jpg). Només es guarden dins la tele: no es pugen enlloc.</p>
<input type="file" id="ff" accept="image/jpeg,image/png" multiple><button id="fe">Envia les fotos a la tele</button><div id="mf"></div></div>
<script>
var k=location.pathname.split('/')[1];
if(document.getElementById('fe'))document.getElementById('fe').onclick=function(){var fs=document.getElementById('ff').files,m=document.getElementById('mf'),i=0,ok=0;
if(!fs.length){m.textContent='Primer tria les fotos.';return;}
(function seg(){if(i>=fs.length){m.textContent=ok+' de '+fs.length+' fotos a la tele.';return;}var f=fs[i++];m.textContent='Enviant '+i+' de '+fs.length+'...';
fetch('/'+k+'/foto?nom='+encodeURIComponent(f.name),{method:'POST',body:f}).then(function(r){if(r.ok)ok++;seg();}).catch(function(){m.textContent='No arribo a la tele. Torna a escanejar el codi.';});})();};document.getElementById('baixa').href='/'+k+'/copia.json';
(function(){var b=document.getElementById('sh');try{var f0=new File(['{}'],'c.json',{type:'application/json'});
if(navigator.share&&navigator.canShare&&navigator.canShare({files:[f0]})){b.style.display='';document.getElementById('ajc').style.display='none';
b.onclick=function(){fetch('/'+k+'/copia.json').then(function(r){return r.blob();}).then(function(bl){var f=new File([bl],'maite-tv-copia.json',{type:'application/json'});
return navigator.share({files:[f],title:'Còpia de maite TV'});}).catch(function(){});};}}catch(e){}})();
document.getElementById('r').onclick=function(){var f=document.getElementById('f').files[0],m=document.getElementById('m');
if(!f){m.textContent='Primer tria el fitxer de la còpia.';return;}
f.text().then(function(t){try{JSON.parse(t);}catch(e){m.textContent='Aquest fitxer no és una còpia de maite TV.';return;}
m.textContent='Enviant...';fetch('/'+k+'/recupera',{method:'POST',headers:{'Content-Type':'application/json'},body:t})
.then(function(r){m.textContent=r.ok?'Fet. Mira la tele.':'La tele no ha acceptat el fitxer.';}).catch(function(){m.textContent='No arribo a la tele. Torna a escanejar el codi.';});});};
</script></body></html>"""
    }
}
