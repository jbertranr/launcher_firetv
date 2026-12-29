package cat.llar.launcher

import android.content.Context
import android.net.wifi.WifiManager
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Control de la tele LG (webOS) per la xarxa de casa, amb el protocol de
 * «segona pantalla» (SSAP) que fan servir les aplicacions de comandament.
 *
 * - Busca la tele amb SSDP (o fa servir l'adreça desada).
 * - Hi connecta per WebSocket (wss 3001 i, si no, ws 3000) i s'aparella: el primer
 *   cop la tele demana permís a la pantalla; la clau que torna es desa.
 * - Envia ordres ssap://... i torna les respostes.
 *
 * Tot el que passa s'explica a la pantalla amb avis(tipus, json).
 * El manifest d'aparellament (assets/tele/registre.json) és el públic de LG,
 * agafat de la biblioteca aiowebostv (Apache-2.0).
 */
class TeleLG(private val ctx: Context, private val avis: (String, String) -> Unit) {

    companion object {
        @Volatile private var darrerDesperta = 0L

        /** Engega la tele per la xarxa (Wake-on-LAN): envia el «paquet màgic» a l'adreça física que s'ha desat
         *  quan la tele estava connectada. Cal tenir activat a la tele «Encén amb wifi» (dins de «TV mòbil activada»).
         *  Si la tele ja és encesa, no passa res. */
        fun desperta(ctx: Context, forca: Boolean = false) {
            val t = android.os.SystemClock.uptimeMillis()
            if (!forca && t - darrerDesperta < 20000) return
            darrerDesperta = t
            val prefs = ctx.getSharedPreferences("tele", Context.MODE_PRIVATE)
            val mac = prefs.getString("mac", null) ?: return
            val ip = prefs.getString("ip", null)
            Thread {
                try {
                    val b = mac.split(':', '-').map { it.toInt(16).toByte() }
                    if (b.size != 6) return@Thread
                    val paquet = ByteArray(102)
                    for (i in 0 until 6) paquet[i] = 0xFF.toByte()
                    for (r in 0 until 16) for (i in 0 until 6) paquet[6 + r * 6 + i] = b[i]
                    val destins = mutableListOf("255.255.255.255")
                    if (ip != null) { destins.add(ip.substringBeforeLast('.') + ".255"); destins.add(ip) }
                    DatagramSocket().use { s ->
                        s.broadcast = true
                        repeat(3) {
                            for (d in destins) for (port in intArrayOf(9, 7)) {
                                try { s.send(DatagramPacket(paquet, paquet.size, InetAddress.getByName(d), port)) } catch (e: Exception) {}
                            }
                            Thread.sleep(300)
                        }
                    }
                } catch (e: Exception) {}
            }.start()
        }
    }

    /** Desa l'adreça física (MAC) de la tele, la de la taula ARP del Fire TV, per poder-la engegar després. */
    private fun desaMac(adreca: String?) {
        if (adreca == null) return
        try {
            java.io.File("/proc/net/arp").readLines().drop(1).forEach { l ->
                val c = l.trim().split(Regex("\\s+"))
                if (c.size >= 4 && c[0] == adreca && c[3] != "00:00:00:00:00:00") { prefs.edit().putString("mac", c[3]).apply(); return }
            }
        } catch (e: Exception) {}
        // Si no hi és, la hi demanem a la tele mateixa
        ordre("com.webos.service.connectionmanager/getinfo", null, "mac")
    }

    /** Hi ha connexió amb la tele ara mateix. */
    val connectada: Boolean get() = registrada

    /** Apaga la tele (no el Fire TV). */
    fun apaga() = ordre("system/turnOff", null, "apaga")

    private val prefs = ctx.getSharedPreferences("tele", Context.MODE_PRIVATE)
    private var ws: WebSocket? = null
    @Volatile private var registrada = false
    @Volatile private var connectant = false
    private var signat = true
    private val pendents = mutableListOf<String>()

    private val client: OkHttpClient by lazy {
        // La tele fa servir un certificat propi (autosignat): l'acceptem només per a ella.
        val confia = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(confia), SecureRandom()) }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, confia)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    val ip: String? get() = prefs.getString("ip", null)

    /** Connecta (buscant la tele si cal). */
    fun connecta(forcaCerca: Boolean = false) {
        if (registrada || connectant) { if (registrada) avis("connectada", JSONObject().put("ip", ip).toString()); return }
        connectant = true
        Thread {
            var adreca = if (forcaCerca) null else ip
            if (adreca == null) {
                avis("estat", JSONObject().put("text", "Buscant la tele a la xarxa...").toString())
                adreca = busca()
                if (adreca == null) {
                    avis("estat", JSONObject().put("text", "Repassant totes les adreces de la xarxa (${xarxa() ?: "?"}.x)...").toString())
                    adreca = escaneja()
                }
            }
            if (adreca == null) {
                connectant = false
                avis("error", JSONObject().put("text", "No trobo la tele a la xarxa. El Fire TV és a l'adreça ${ipPropia() ?: "desconeguda"}: la tele ha d'estar encesa i a la mateixa wifi (una adreça que comenci igual, ${xarxa() ?: "?"}.x). A la tele, a Connexió, activa «TV mòbil activada» (o «LG Connect Apps»). Si saps l'adreça de la tele (Configuració > Connexió > Wifi > Configuració avançada), escriu-la amb el botó «Escriu l'adreça de la tele».").toString())
                return@Thread
            }
            prefs.edit().putString("ip", adreca).apply()
            obre(adreca, true)
        }.start()
    }

    /** Connecta a una adreça escrita a mà (oblida l'anterior però conserva la clau). */
    fun connectaIp(adreca: String) {
        ws?.cancel(); ws = null; registrada = false; connectant = true
        prefs.edit().putString("ip", adreca).apply()
        Thread { obre(adreca, true) }.start()
    }

    @Suppress("DEPRECATION")
    private fun ipPropia(): String? {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val n = wifi.connectionInfo?.ipAddress ?: 0
        if (n == 0) return null
        return "${n and 0xff}.${(n shr 8) and 0xff}.${(n shr 16) and 0xff}.${(n shr 24) and 0xff}"
    }

    private fun xarxa(): String? = ipPropia()?.substringBeforeLast('.')

    /** Si la tele no respon a la cerca, prova totes les adreces de la xarxa als ports de webOS (3000 i 3001). */
    private fun escaneja(): String? {
        val base = xarxa() ?: return null
        val propia = ipPropia()
        val trobada = AtomicReference<String?>(null)
        val pool = Executors.newFixedThreadPool(48)
        for (i in 1..254) {
            val ip = "$base.$i"
            if (ip == propia) continue
            pool.execute {
                if (trobada.get() != null) return@execute
                for (port in intArrayOf(3000, 3001)) {
                    try {
                        Socket().use { s -> s.connect(InetSocketAddress(ip, port), 400) }
                        trobada.compareAndSet(null, ip); return@execute
                    } catch (e: Exception) { }
                }
            }
        }
        pool.shutdown()
        pool.awaitTermination(20, TimeUnit.SECONDS)
        return trobada.get()
    }

    fun oblida() {
        prefs.edit().clear().apply()
        ws?.cancel(); ws = null; registrada = false; connectant = false
    }

    /** Envia una ordre (p. ex. "tv/getChannelList") quan la tele està aparellada. */
    fun ordre(uri: String, payload: String?, id: String) {
        val msg = JSONObject().put("type", "request").put("id", id).put("uri", "ssap://$uri")
        if (!payload.isNullOrBlank()) msg.put("payload", JSONObject(payload))
        val text = msg.toString()
        synchronized(pendents) {
            if (registrada && ws != null) ws!!.send(text) else { pendents.add(text); connecta() }
        }
    }

    private fun busca(): String? {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val pany = wifi.createMulticastLock("cuina-tele").apply { setReferenceCounted(false); acquire() }
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 1500
                val grup = InetAddress.getByName("239.255.255.250")
                for (st in listOf("urn:lge-com:service:webos-second-screen:1", "urn:schemas-upnp-org:device:MediaRenderer:1")) {
                    val m = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n".toByteArray()
                    repeat(2) { s.send(DatagramPacket(m, m.size, grup, 1900)) }
                    val fi = System.currentTimeMillis() + 3500
                    val buf = ByteArray(2048)
                    while (System.currentTimeMillis() < fi) {
                        try {
                            val p = DatagramPacket(buf, buf.size); s.receive(p)
                            val t = String(p.data, 0, p.length).lowercase()
                            if (t.contains("webos") || t.contains("lge") || t.contains("lg electronics")) return p.address.hostAddress
                        } catch (e: SocketTimeoutException) { }
                    }
                }
            }
        } catch (e: Exception) {
        } finally { pany.release() }
        return null
    }

    private fun obre(adreca: String, segur: Boolean) {
        val url = if (segur) "wss://$adreca:3001" else "ws://$adreca:3000"
        avis("estat", JSONObject().put("text", "Connectant amb la tele ($adreca)...").toString())
        ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { registra(w) }
            override fun onMessage(w: WebSocket, text: String) { rep(w, text) }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) {
                registrada = false
                if (segur && !registradaAlgunCop) { obre(adreca, false); return }
                connectant = false; ws = null
                avis("error", JSONObject().put("text", "No puc parlar amb la tele ($adreca). Mira que estigui encesa i amb «TV mòbil activada» (o «LG Connect Apps») a Connexió. Mentrestant, per veure la TDT, prem «Entrada» al comandament de la tele i tria «TV» o «Antena».").toString())
            }
            override fun onClosed(w: WebSocket, code: Int, reason: String) { registrada = false; ws = null; connectant = false }
        })
    }

    private var registradaAlgunCop = false

    private fun registra(w: WebSocket) {
        val p = JSONObject(ctx.assets.open("tele/registre.json").bufferedReader().use { it.readText() })
        if (!signat) {
            val man = p.getJSONObject("manifest")
            man.remove("signatures")
            val perms = linkedSetOf<String>()
            val a = man.getJSONArray("permissions"); for (i in 0 until a.length()) perms.add(a.getString(i))
            val b = man.getJSONObject("signed").getJSONArray("permissions"); for (i in 0 until b.length()) perms.add(b.getString(i))
            man.remove("signed"); man.put("permissions", JSONArray(perms.toList()))
        }
        prefs.getString("clau", null)?.let { p.put("client-key", it) }
        w.send(JSONObject().put("type", "register").put("id", "register_0").put("payload", p).toString())
    }

    private fun rep(w: WebSocket, text: String) {
        val m = try { JSONObject(text) } catch (e: Exception) { return }
        val tipus = m.optString("type"); val id = m.optString("id")
        when {
            id == "register_0" && tipus == "response" ->
                avis("aparellant", JSONObject().put("text", "Accepta el missatge que ha sortit a la tele.").toString())
            id == "register_0" && tipus == "registered" -> {
                m.optJSONObject("payload")?.optString("client-key")?.let { if (it.isNotEmpty()) prefs.edit().putString("clau", it).apply() }
                registrada = true; registradaAlgunCop = true; connectant = false
                avis("connectada", JSONObject().put("ip", ip).toString())
                synchronized(pendents) { pendents.forEach { w.send(it) }; pendents.clear() }
                if (prefs.getString("mac", null) == null) Thread { desaMac(ip) }.start()
            }
            id == "register_0" && tipus == "error" -> {
                if (signat) { signat = false; registra(w) }
                else { connectant = false; avis("error", JSONObject().put("text", "La tele no ha acceptat la connexió: " + m.optString("error")).toString()) }
            }
            id == "mac" -> {
                // Resposta de la tele amb les seves adreces físiques (cable o wifi)
                val p = m.optJSONObject("payload")
                val mac = p?.optJSONObject("wiredInfo")?.optString("macAddress")?.takeIf { it.length >= 17 && p.optJSONObject("wiredInfo")?.optString("state") == "connected" }
                    ?: p?.optJSONObject("wifiInfo")?.optString("macAddress")?.takeIf { it.length >= 17 }
                    ?: p?.optJSONObject("wiredInfo")?.optString("macAddress")?.takeIf { it.length >= 17 }
                if (mac != null) prefs.edit().putString("mac", mac).apply()
            }
            else -> avis("resposta", JSONObject().put("id", id).put("tipus", tipus)
                .put("error", m.optString("error")).put("payload", m.optJSONObject("payload") ?: JSONObject()).toString())
        }
    }
}
