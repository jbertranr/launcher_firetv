package cat.llar.launcher

import android.content.Context
import android.os.Build
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Informe de la tele (pas 2 de la proposta «Que la IA comprovi maite TV», acceptada l'1/1/2027).
 *
 * maite TV apunta els errors que només passen a casa (errors de la pantalla, l'aplicació que es tanca, canals que
 * no arrenquen, pàgines que no carreguen, actualitzacions que no es baixen) i, com a molt cada 6 hores, n'envia
 * un resum al Radar (amb l'enllaç del Radar d'una de les persones de la tele). Un cop al dia l'envia encara que no
 * hi hagi errors, perquè se sàpiga que la tele és viva i quina versió té. No hi va res personal: ni què es mira,
 * ni les adreces de les webs (només el domini), ni res del que es desa a l'espai de cada persona.
 */
object Informe {
    private const val FITXER = "informe.jsonl"
    private const val MAX_LINIES = 150
    private const val CADA_MS = 6 * 3600 * 1000L
    private const val VIDA_MS = 24 * 3600 * 1000L
    @Volatile private var ctx: Context? = null

    /** Es crida en obrir l'aplicació: guarda el context i apunta els tancaments inesperats. */
    fun engega(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val abans = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { fil, e ->
            try { apunta("tancament", "L'aplicació s'ha tancat sola: " + (e.toString() + " @ " + e.stackTrace.take(4).joinToString(" < ")).take(600), true) } catch (x: Throwable) { }
            abans?.uncaughtException(fil, e)
        }
    }

    /** Apunta un error. lloc: pantalla, tancament, canal, video, web, actualitzacio, musica... */
    fun apunta(lloc: String, text: String, sincron: Boolean = false) {
        val c = ctx ?: return
        val f = { escriu(c, lloc, text.take(600)) }
        if (sincron) f() else Thread { f() }.start()
    }

    @Synchronized private fun escriu(c: Context, lloc: String, text: String) {
        try {
            val fitxer = File(c.filesDir, FITXER)
            val linies = if (fitxer.exists()) fitxer.readLines().toMutableList() else mutableListOf()
            val ara = System.currentTimeMillis()
            // El mateix error repetit no omple l'informe: suma vegades a la línia que ja hi era
            val i = linies.indexOfLast { try { val o = JSONObject(it); o.optString("lloc") == lloc && o.optString("text") == text } catch (e: Exception) { false } }
            if (i >= 0) {
                val o = JSONObject(linies[i]); o.put("n", o.optInt("n", 1) + 1).put("darrer", ara); linies[i] = o.toString()
            } else {
                linies.add(JSONObject().put("quan", ara).put("darrer", ara).put("lloc", lloc).put("text", text).put("n", 1)
                    .put("versio", versio(c)).toString())
            }
            while (linies.size > MAX_LINIES) linies.removeAt(0)
            fitxer.writeText(linies.joinToString("\n") + "\n")
        } catch (e: Exception) { }
    }

    private fun versio(c: Context): String = try {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION") (p.versionName ?: "") + " (" + p.versionCode + ")"
    } catch (e: Exception) { "" }

    private fun dispositiu(c: Context): JSONObject {
        val wv = try { if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage()?.versionName ?: "" else "" } catch (e: Exception) { "" }
        return JSONObject().put("model", Build.MODEL).put("android", Build.VERSION.RELEASE).put("api", Build.VERSION.SDK_INT)
            .put("webview", wv).put("app", versio(c))
    }

    /** Si toca (cada 6 hores si hi ha errors, un cop al dia si no), envia l'informe al Radar. */
    fun enviaSiToca(enllacosRadar: List<String>) {
        val c = ctx ?: return
        Thread {
            try {
                val prefs = c.getSharedPreferences("informe", Context.MODE_PRIVATE)
                val ara = System.currentTimeMillis()
                val darrer = prefs.getLong("enviat", 0L)
                val fitxer = File(c.filesDir, FITXER)
                val linies = if (fitxer.exists()) fitxer.readLines().filter { it.isNotBlank() } else emptyList()
                if (ara - darrer < (if (linies.isEmpty()) VIDA_MS else CADA_MS)) return@Thread
                val enllac = enllacosRadar.firstOrNull { it.startsWith("https://script.google.com/") } ?: return@Thread
                // Com a molt 25 errors per enviament (els més nous) i uns 5.000 caràcters, perquè càpiga a l'adreça
                val errors = JSONArray()
                var mida = 0
                for (l in linies.takeLast(25)) { if (mida + l.length > 5000) break; errors.put(JSONObject(l)); mida += l.length }
                val cos = JSONObject().put("dispositiu", dispositiu(c)).put("errors", errors).put("pendents", linies.size).toString()
                val resposta = baixa(enllac + "&accio=informe&dades=" + URLEncoder.encode(cos, "UTF-8"))
                val ok = resposta != null && try { JSONObject(resposta).optBoolean("ok") } catch (e: Exception) { false }
                prefs.edit().putLong("enviat", ara).apply()
                if (ok) synchronized(this) {
                    // Es treuen les que ja han arribat; les que han entrat mentrestant es queden
                    val ara2 = if (fitxer.exists()) fitxer.readLines().filter { it.isNotBlank() } else emptyList()
                    val enviades = (0 until errors.length()).map { errors.getJSONObject(it).optLong("quan").toString() + errors.getJSONObject(it).optString("text") }.toSet()
                    val resta = ara2.filter { l -> try { val o = JSONObject(l); (o.optLong("quan").toString() + o.optString("text")) !in enviades } catch (e: Exception) { false } }
                    fitxer.writeText(if (resta.isEmpty()) "" else resta.joinToString("\n") + "\n")
                }
            } catch (e: Exception) { }
        }.start()
    }

    private fun baixa(adreca: String): String? = try {
        var u = URL(adreca); var text: String? = null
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

    /** Només el domini d'una adreça (el camí pot dir què es mirava). */
    fun domini(url: String?): String = try { URL(url).host ?: "" } catch (e: Exception) { "" }
}
