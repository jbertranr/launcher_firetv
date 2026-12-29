package cat.llar.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Proves: vídeos de YouTube dels temes que tria cada persona, sense compte ni clau.
 *  - Un tema ("castellers"): la cerca de YouTube només amb vídeos de l'últim mes. Es treuen els curts (menys de 3 minuts),
 *    els directes i els que s'anuncien com a curts.
 *  - Un canal ("@nomdelcanal"): els seus vídeos llargs (la llista UULF del canal, que ja deixa fora els curts i els directes).
 *  Torna una llista JSON petita: [{id, t (títol), c (canal), p (quan, en mil·lisegons), s (segons, 0 si no se sap), ds}]. */
object Videos {
    private const val UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
    private const val MIN_SEG = 180

    private fun baixa(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 25000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "ca,es;q=0.8,en;q=0.5")
        c.setRequestProperty("Cookie", "SOCS=CAI") // rebutja les galetes no essencials: sense la pàgina de consentiment
        try { return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } } finally { c.disconnect() }
    }

    fun busca(que: String): String? {
        val q = que.trim()
        return try { if (q.startsWith("@")) canal(q) else cerca(q) } catch (e: Exception) { null }
    }

    private fun text(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText", "").let { if (it.isNotEmpty()) return it }
        val r = o.optJSONArray("runs") ?: return ""
        val sb = StringBuilder(); for (i in 0 until r.length()) sb.append(r.optJSONObject(i)?.optString("text", "") ?: "")
        return sb.toString()
    }

    private fun segons(t: String): Int {
        if (t.isEmpty()) return 0
        var s = 0; for (p in t.split(":")) s = s * 60 + (p.trim().toIntOrNull() ?: return 0)
        return s
    }

    /** "fa 2 dies", "fa 3 setm.", "fa 1 mes", "fa 5 h", "fa 10 min" (en català, castellà o anglès) -> mil·lisegons aproximats */
    private fun quan(t: String): Long {
        val m = Regex("(\\d+)\\s*([a-zA-Zàèéíòóúç]+)").find(t.lowercase()) ?: return 0
        val n = m.groupValues[1].toLong(); val u = m.groupValues[2]
        val min = 60_000L
        val d = when {
            u.startsWith("min") -> min
            u.startsWith("h") -> 60 * min
            u.startsWith("d") -> 24 * 60 * min
            u.startsWith("set") || u.startsWith("sem") || u.startsWith("w") -> 7 * 24 * 60 * min
            u.startsWith("mes") || u.startsWith("mo") -> 30 * 24 * 60 * min
            u.startsWith("a") || u.startsWith("y") -> 365 * 24 * 60 * min
            u.startsWith("s") -> 1000L
            else -> 0L
        }
        return if (d == 0L) 0 else System.currentTimeMillis() - n * d
    }

    private fun dadesInicials(html: String): JSONObject? {
        val i = html.indexOf("var ytInitialData = "); if (i < 0) return null
        val ini = i + "var ytInitialData = ".length
        val f = html.indexOf(";</script>", ini); if (f < 0) return null
        return JSONObject(html.substring(ini, f))
    }

    private fun recull(o: Any?, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> {
                val v = o.optJSONObject("videoRenderer")
                if (v != null) { out.add(v); return }
                // Les prestatgeries de curts i els anuncis no hi entren
                if (o.has("reelShelfRenderer") || o.has("adSlotRenderer") || o.has("shelfRenderer")) return
                val k = o.keys(); while (k.hasNext()) recull(o.opt(k.next()), out)
            }
            is JSONArray -> for (j in 0 until o.length()) recull(o.opt(j), out)
        }
    }

    private fun cerca(q: String): String {
        // sp=EgQIBBAB: només vídeos (no canals ni llistes) penjats l'últim mes
        val html = baixa("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8") + "&sp=EgQIBBAB&hl=ca&gl=ES")
        val d = dadesInicials(html) ?: return "[]"
        val l = mutableListOf<JSONObject>(); recull(d, l)
        val out = JSONArray(); val vist = HashSet<String>()
        for (v in l) {
            val id = v.optString("videoId", ""); if (id.isEmpty() || !vist.add(id)) continue
            val t = text(v.optJSONObject("title")); if (t.isEmpty()) continue
            val s = segons(text(v.optJSONObject("lengthText")))
            if (s < MIN_SEG) continue                          // curts, directes i estrenes (no tenen durada)
            if (Regex("#shorts?\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) continue
            var ds = ""
            v.optJSONArray("detailedMetadataSnippets")?.optJSONObject(0)?.let { ds = text(it.optJSONObject("snippetText")) }
            if (ds.isEmpty()) v.optJSONObject("descriptionSnippet")?.let { ds = text(it) }
            out.put(JSONObject().put("id", id).put("t", t).put("c", text(v.optJSONObject("ownerText")))
                .put("p", quan(text(v.optJSONObject("publishedTimeText")))).put("s", s).put("ds", ds))
            if (out.length() >= 15) break
        }
        return out.toString()
    }

    private fun xml(b: String, nom: String): String {
        val m = Regex("<$nom(?:\\s[^>]*)?>([\\s\\S]*?)</$nom>").find(b) ?: return ""
        return m.groupValues[1].replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").trim()
    }

    private fun canal(nom: String): String {
        val pagina = baixa("https://www.youtube.com/" + URLEncoder.encode(nom, "UTF-8").replace("%40", "@"))
        val id = Regex("\"externalId\":\"(UC[\\w-]{22})\"").find(pagina)?.groupValues?.get(1)
            ?: Regex("\"channelId\":\"(UC[\\w-]{22})\"").find(pagina)?.groupValues?.get(1) ?: return "[]"
        val rss = baixa("https://www.youtube.com/feeds/videos.xml?playlist_id=UULF" + id.substring(2))
        val nomCanal = Regex("<author>\\s*<name>([^<]*)</name>").find(rss)?.groupValues?.get(1) ?: nom
        val out = JSONArray()
        for (m in Regex("<entry>([\\s\\S]*?)</entry>").findAll(rss)) {
            val b = m.groupValues[1]
            val vid = xml(b, "yt:videoId"); val t = xml(b, "title"); if (vid.isEmpty() || t.isEmpty()) continue
            val p = try { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US).parse(xml(b, "published"))?.time ?: 0L } catch (e: Exception) { 0L }
            var ds = xml(b, "media:description").replace(Regex("\\s+"), " ")
            if (ds.length > 300) ds = ds.substring(0, 300).replace(Regex("\\s+\\S*$"), "") + "..."
            out.put(JSONObject().put("id", vid).put("t", t).put("c", nomCanal.replace("&amp;", "&")).put("p", p).put("s", 0).put("ds", ds))
            if (out.length() >= 15) break
        }
        return out.toString()
    }
}
