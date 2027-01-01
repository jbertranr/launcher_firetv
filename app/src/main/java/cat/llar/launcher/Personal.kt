package cat.llar.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Espai personal de cada sessió (Proves): «Les coses de Jordi».
 *
 * Es registra el mòbil un sol cop: la tele ensenya un codi QR, el mòbil obre una pàgina servida per la tele
 * (només dins la wifi de casa) i hi desa una clau secreta pròpia. La tele només en guarda el resum (SHA-256):
 * el primer mòbil que es registra en una sessió n'és el propietari. Un cop registrat, l'espai queda obert per
 * sempre, fins que algú prem «Bloqueja»; aleshores només el torna a obrir aquell mòbil, o el codi de reserva
 * de quatre xifres que es tria en registrar-lo (i que serveix per canviar de mòbil).
 *
 * L'enllaç privat del Radar (amb la clau) arriba des del mòbil i es desa només a la tele. Mai va al repositori
 * ni a les còpies de seguretat.
 */
class Personal(context: Context, private val avis: (String, String) -> Unit) {
    private val prefs = context.getSharedPreferences("personal", Context.MODE_PRIVATE)
    private var servidor: ServerSocket? = null
    @Volatile private var nonce = ""
    @Volatile private var sessio = ""
    @Volatile private var nom = ""
    @Volatile private var fins = 0L
    @Volatile private var errades = 0

    private fun k(s: String, c: String) = "$s.$c"
    fun registrat(s: String) = prefs.getString(k(s, "mobil"), null) != null
    fun obert(s: String) = registrat(s) && prefs.getBoolean(k(s, "obert"), false)
    fun teRadar(s: String) = prefs.getString(k(s, "radar"), null) != null
    /** Els enllaços del Radar de totes les persones (l'informe de la tele va pel primer que hi hagi). */
    fun enllacosRadar(): List<String> = prefs.all.filter { it.key.endsWith(".radar") }.values.mapNotNull { it as? String }

    fun estat(s: String): String = JSONObject().put("registrat", registrat(s)).put("obert", obert(s)).put("radar", teRadar(s)).toString()

    fun bloqueja(s: String) { prefs.edit().putBoolean(k(s, "obert"), false).apply() }

    /** Treu l'enllaç del Radar d'aquesta sessió (el mòbil n'hi pot tornar a posar un). */
    fun treuRadar(s: String) { prefs.edit().remove(k(s, "radar")).apply() }

    /** Engega la pàgina del mòbil per a la sessió s. Torna {"url", "qr"} o "" si la tele no és a cap wifi. */
    fun engega(s: String, n: String): String {
        atura()
        val ip = ipLocal() ?: return ""
        sessio = s; nom = n; errades = 0
        val b = ByteArray(9); SecureRandom().nextBytes(b)
        nonce = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        // Port fix: el mòbil desa la seva clau per a aquesta adreça, i ha de ser la mateixa la propera vegada
        val sv = try { ServerSocket(8766) } catch (e: Exception) { try { ServerSocket(0) } catch (e2: Exception) { return "" } }
        servidor = sv
        fins = System.currentTimeMillis() + 15 * 60 * 1000
        Thread {
            while (!sv.isClosed) {
                try {
                    val c = sv.accept()
                    if (System.currentTimeMillis() > fins) { c.close(); atura(); break }
                    Thread { atén(c) }.start()
                } catch (e: Exception) { break }
            }
        }.start()
        val url = "http://$ip:${sv.localPort}/$nonce"
        return JSONObject().put("url", url).put("qr", qr(url, 360)).toString()
    }

    fun atura() {
        try { servidor?.close() } catch (e: Exception) { }
        servidor = null
    }

    /** Baixa les ofertes del Radar d'aquesta sessió (només si l'espai és obert). Torna el text, o null. */
    fun radar(s: String, nou: Boolean): String? {
        if (!obert(s)) return null
        val enllac = prefs.getString(k(s, "radar"), null) ?: return null
        return baixa(enllac + (if (nou) "&nou=1" else "") + "&t=" + System.currentTimeMillis() / 60000)
    }

