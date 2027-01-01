package cat.llar.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Launcher de la cuina: una sola pantalla web local (assets/web/index.html)
 * dins d'un WebView, amb un pont ("Llancador") per obrir aplicacions natives,
 * enllaços amb Silk i els ajustos del Fire TV.
 *
 * Configuració: es llegeix primer de
 *   /sdcard/Android/data/cat.llar.launcher/files/config.json
 * (es pot canviar amb «adb push» sense recompilar) i, si no hi és o està
 * malament, de la configuració per defecte que va dins l'APK.
 */
class MainActivity : Activity() {

    companion object {
        /** maite TV és a la pantalla ara mateix (entre onResume i onPause). */
        @Volatile var davant = false
    }

    private lateinit var web: WebView
    @Volatile private var copiaDades = ""
    private val copiaMobil by lazy {
        CopiaMobil({ copiaDades }, { t -> runOnUiThread { if (::web.isInitialized) web.evaluateJavascript("window.copiaRebuda && window.copiaRebuda(" + JSONObject.quote(t) + ")", null) } },
            File(filesDir, "llibre"), { nom -> runOnUiThread { if (::web.isInitialized) web.evaluateJavascript("window.fotoLlibreRebuda && window.fotoLlibreRebuda(" + JSONObject.quote(nom) + ")", null) } })
    }