    /** «M'interessa» (o desfer-ho) d'una oferta: ho desa al Radar. Torna la resposta del Radar, o null. */
    fun marca(s: String, modul: String, codi: String, pers: String, id: String, decisio: String): String? {
        if (!obert(s)) return null
        val enllac = prefs.getString(k(s, "radar"), null) ?: return null
        val e = { x: String -> java.net.URLEncoder.encode(x, "UTF-8") }
        return baixa(enllac + "&accio=marca&modul=" + e(modul) + "&codi=" + e(codi) + "&pers=" + e(pers) + "&id=" + e(id) + "&decisio=" + e(decisio))
    }

    private fun baixa(adreca: String): String? {
        return try {
            var u = URL(adreca)
            var text: String? = null
            for (salt in 0..4) { // script.google.com redirigeix a script.googleusercontent.com
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 60000; c.instanceFollowRedirects = false
                val codi = c.responseCode
                if (codi in 300..399) { val l = c.getHeaderField("Location") ?: break; u = URL(u, l); c.disconnect(); continue }
                text = if (codi == 200) c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else null
                c.disconnect(); break
            }
            text
        } catch (e: Exception) { null }
    }

    private fun sha(t: String): String = MessageDigest.getInstance("SHA-256").digest(t.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** El mòbil diu qui és. Torna {"ok", "msg"}. */
    private fun entra(cos: String): JSONObject {
        val r = JSONObject()
        val o = try { JSONObject(cos) } catch (e: Exception) { return r.put("ok", false).put("msg", "No t'he entès.") }
        val s = sessio
        val mobil = o.optString("mobil")
        val reserva = o.optString("reserva").trim()
        val radar = o.optString("radar").trim()
        if (!Regex("^[0-9a-f]{64}$").matches(mobil)) return r.put("ok", false).put("msg", "Aquest navegador no ha pogut crear la clau.")
        if (radar.isNotEmpty() && !Regex("^https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec\\?api=tele&clau=[A-Za-z0-9]{20,}$").matches(radar))
            return r.put("ok", false).put("msg", "Aquest enllaç no és el del Radar. Copia'l de nou al Panell de control > Sistema > maite TV.")
        val ed = prefs.edit()
        val propietari = prefs.getString(k(s, "mobil"), null)
        var missatge: String
        when {
            propietari == null -> {
                if (!Regex("^[0-9]{4}$").matches(reserva)) return r.put("ok", false).put("msg", "Tria un codi de reserva de quatre xifres.")
                ed.putString(k(s, "mobil"), sha(mobil)).putString(k(s, "reserva"), sha("$s:$reserva"))
                missatge = "Fet. Aquest mòbil ja és el de $nom."
            }
            sha(mobil) == propietari -> missatge = "Hola, $nom. Ja és obert a la tele."
            reserva.isNotEmpty() -> {
                if (errades >= 5) return r.put("ok", false).put("msg", "Massa intents. Torna a obrir el codi a la tele.")
                if (sha("$s:$reserva") != prefs.getString(k(s, "reserva"), null)) {
                    errades++
                    return r.put("ok", false).put("msg", "El codi de reserva no és aquest.")
                }
                ed.putString(k(s, "mobil"), sha(mobil)) // canvi de mòbil: des d'ara és aquest
                missatge = "Fet. Des d'ara, el mòbil de $nom és aquest."
            }
            else -> return r.put("ok", false).put("propi", false).put("msg", "Aquest mòbil no és el registrat per a $nom.")
        }
        ed.putBoolean(k(s, "obert"), true)
        if (radar.isNotEmpty()) { ed.putString(k(s, "radar"), radar); missatge += " El Radar ja hi és connectat." }
        ed.apply()
        avis(s, "obert")
        return r.put("ok", true).put("msg", missatge)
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
            val n = nonce
            when {
                n.isEmpty() -> respon(c, 404, "text/plain; charset=utf-8", "No hi ha res aquí.".toByteArray())
                metode == "GET" && cami == "/$n" -> respon(c, 200, "text/html; charset=utf-8", PAGINA.toByteArray())
                metode == "GET" && cami == "/$n/estat" -> respon(c, 200, "application/json",
                    JSONObject().put("nom", nom).put("registrat", registrat(sessio)).put("radar", teRadar(sessio)).toString().toByteArray())
                metode == "POST" && cami == "/$n/entra" && llarg in 1..20000 -> {
                    val cos = ByteArray(llarg); var llegit = 0
                    while (llegit < llarg) { val x = ent.read(cos, llegit, llarg - llegit); if (x < 0) break; llegit += x }
                    val res = synchronized(this) { entra(String(cos, 0, llegit, Charsets.UTF_8)) }
                    respon(c, 200, "application/json", res.toString().toByteArray())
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

    private fun respon(c: Socket, codi: Int, tipus: String, cos: ByteArray) {
        val cap = "HTTP/1.1 $codi OK\r\nContent-Type: $tipus\r\nContent-Length: ${cos.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        val o = c.getOutputStream(); o.write(cap.toByteArray()); o.write(cos); o.flush()
    }

    private fun ipLocal(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    companion object {
        /** Codi QR d'un text com a imatge (data:image/png). */
        fun qr(text: String, mida: Int): String {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, mida, mida, mapOf(EncodeHintType.MARGIN to 1))
            val px = IntArray(m.width * m.height)
            for (y in 0 until m.height) for (x in 0 until m.width) px[y * m.width + x] = if (m[x, y]) Color.BLACK else Color.WHITE
            val bmp = Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        private val PAGINA = """<!DOCTYPE html><html lang="ca"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>maite TV</title><style>
body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#0f1a33;color:#fff;padding:28px 22px;line-height:1.45}
h1{font-size:26px;margin:0 0 6px}h1 b{color:#ea5b2a}p{color:#c7cfdd;margin:0 0 14px}
.c{background:#1b2a4d;border-radius:16px;padding:20px;margin-bottom:18px}h2{font-size:19px;margin:0 0 8px}
label{display:block;font-weight:600;margin:14px 0 6px}input{width:100%;box-sizing:border-box;font-size:18px;padding:12px;border-radius:10px;border:0;background:#0f1a33;color:#fff}
input.codi{letter-spacing:10px;text-align:center;font-size:26px}
button{display:block;width:100%;box-sizing:border-box;border:0;border-radius:12px;padding:15px;font-size:17px;font-weight:600;color:#fff;background:#ea5b2a;margin-top:16px}
button.s{background:#4f6bd8}#m{margin-top:14px;font-weight:600;font-size:17px}.ok{color:#7ee2a8}.no{color:#ffb4a8}small{color:#9aa6bd}
</style></head><body><h1><b>m</b>aite TV</h1><div id="cap"><p>Un moment...</p></div>
<div class="c" id="reg" hidden><h2>Registra aquest mòbil</h2><p>Només cal fer-ho un cop. Des d'ara, aquest mòbil serà la clau de <b class="nm"></b> a la tele.</p>
<label for="rv">Codi de reserva (quatre xifres)</label><input id="rv" class="codi" inputmode="numeric" maxlength="4" autocomplete="off">
<small>Serveix si un dia canvies de mòbil. Apunta'l en un lloc segur.</small></div>
<div class="c" id="alt" hidden><h2>Aquest no és el mòbil registrat</h2><p>Si has canviat de mòbil, escriu el codi de reserva de <b class="nm"></b>.</p>
<label for="ra">Codi de reserva</label><input id="ra" class="codi" inputmode="numeric" maxlength="4" autocomplete="off"></div>
<div class="c" id="rad" hidden><h2>Radar</h2><p id="radt">Per veure les teves ofertes a la tele, obre el Radar en aquest mòbil, ves a Panell de control &gt; Sistema &gt; maite TV, prem «Copia l'enllaç» i enganxa'l aquí.</p>
<label for="rl">Enllaç del Radar</label><input id="rl" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="https://script.google.com/..."></div>
<button id="bt" hidden>Registra'l</button><button id="br" class="s" hidden>Connecta el Radar</button><div id="m"></div>
<script>
var k=location.pathname.split('/')[1],$=function(i){return document.getElementById(i);},E=null;
function clau(){var c=null;try{c=localStorage.getItem('maitetv-mobil');}catch(e){}
if(!c||!/^[0-9a-f]{64}$/.test(c)){var b=new Uint8Array(32);crypto.getRandomValues(b);c=Array.prototype.map.call(b,function(x){return('0'+x.toString(16)).slice(-2);}).join('');try{localStorage.setItem('maitetv-mobil',c);}catch(e){}}
return c;}
function teClau(){try{return /^[0-9a-f]{64}$/.test(localStorage.getItem('maitetv-mobil')||'');}catch(e){return false;}}
function diu(t,ok){var m=$('m');m.textContent=t;m.className=ok?'ok':'no';}
function envia(extra){var o={mobil:clau(),reserva:extra.reserva||'',radar:($('rl').value||'').trim()};diu('Un moment...',true);
return fetch('/'+k+'/entra',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(o)}).then(function(r){return r.json();})
.then(function(r){diu(r.msg,r.ok);if(r.ok){$('reg').hidden=true;$('alt').hidden=true;$('bt').hidden=true;$('rl').value='';$('rad').hidden=!!(E.radar||o.radar);
if(!$('rad').hidden){$('br').hidden=false;$('radt').textContent='Encara pots connectar el Radar: al Panell de control > Sistema > maite TV, «Copia l\'enllaç», i enganxa\'l aquí.';}else $('br').hidden=true;
if(o.radar)E.radar=true;}else if(r.propi===false){$('alt').hidden=false;$('bt').hidden=false;$('bt').textContent='Obre amb el codi';}return r;})
.catch(function(){diu('No arribo a la tele. A la tele, obre el teu espai, ves a «El meu espai», prem «Connecta el Radar» i torna a escanejar el codi.',false);});}
fetch('/'+k+'/estat').then(function(r){return r.json();}).then(function(e){E=e;
Array.prototype.forEach.call(document.querySelectorAll('.nm'),function(x){x.textContent=e.nom;});
if(!e.registrat){$('cap').innerHTML='<p>Espai de <b></b> a la tele.</p>';$('cap').querySelector('b').textContent=e.nom;$('reg').hidden=false;$('rad').hidden=false;$('bt').hidden=false;
$('bt').onclick=function(){var v=$('rv').value.trim();if(!/^[0-9]{4}$/.test(v)){diu('El codi de reserva ha de tenir quatre xifres.',false);return;}envia({reserva:v});};return;}
$('cap').innerHTML='<p>Espai de <b></b> a la tele.</p>';$('cap').querySelector('b').textContent=e.nom;
$('bt').onclick=function(){var v=$('ra').value.trim();if(!/^[0-9]{4}$/.test(v)){diu('El codi de reserva ha de tenir quatre xifres.',false);return;}envia({reserva:v});};
$('br').onclick=function(){if(!($('rl').value||'').trim()){diu('Primer enganxa l\'enllaç del Radar.',false);return;}envia({});};
if(teClau())envia({});else{$('alt').hidden=false;$('bt').hidden=false;$('bt').textContent='Obre amb el codi';}
}).catch(function(){$('cap').innerHTML='<p>No arribo a la tele. Torna a escanejar el codi.</p>';});
</script></body></html>"""
    }
}