    /** Espai personal de cada sessió (Proves): mòbil registrat un cop i enllaç privat del Radar. */
    private val personal by lazy {
        Personal(this) { s, tipus -> runOnUiThread { if (::web.isInitialized) web.evaluateJavascript("window.personalAvis && window.personalAvis(" + JSONObject.quote(s) + "," + JSONObject.quote(tipus) + ")", null) } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun fitxerPrefs() = File(Environment.getExternalStorageDirectory(), "Cuina/preferencies.json")
    private fun potEscriure() = Build.VERSION.SDK_INT < 23 ||
        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    private fun potLlegir() = Build.VERSION.SDK_INT < 23 ||
        checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    private var permisDemanat = false
    private fun demanaPermis() {
        if (permisDemanat || Build.VERSION.SDK_INT < 23) return
        permisDemanat = true
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 7)
    }
    override fun onRequestPermissionsResult(codi: Int, permisos: Array<String>, resultats: IntArray) {
        // Amb el permís concedit, la pàgina torna a desar la còpia
        if (codi == 7) web.evaluateJavascript("window.prefsPermis && window.prefsPermis()", null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Informe.engega(this)
        web = object : WebView(this) {
            // Proves: el punter del ratolí és el modern de maite TV
            override fun onResolvePointerIcon(event: android.view.MotionEvent, pointerIndex: Int): android.view.PointerIcon? =
                Ratoli.punter(context) ?: super.onResolvePointerIcon(event, pointerIndex)
        }
        web.setBackgroundColor(Color.parseColor("#0b1e46"))
        web.settings.javaScriptEnabled = true
        web.settings.textZoom = 100 // la mida del text del sistema no ha de desquadrar les rajoles
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.settings.mediaPlaybackRequiresUserGesture = false // el directe en petit de la Tele (Proves) es posa sol, sense so
        @Suppress("DEPRECATION")
        web.settings.allowUniversalAccessFromFileURLs = true // hls.js baixa els canals des de la pàgina local
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                if (req.isForMainFrame) Informe.apunta("pantalla", "La pantalla de maite TV no ha carregat: " + err.description)
            }
        }
        // Informe de la tele: els errors de la pantalla (els mateixos que veuria la consola del navegador)
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR)
                    Informe.apunta("pantalla", m.message().take(300) + " (línia " + m.lineNumber() + ")")
                return super.onConsoleMessage(m)
            }
        }
        web.addJavascriptInterface(Pont(), "Llancador")
        setContentView(web)
        amagaBarres()
        web.loadUrl("file:///android_asset/web/index.html")
        web.requestFocus()
        ServeiEncesa.engega(this)
    }

    // En encendre la tele (ServeiEncesa), la sessió torna a ser la de la Maite
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra("encesa", false) == true && ::web.isInitialized)
            web.evaluateJavascript("window.alEncendre && window.alEncendre()", null)
        // Caseta del navegador o del reproductor: torna a l'escriptori inicial
        if (intent?.getBooleanExtra("inici", false) == true && ::web.isInitialized)
            web.evaluateJavascript("window.anaInici && window.anaInici()", null)
    }

    override fun onResume() {
        super.onResume()
        davant = true
        amagaBarres()
        if (::web.isInitialized) {
            web.onResume()
            val vistos = ReproductorActivity.treuVistos()
            if (vistos.isNotEmpty()) web.evaluateJavascript("window.canalsVistos && window.canalsVistos(" + org.json.JSONArray(vistos) + ")", null)
            web.evaluateJavascript("window.enTornar && window.enTornar()", null)
        }
        Informe.enviaSiToca(personal.enllacosRadar())
    }

    // Quan s'obre una altra pantalla (el canal a pantalla completa, una aplicació...), Cuina para el seu vídeo:
    // si no, el directe petit continuava sonant al darrere i es disputava el descodificador amb el canal obert.
    override fun onPause() {
        davant = false
        copiaMobil.atura()
        // L'espai personal no s'atura aquí: si la tele posa l'estalvi de pantalla mentre copies l'enllaç del Radar,
        // la pàgina del mòbil ha de continuar funcionant (s'atura sola al cap de 15 minuts o en sortir de l'espai)
        if (::web.isInitialized) {
            web.evaluateJavascript("window.enMarxar && window.enMarxar()", null)
            web.onPause()
        }
        super.onPause()
    }

    private fun amagaBarres() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    // Tornar enrere: ho decideix la pàgina (tanca un panell); el launcher no es tanca.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Ratoli.enrereRecent()) return // era el botó dret del ratolí (opcions), no l'Enrere
        web.evaluateJavascript("window.enrere ? window.enrere() : false", null)
    }

    // Ratolí: el botó dret obre les opcions del que hi ha sota el punter (com el botó ☰ del comandament)
    private val ratoli = Ratoli.Vigilant { if (::web.isInitialized) web.evaluateJavascript("window.opcionsRatoli && window.opcionsRatoli()", null) }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        // Clic amb el ratolí i la tele no respon (potser és apagada): s'engega per la xarxa
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE) && !tele.connectada) TeleLG.desperta(this)
        return ratoli.tracta(ev) || super.dispatchTouchEvent(ev)
    }
    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean = ratoli.tracta(ev) || super.dispatchGenericMotionEvent(ev)

    // Botó menú del comandament: obre l'ajuda / l'estat a la pàgina.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            web.evaluateJavascript("window.menu && window.menu()", null)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun fitxerConfig(): File? = getExternalFilesDir(null)?.let { File(it, "config.json") }

    private fun configPerDefecte(): String =
        assets.open("web/config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun avisa(text: String) = runOnUiThread {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun installat(paquet: String): Boolean =
        packageManager.getLaunchIntentForPackage(paquet) != null ||
            packageManager.getLeanbackLaunchIntentForPackage(paquet) != null

    private fun obrePaquet(paquet: String): Boolean {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(paquet)
            ?: packageManager.getLaunchIntentForPackage(paquet)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent); true
        } catch (e: Exception) {
            false
        }
    }

    private val tele: TeleLG by lazy {
        TeleLG(this) { tipus, json ->
            val t = JSONObject.quote(tipus)
            runOnUiThread { web.evaluateJavascript("window.teleAvis && window.teleAvis($t, $json)", null) }
        }
    }

    inner class Pont {
        /** Informe de la tele: la pàgina apunta un error que ha vist ella (un canal, la música...). */
        @JavascriptInterface
        fun informe(lloc: String, text: String) { Informe.apunta(lloc.take(20), text.take(400)) }

        /** La pàgina diu si és a Proves: aleshores el ratolí té el botó dret com a Enrere a totes les pantalles. */
        @JavascriptInterface
        fun modeRatoli(si: Boolean) { Ratoli.actiu = si }

        /** Proves: la caseta al costat de l'Enrere del navegador i del reproductor (la principal encara no la té). */
        @JavascriptInterface
        fun casetaRatoli(si: Boolean) { Ratoli.caseta = si }

        /** Proves: amb la sessió de la Maite, el cor del navegador desa la pàgina a les receptes; amb les altres, a les webs. */
        @JavascriptInterface
        fun corReceptes(si: Boolean) { Ratoli.corRecepta = si }

        /** Proves: la fletxa, la caseta i el cor del navegador fan una botonera que es desplega amb el ratolí a sobre. */
        @JavascriptInterface
        fun botoneraRatoli(si: Boolean) { Ratoli.botonera = si }

        /** Còpia al mòbil: engega el servidor de casa amb les dades i torna l'adreça i el codi QR. */
        @JavascriptInterface
        fun copiaEngega(json: String): String {
            copiaDades = try {
                JSONObject().put("app", "maite TV").put("data", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date()))
                    .put("web", JSONObject(json)).toString(2)
            } catch (e: Exception) { return "" }
            return copiaMobil.engega()
        }

        @JavascriptInterface
        fun copiaAtura() { copiaMobil.atura() }

        /** Espai personal: {"registrat", "obert", "radar"} de la sessió. */
        @JavascriptInterface
        fun personalEstat(s: String): String = personal.estat(s)

        /** Espai personal: engega la pàgina del mòbil i torna {"url", "qr"}. */
        @JavascriptInterface
        fun personalEngega(s: String, nom: String): String = personal.engega(s, nom)

        @JavascriptInterface
        fun personalAtura() { personal.atura() }

        @JavascriptInterface
        fun personalBloqueja(s: String) { personal.bloqueja(s) }

        @JavascriptInterface
        fun personalTreuRadar(s: String) { personal.treuRadar(s) }

        /** Ofertes del Radar de la sessió: les torna amb window.textRemot("radar:<sessio>", text). */
        @JavascriptInterface
        fun personalRadar(s: String, nou: Boolean) {
            Thread { enviaText("radar:$s", personal.radar(s, nou)) }.start()
        }

        /** «M'interessa» d'una oferta: la resposta arriba amb window.textRemot("radarm:<sessio>", text). */
        @JavascriptInterface
        fun personalMarca(s: String, modul: String, codi: String, pers: String, id: String, decisio: String) {
            Thread { enviaText("radarm:$s", personal.marca(s, modul, codi, pers, id, decisio)) }.start()
        }

        /** Codi QR d'un text (per continuar una oferta al mòbil). */
        @JavascriptInterface
        fun codiQr(text: String): String = try { Personal.qr(text, 300) } catch (e: Exception) { "" }

        @JavascriptInterface
        fun copiaAmbFotos(si: Boolean) { copiaMobil.ambFotos = si }

        /** Fotos del llibre guardades a la tele (enviades des del mòbil): {"nom-recepta": "file:///...jpg?t=..."}. */
        @JavascriptInterface
        fun fotosLlibre(): String {
            val o = JSONObject()
            File(filesDir, "llibre").listFiles()?.filter { it.name.endsWith(".jpg") }?.forEach {
                o.put(it.name.removeSuffix(".jpg"), "file://" + it.absolutePath + "#t" + it.lastModified())
            }
            return o.toString()
        }

        /** Carrusel de receptes: mentre és obert, la pantalla no s'apaga (ni estalvi de pantalla del Fire TV,
         *  ni repòs, i per tant tampoc s'apaga la tele per l'HDMI). */
        @JavascriptInterface
        fun despert(si: Boolean) {
            runOnUiThread {
                if (si) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        /** Tele LG: connecta (i busca-la si cal). */
        @JavascriptInterface
        fun teleConnecta(cerca: Boolean) { tele.connecta(cerca) }

        /** Tele LG: ordre ssap (sense el prefix ssap://); la resposta arriba a window.teleAvis("resposta", ...). */
        @JavascriptInterface
        fun teleOrdre(uri: String, payload: String, id: String) { tele.ordre(uri, payload, id) }

        /** Receptes que m'agraden (adreces), perquè el navegador sàpiga si el cor és ple o buit. */
        @JavascriptInterface
        fun desaAgradades(json: String) {
            getSharedPreferences("webs", Context.MODE_PRIVATE).edit().putString("agradades", json).apply()
        }

        /** Webs desades des del navegador (botó ☰); les torna i les esborra de la cua. */
        @JavascriptInterface
        fun websPendents(): String {
            val prefs = getSharedPreferences("webs", Context.MODE_PRIVATE)
            val t = prefs.getString("pendents", "[]") ?: "[]"
            prefs.edit().remove("pendents").apply()
            return t
        }

        /** Tele LG: connecta a una adreça escrita a mà. */
        @JavascriptInterface
        fun teleConnectaIp(ip: String) { tele.connectaIp(ip) }

        /** Tele LG: adreça desada (o buida). */
        @JavascriptInterface
        fun teleIp(): String = tele.ip ?: ""

        /** Tele LG: oblida l'adreça i l'aparellament. */
        @JavascriptInterface
        fun teleOblida() { tele.oblida() }
        /** Apaga la tele (el botó d'apagar de maite TV, pensat per al ratolí). */
        @JavascriptInterface
        fun teleApaga() { tele.apaga() }
        /** Engega la tele per la xarxa (si s'ha pogut desar la seva adreça física). */
        @JavascriptInterface
        fun teleEngega(): Boolean { TeleLG.desperta(this@MainActivity, true); return getSharedPreferences("tele", Context.MODE_PRIVATE).getString("mac", null) != null }


        /** Configuració en text JSON: la del dispositiu si és vàlida, si no la de l'APK. */
        @JavascriptInterface
        fun config(): String {
            val f = fitxerConfig()
            if (f != null && f.isFile) {
                try {
                    val text = f.readText(Charsets.UTF_8)
                    JSONObject(text) // comprova que és JSON vàlid
                    return text
                } catch (e: Exception) {
                    avisa("config.json del dispositiu no és vàlid; faig servir el de l'APK")
                }
            }
            return configPerDefecte()
        }

        /** D'on ve la configuració i on cal deixar-la per canviar-la. */
        @JavascriptInterface
        fun origenConfig(): String {
            val f = fitxerConfig()
            val o = JSONObject()
            o.put("ruta", f?.absolutePath ?: "")
            o.put("existeix", f?.isFile == true)
            val info = packageManager.getPackageInfo(packageName, 0)
            o.put("versio", info.versionName + " (compilació " + info.versionCode + ")")
            return o.toString()
        }

        /** Obre la primera aplicació instal·lada de la llista (JSON array de paquets). */
        @JavascriptInterface
        fun obreApp(paquetsJson: String): Boolean {
            val llista = JSONArray(paquetsJson)
            for (i in 0 until llista.length()) {
                if (obrePaquet(llista.getString(i))) return true
            }
            avisa("Aquesta aplicació no està instal·lada")
            return false
        }

        /** Paquet de Spotify instal·lat, o "" si no n'hi ha. */
        @JavascriptInterface
        fun spotify(): String = Musica.paquet(this@MainActivity) ?: ""

        /** Sona música ara mateix (Spotify o una altra aplicació)? */
        @JavascriptInterface
        fun musicaSona(): Boolean = Musica.sona(this@MainActivity)

        /** Proves: obre un canal en directe amb el reproductor propi (el so demana sortir per la tele). */
        @JavascriptInterface
        fun obreCanalNatiu(url: String, nom: String): Boolean = try {
            startActivity(Intent(this@MainActivity, ReproductorActivity::class.java)
                .putExtra(ReproductorActivity.EXTRA_URL, url).putExtra(ReproductorActivity.EXTRA_NOM, nom)); true
        } catch (e: Exception) { false }

        /** Proves: el reproductor propi amb tota la llista de canals, perquè amunt i avall hi canviïn de canal. */
        @JavascriptInterface
        fun obreCanalNatiu2(llista: String, i: Int): Boolean = try {
            startActivity(Intent(this@MainActivity, ReproductorActivity::class.java)
                .putExtra(ReproductorActivity.EXTRA_LLISTA, llista).putExtra(ReproductorActivity.EXTRA_I, i)); true
        } catch (e: Exception) { false }

        /** La música acaba de rebre l'ordre de tornar a sonar (encara pot no sonar). */
        @JavascriptInterface
        fun musicaRecent(): Boolean = Musica.recent()

        @JavascriptInterface
        fun musicaPausa() { Musica.tecla(this@MainActivity, KeyEvent.KEYCODE_MEDIA_PAUSE) }

        @JavascriptInterface
        fun musicaPlay() { Musica.tecla(this@MainActivity, KeyEvent.KEYCODE_MEDIA_PLAY) }

        /** Obre Spotify perquè hi triïs la cançó; quan ja sona, maite TV torna sola al davant. */
        @JavascriptInterface
        fun spotifyObre(): Boolean {
            val pq = Musica.paquet(this@MainActivity) ?: run { avisa("Spotify no està instal·lat"); return false }
            if (!obrePaquet(pq)) return false
            Musica.vigilaITorna(this@MainActivity); return true
        }

        /** Si la música ha de tornar a sonar en sortir d'un canal o d'un vídeo. */
        @JavascriptInterface
        fun posaReprenMusica(si: Boolean) {
            getSharedPreferences("ajustos", Context.MODE_PRIVATE).edit().putBoolean("musica_repren", si).apply()
        }

        /** Obre una llista de Spotify i la fa sonar; si sona, maite TV torna al davant. */
        @JavascriptInterface
        fun spotifyEngega(uri: String): Boolean {
            val pq = Musica.paquet(this@MainActivity) ?: run { avisa("Spotify no està instal·lat"); return false }
            val ok = try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(pq).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
            } catch (e: Exception) { obrePaquet(pq) }
            if (!ok) return false
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            h.postDelayed({ if (!Musica.sona(this@MainActivity)) Musica.tecla(this@MainActivity, KeyEvent.KEYCODE_MEDIA_PLAY) }, 6000)
            Musica.vigilaITorna(this@MainActivity)
            return true
        }

        /** Obre un enllaç dins del navegador propi del launcher. */
        @JavascriptInterface
        fun obreWebPropi(url: String): Boolean = obreWebMode(url, "")

        /** Com obreWebPropi; amb mode "tv" fa servir la versió de YouTube per a televisors. */
        @JavascriptInterface
        fun obreWebMode(url: String, mode: String): Boolean {
            return try {
                startActivity(Intent(this@MainActivity, NavegadorActivity::class.java)
                    .putExtra(NavegadorActivity.EXTRA_URL, url)
                    .putExtra(NavegadorActivity.EXTRA_MODE, mode))
                true
            } catch (e: Exception) {
                avisa("No puc obrir la pàgina"); false
            }
        }

        /** Obre un enllaç amb Silk; si no hi és, amb qualsevol navegador. */
        @JavascriptInterface
        fun obreWeb(url: String): Boolean {
            val uri = Uri.parse(url)
            val silk = Intent(Intent.ACTION_VIEW, uri).setPackage("com.amazon.cloud9")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(silk); return true
            } catch (e: ActivityNotFoundException) {
                // continua
            }
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
            } catch (e: Exception) {
                avisa("No hi ha cap navegador instal·lat (cal Silk)")
                false
            }
        }

        /** Obrir Cuina sola en encendre la tele: si està activat. */
        @JavascriptInterface
        fun obreEnEncendre(): Boolean = ServeiEncesa.actiu(this@MainActivity)

        /** Activa o apaga que Cuina s'obri sola en encendre la tele. */
        @JavascriptInterface
        fun posaObreEnEncendre(actiu: Boolean) {
            getSharedPreferences(ServeiEncesa.PREFS, Context.MODE_PRIVATE).edit().putBoolean(ServeiEncesa.CLAU, actiu).apply()
            if (actiu) ServeiEncesa.engega(this@MainActivity) else ServeiEncesa.atura(this@MainActivity)
        }

        /** Ajustos del Fire TV. */
        @JavascriptInterface
        fun obreAjustos(): Boolean {
            for (p in listOf("com.amazon.tv.settings.v2", "com.amazon.tv.settings")) {
                if (obrePaquet(p)) return true
            }
            return try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
            } catch (e: Exception) {
                avisa("No puc obrir els ajustos"); false
            }
        }

        /** Llista d'aplicacions que es poden obrir: [{nom, paquet}], ordenada per nom. */
        @JavascriptInterface
        fun apps(): String {
            val pm = packageManager
            val vistos = HashSet<String>()
            val sortida = ArrayList<Pair<String, String>>()
            for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
                for (ri in pm.queryIntentActivities(intent, 0)) {
                    val p = ri.activityInfo.packageName
                    if (p == packageName || !vistos.add(p)) continue
                    sortida.add(Pair(ri.loadLabel(pm).toString(), p))
                }
            }
            sortida.sortBy { it.first.lowercase() }
            val arr = JSONArray()
            for ((nom, p) in sortida) arr.put(JSONObject().put("nom", nom).put("paquet", p))
            return arr.toString()
        }

        @JavascriptInterface
        fun estaInstallat(paquet: String): Boolean = installat(paquet)

        /** Icona d'una aplicació instal·lada (rètol apaïsat si en té), com a imatge PNG en base64. */
        @JavascriptInterface
        fun iconaApp(paquet: String): String {
            return try {
                val pm = packageManager
                val info = pm.getApplicationInfo(paquet, 0)
                val d = info.loadBanner(pm) ?: info.loadIcon(pm)
                val w = if (d.intrinsicWidth > 0) minOf(d.intrinsicWidth, 320) else 160
                val h = if (d.intrinsicHeight > 0) (w * d.intrinsicHeight / maxOf(d.intrinsicWidth, 1)) else 160
                val bmp = Bitmap.createBitmap(w, maxOf(h, 1), Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp); d.setBounds(0, 0, c.width, c.height); d.draw(c)
                val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } catch (e: Exception) { "" }
        }

        /** Còpia de les preferències fora de l'aplicació, perquè no es perdin si es desinstal·la Cuina. */
        @JavascriptInterface
        fun desaPrefs(json: String) {
            runOnUiThread {
                if (!potEscriure()) { demanaPermis(); return@runOnUiThread }
                try {
                    val tele = getSharedPreferences("tele", Context.MODE_PRIVATE)
                    val tot = JSONObject().put("web", JSONObject(json))
                        .put("tele", JSONObject().put("ip", tele.getString("ip", null) ?: "").put("clau", tele.getString("clau", null) ?: ""))
                    fitxerPrefs().apply { parentFile?.mkdirs() }.writeText(tot.toString())
                } catch (e: Exception) { }
            }
        }

        /** Torna la còpia desada (les preferències de la pàgina) i recupera les de la tele; buit si no n'hi ha. */
        @JavascriptInterface
        fun llegeixPrefs(): String {
            return try {
                val f = fitxerPrefs()
                if (!potLlegir() || !f.exists()) return ""
                val tot = JSONObject(f.readText())
                val tele = getSharedPreferences("tele", Context.MODE_PRIVATE)
                tot.optJSONObject("tele")?.let { t ->
                    if (tele.getString("ip", null) == null && t.optString("ip").isNotEmpty()) {
                        tele.edit().putString("ip", t.optString("ip")).putString("clau", t.optString("clau").ifEmpty { null }).apply()
                    }
                }
                tot.optJSONObject("web")?.toString() ?: ""
            } catch (e: Exception) { "" }
        }

        /** Mostra el teclat de pantalla del Fire TV (el camp ja té el focus a la pàgina). */
        @JavascriptInterface
        fun mostraTeclat() {
            runOnUiThread {
                web.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                @Suppress("DEPRECATION")
                imm.showSoftInput(web, InputMethodManager.SHOW_FORCED)
            }
        }

        /** Com mostraTeclat, però el torna a demanar al cap d'una estona, per si el WebView l'ha tancat tot sol. */
        @JavascriptInterface
        fun mostraTeclatFort() {
            runOnUiThread {
                web.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                @Suppress("DEPRECATION")
                imm.showSoftInput(web, InputMethodManager.SHOW_FORCED)
                for (t in longArrayOf(400L, 1000L)) web.postDelayed({
                    web.evaluateJavascript("(function(){var a=document.activeElement;return !!(a&&a.tagName==='INPUT');})()") { r ->
                        @Suppress("DEPRECATION")
                        if (r == "true") imm.showSoftInput(web, InputMethodManager.SHOW_FORCED)
                    }
                }, t)
            }
        }

        /** Amaga el teclat de pantalla. */
        @JavascriptInterface
        fun amagaTeclat() {
            runOnUiThread {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(web.windowToken, 0)
            }
        }

        /** Cerca a YouTube, a la versió web per a televisors dins del launcher. */
        @JavascriptInterface
        fun cercaYoutube(text: String, paquetsJson: String): Boolean =
            obreWebMode("https://www.youtube.com/tv#/search?q=" + Uri.encode(text), "tv")

        /** Número de compilació d'aquesta instal·lació (versionCode). */
        @JavascriptInterface
        fun codiVersio(): Int = packageManager.getPackageInfo(packageName, 0).versionCode

        /**
         * Consulta versio.json a l'adreça fixa. Respon a la pàgina amb
         * window.versioRemota(json) o window.versioRemota(null) si falla.
         */
        @JavascriptInterface
        fun comprovaVersio(url: String) {
            Thread {
                val text = try {
                    val c = URL(url + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
                    c.connectTimeout = 8000; c.readTimeout = 8000
                    c.setRequestProperty("Cache-Control", "no-cache")
                    c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.also { c.disconnect() }
                } catch (e: Exception) { null }
                val arg = if (text != null) JSONObject.quote(text) else "null"
                runOnUiThread { web.evaluateJavascript("window.versioRemota && window.versioRemota($arg)", null) }
            }.start()
        }

        /**
         * Receptes amb memòria cau en un fitxer de l'aplicació (la memòria del navegador no hi cap):
         * primer torna de seguida la còpia guardada i després pregunta a GitHub si n'hi ha de noves
         * (If-None-Match / If-Modified-Since). Només les torna a enviar si han canviat.
         * Les rep window.textRemot("receptes", text); text = null si no n'hi ha cap ni s'han pogut baixar.
         */
        @JavascriptInterface
        fun baixaReceptes(url: String) {
            Thread {
                val fit = File(filesDir, "receptes.json")
                val marca = File(filesDir, "receptes.marca")
                val cau = try { if (fit.exists()) fit.readText(Charsets.UTF_8) else null } catch (e: Exception) { null }
                if (cau != null) enviaText("receptes", cau)
                try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 30000; c.useCaches = false
                    if (cau != null && marca.exists()) {
                        val m = marca.readText().split("\n")
                        if (m.isNotEmpty() && m[0].isNotBlank()) c.setRequestProperty("If-None-Match", m[0])
                        if (m.size > 1 && m[1].isNotBlank()) c.setRequestProperty("If-Modified-Since", m[1])
                    }
                    val codi = c.responseCode
                    if (codi == 200) {
                        val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        if (text.trimStart().startsWith("{") && text != cau) {
                            val tmp = File(filesDir, "receptes.json.tmp")
                            tmp.writeText(text, Charsets.UTF_8)
                            if (!tmp.renameTo(fit)) { fit.writeText(text, Charsets.UTF_8); tmp.delete() }
                            enviaText("receptes", text)
                        }
                        marca.writeText((c.getHeaderField("ETag") ?: "") + "\n" + (c.getHeaderField("Last-Modified") ?: ""))
                    } else if (codi != 304 && cau == null) enviaText("receptes", null)
                    c.disconnect()
                } catch (e: Exception) { if (cau == null) enviaText("receptes", null) }
            }.start()
        }

        private fun enviaText(clau: String, text: String?) {
            val arg = if (text != null) JSONObject.quote(text) else "null"
            val cl = JSONObject.quote(clau)
            runOnUiThread { web.evaluateJavascript("window.textRemot && window.textRemot($cl, $arg)", null) }
        }

        /** Com baixaText, però amb el User-Agent que es demana (el cercador de notícies dona una pàgina web en lloc del RSS si no). */
        /** Proves: vídeos de YouTube d'un tema o d'un canal (@nom), ja filtrats (sense curts ni directes). Vegeu Videos.kt. */
        @JavascriptInterface
        fun baixaVideos(que: String, clau: String) {
            Thread {
                val res = Videos.busca(que)
                val arg = if (res != null) JSONObject.quote(res) else "null"
                val cl = JSONObject.quote(clau)
                runOnUiThread { web.evaluateJavascript("window.textRemot && window.textRemot($cl, $arg)", null) }
            }.start()
        }

        /** Proves: mira un vídeo de YouTube al reproductor net (sense recomanacions); si no es deixa, a YouTube per a teles. */
        @JavascriptInterface
        fun obreVideo(id: String): Boolean {
            if (!Regex("^[\\w-]{11}$").matches(id)) return false
            return obreWebMode("https://jbertranr.github.io/launcher_firetv/video.html?v=" + id, "video")
        }

        /** Proves: el mateix, però començant pel segon t (el vídeo que ja sonava a l'inici continua en gran). */
        @JavascriptInterface
        fun obreVideoDes(id: String, t: Int): Boolean {
            if (!Regex("^[\\w-]{11}$").matches(id)) return false
            return obreWebMode("https://jbertranr.github.io/launcher_firetv/video.html?v=" + id + "&t=" + maxOf(0, t), "video")
        }

        @JavascriptInterface
        fun baixaTextUA(url: String, clau: String, ua: String) {
            Thread {
                val text = try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 20000
                    c.setRequestProperty("User-Agent", ua)
                    c.setRequestProperty("Accept-Language", "ca,es;q=0.8,en;q=0.5")
                    c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.also { c.disconnect() }
                } catch (e: Exception) { null }
                val arg = if (text != null) JSONObject.quote(text) else "null"
                val cl = JSONObject.quote(clau)
                runOnUiThread { web.evaluateJavascript("window.textRemot && window.textRemot($cl, $arg)", null) }
            }.start()
        }

        /**
         * Baixa un text (per exemple el recull de receptes) i el torna amb
         * window.textRemot(clau, text); text = null si no s'ha pogut baixar.
         */
        @JavascriptInterface
        fun baixaText(url: String, clau: String) {
            Thread {
                val text = try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 20000
                    c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.also { c.disconnect() }
                } catch (e: Exception) { null }
                val arg = if (text != null) JSONObject.quote(text) else "null"
                val cl = JSONObject.quote(clau)
                runOnUiThread { web.evaluateJavascript("window.textRemot && window.textRemot($cl, $arg)", null) }
            }.start()
        }

        /**
         * Baixa l'APK i obre l'instal·lador del Fire TV. Informa del progrés amb
         * window.progresActualitzacio(percentatge) i dels errors amb
         * window.errorActualitzacio(text).
         */
        @JavascriptInterface
        fun actualitza(url: String) {
            Thread {
                // Fins a 3 intents: el primer cop la connexió pot tardar a despertar i tallar-se
                var fet = false
                for (prova in 1..3) {
                try {
                    val dir = getExternalFilesDir(null) ?: filesDir
                    dir.mkdirs()
                    val desti = File(dir, ProveidorApk.NOM)
                    val c = URL(url + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    c.instanceFollowRedirects = true
                    if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
                    val total = c.contentLength.toLong()
                    var llegit = 0L; var ultim = -1
                    c.inputStream.use { ent ->
                        desti.outputStream().use { sort ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = ent.read(buf); if (n < 0) break
                                sort.write(buf, 0, n); llegit += n
                                if (total > 0) {
                                    val pc = (llegit * 100 / total).toInt()
                                    if (pc != ultim) {
                                        ultim = pc
                                        runOnUiThread { web.evaluateJavascript("window.progresActualitzacio && window.progresActualitzacio($pc)", null) }
                                    }
                                }
                            }
                        }
                    }
                    c.disconnect()
                    if (total > 0 && llegit < total) throw java.io.IOException("Baixada incompleta")
                    fet = true
                    runOnUiThread { instalaApk() }
                    break
                } catch (e: Exception) {
                    if (prova < 3) { try { Thread.sleep(2000L * prova) } catch (ie: InterruptedException) {} }
                }
                }
                if (!fet) {
                    Informe.apunta("actualitzacio", "No s'ha pogut baixar la versió nova (3 intents)")
                    val msg = JSONObject.quote("No s'ha pogut baixar la versió nova")
                    runOnUiThread { web.evaluateJavascript("window.errorActualitzacio && window.errorActualitzacio($msg)", null) }
                }
            }.start()
        }
    }

    private fun instalaApk() {
        val uri = Uri.parse("content://cat.llar.launcher.apk/" + ProveidorApk.NOM)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(i)
        } catch (e: Exception) {
            Informe.apunta("actualitzacio", "No s'ha pogut obrir l'instal·lador: " + e.javaClass.simpleName)
            avisa("No puc obrir l'instal·lador")
        }
    }
}
