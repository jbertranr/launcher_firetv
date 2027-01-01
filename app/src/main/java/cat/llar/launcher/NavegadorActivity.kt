package cat.llar.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.TextView

/**
 * Navegador propi del launcher: pantalla completa, sense condicions d'ús ni
 * finestres de Silk. Amb el comandament:
 *   - fletxes: mouen un punter per la pantalla (a les vores, desplacen la pàgina)
 *   - OK: fa clic on és el punter (en un camp de text, obre el teclat)
 *   - avançar / retrocedir: una pàgina avall o amunt
 * YouTube (mode "tv") i les pàgines pròpies es mouen amb les fletxes com sempre.
 *   - Enrere: pàgina anterior; a la primera, torna al launcher
 */
/** Desplaça l'element desplaçable que hi ha sota el punter (o la pàgina sencera). */
private const val DESPLACA = """
(function(fx, fy, dx, dy){
  var x = fx * innerWidth, y = fy * innerHeight, e = document.elementFromPoint(x, y);
  var px = dx * innerWidth * 0.12, py = dy * innerHeight * 0.12;
  while (e && e !== document.body && e !== document.documentElement) {
    var st = getComputedStyle(e);
    var potY = dy && /(auto|scroll)/.test(st.overflowY) && e.scrollHeight > e.clientHeight + 2;
    var potX = dx && /(auto|scroll)/.test(st.overflowX) && e.scrollWidth > e.clientWidth + 2;
    if (potY || potX) {
      var y0 = e.scrollTop, x0 = e.scrollLeft; e.scrollBy(px, py);
      if (e.scrollTop !== y0 || e.scrollLeft !== x0) return 1;
    }
    e = e.parentElement;
  }
  window.scrollBy(px, py); return 0;
})
"""

/** Si l'element actiu és un camp on s'escriu, el recorda, el deixa i en torna el text. */
private const val ES_CAMP = """
(function(){
  var e = document.activeElement; if (!e) return '';
  var camp = e.isContentEditable || e.tagName === 'TEXTAREA' ||
    (e.tagName === 'INPUT' && !/^(button|submit|reset|checkbox|radio|range|color|file|image|hidden)$/i.test(e.type || 'text'));
  if (!camp) return '';
  window.__cuinaCamp = e;
  var v = e.isContentEditable ? e.innerText : e.value;
  try { e.blur(); } catch(x) {}
  return JSON.stringify({v: v || '', p: e.getAttribute('placeholder') || e.getAttribute('aria-label') || e.getAttribute('title') || '', t: e.type || ''});
})()
"""

/** Posa el text al camp recordat i, si cal, l'envia (com prémer Retorn). */
private const val POSA_TEXT = """
(function(t, envia){
  var e = window.__cuinaCamp; if (!e) return;
  if (e.isContentEditable) { e.innerText = t; }
  else {
    var proto = e.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    if (d && d.set) d.set.call(e, t); else e.value = t;
  }
  e.dispatchEvent(new Event('input', {bubbles: true}));
  e.dispatchEvent(new Event('change', {bubbles: true}));
  if (!envia) return;
  var on = location.href;
  ['keydown', 'keypress', 'keyup'].forEach(function(n){
    e.dispatchEvent(new KeyboardEvent(n, {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true}));
  });
  var f = e.form || (e.closest && e.closest('form'));
  if (f) setTimeout(function(){
    if (location.href !== on) return;
    if (f.requestSubmit) f.requestSubmit(); else f.submit();
  }, 300);
})
"""

/** Punter de ratolí dibuixat damunt de la pàgina. */
private class Punter(ctx: Context) : View(ctx) {
    private val ple = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val vora = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#101418"); style = Paint.Style.STROKE; strokeWidth = 3.5f; strokeJoin = Paint.Join.ROUND }
    private val cami = Path()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val k = w / 26f
        cami.reset()
        cami.moveTo(2 * k, 2 * k); cami.lineTo(2 * k, 30 * k); cami.lineTo(9 * k, 23 * k)
        cami.lineTo(14 * k, 34 * k); cami.lineTo(19 * k, 32 * k); cami.lineTo(14 * k, 21 * k)
        cami.lineTo(23 * k, 21 * k); cami.close()
    }
    override fun onDraw(c: Canvas) { c.drawPath(cami, ple); c.drawPath(cami, vora) }
}

class NavegadorActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
        /** "tv": YouTube en versió per a televisors (es mou amb el comandament). */
        const val EXTRA_MODE = "mode"
        const val UA_TV = "Mozilla/5.0 (Linux; Tizen 2.3) AppleWebKit/538.1 (KHTML, like Gecko)Version/2.3 TV Safari/538.1"
    }

    private var modeTv = false
    /** Proves: un vídeo triat (vídeos per persona), al reproductor net de video.html */
    private var modeVideo = false
    private var pantallaCompleta: View? = null
    private lateinit var clientCrom: WebChromeClient

    private lateinit var web: WebView
    private lateinit var barra: TextView
    private lateinit var punter: Punter
    private lateinit var arrel: FrameLayout
    private var ambMarge = false
    private var ambPunter = false
    private var px = 0f
    private lateinit var quadre: LinearLayout
    private lateinit var escriu: EditText
    private lateinit var etiqueta: TextView
    private var py = 0f
    /** Sonava música (Spotify) abans d'obrir aquesta pantalla? En sortir, la tornem a engegar. */
    private var musicaAbans = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        musicaAbans = Musica.sona(this)
        // Ve del reproductor propi, que ja havia aturat la música: en tancar, s'ha de tornar a engegar
        val musicaJaAturada = intent.getBooleanExtra(ReproductorActivity.EXTRA_MUSICA, false)
        arrel = FrameLayout(this)
        arrel.setBackgroundColor(Color.parseColor("#101418"))

        modeTv = intent.getStringExtra(EXTRA_MODE) == "tv"
        modeVideo = intent.getStringExtra(EXTRA_MODE) == "video"
        // Un canal o YouTube en gran: la música de fons s'atura i, en tancar, torna a sonar la mateixa cançó
        val ambSo = modeTv || modeVideo || (intent.getStringExtra(EXTRA_URL) ?: "").startsWith("file:///android_asset/")
        // Proves: mai dues coses alhora, la música s'atura sempre (en sortir torna només si està triat)
        val proves = (intent.getStringExtra(EXTRA_URL) ?: "").contains("proves=1")
        if (musicaAbans && ambSo && (proves || Musica.repren(this))) Musica.tecla(this, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
        if (!ambSo) musicaAbans = false
        if (musicaJaAturada) musicaAbans = true

        // Rebutja les galetes no essencials de Google i YouTube perquè no surti
        // la finestra de consentiment (que no es pot fer servir amb el comandament).
        val galetes = CookieManager.getInstance()
        galetes.setAcceptCookie(true)
        for (d in listOf("https://www.youtube.com", "https://m.youtube.com", "https://www.google.com", "https://consent.youtube.com", "https://consent.google.com")) {
            val domini = if (d.contains("youtube")) ".youtube.com" else ".google.com"
            galetes.setCookie(d, "SOCS=CAI; Domain=$domini; Path=/; Secure")
        }
        galetes.flush()

        web = object : WebView(this) {
            override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): android.view.PointerIcon? =
                Ratoli.punter(context) ?: super.onResolvePointerIcon(event, pointerIndex)
        }
        web.settings.javaScriptEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        if (modeTv) web.settings.userAgentString = UA_TV
        web.settings.domStorageEnabled = true
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        // Pàgines pròpies (reproductor de canals): poden baixar vídeo d'internet i no s'apaga la pantalla
        val propia = (intent.getStringExtra(EXTRA_URL) ?: "").startsWith("file:///android_asset/")
        if (propia) {
            @Suppress("DEPRECATION")
            web.settings.allowUniversalAccessFromFileURLs = true
            web.settings.allowFileAccess = true
            web.keepScreenOn = true
        } else if (!modeTv && !modeVideo) web.settings.textZoom = lletra()
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        clientCrom = object : WebChromeClient() {
            // Informe de la tele: errors de les pàgines pròpies (tele.html, el reproductor de vídeos), no de les webs de fora
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                val font = m.sourceId() ?: ""
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR &&
                    (font.startsWith("file:///android_asset/") || font.startsWith("https://jbertranr.github.io/launcher_firetv/")))
                    Informe.apunta("pantalla", font.substringAfterLast('/').substringBefore('?') + ": " + m.message().take(300) + " (línia " + m.lineNumber() + ")")
                return super.onConsoleMessage(m)
            }
            // Vídeo a pantalla completa
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                pantallaCompleta = view
                arrel.setPadding(0, 0, 0, 0) // el vídeo a pantalla completa, sense marge
                (web.parent as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
            }
            override fun onHideCustomView() {
                pantallaCompleta?.let { (web.parent as FrameLayout).removeView(it) }
                pantallaCompleta = null
                posaMarge()
            }
        }
        web.webChromeClient = clientCrom
        web.webViewClient = object : WebViewClient() {
            // Tot s'obre dins d'aquesta mateixa pantalla
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val esquema = req.url.scheme ?: ""
                // Proves: el canal següent va amb el reproductor propi (tele.html hi passa la llista i el volum)
                if (esquema == "maitetv" && req.url.host == "natiu") {
                    try {
                        startActivity(Intent(this@NavegadorActivity, ReproductorActivity::class.java)
                            .putExtra(ReproductorActivity.EXTRA_LLISTA, req.url.getQueryParameter("l") ?: "[]")
                            .putExtra(ReproductorActivity.EXTRA_I, (req.url.getQueryParameter("i") ?: "0").toIntOrNull() ?: 0)
                            .putExtra(ReproductorActivity.EXTRA_MUSICA, musicaAbans))
                        musicaAbans = false // ara se n'encarrega el reproductor
                        finish()
                    } catch (e: Exception) {}
                    return true
                }
                // Proves, vídeos: en acabar es torna a maite TV; si el vídeo no es deixa veure fora de YouTube, YouTube per a teles
                if (esquema == "maitetv" && req.url.host == "tanca") { finish(); return true }
                if (esquema == "maitetv" && req.url.host == "youtube") {
                    val v = req.url.getQueryParameter("v") ?: ""
                    if (Regex("^[\\w-]{11}$").matches(v)) try {
                        startActivity(Intent(this@NavegadorActivity, NavegadorActivity::class.java)
                            .putExtra(EXTRA_URL, "https://www.youtube.com/tv#/watch?v=" + v).putExtra(EXTRA_MODE, "tv")
                            .putExtra(ReproductorActivity.EXTRA_MUSICA, musicaAbans))
                        musicaAbans = false
                    } catch (e: Exception) {}
                    finish(); return true
                }
                if (modeVideo && req.isForMainFrame) return true   // dins del reproductor net no s'obre cap altra pàgina (ni el logo de YouTube)
                return !(esquema == "http" || esquema == "https")
            }
            // Informe de la tele: una pàgina que no carrega (només el domini, no l'adreça sencera)
            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                if (req.isForMainFrame) Informe.apunta("web", "No carrega " + Informe.domini(req.url.toString()) + ": " + err.description)
            }
            override fun onPageFinished(view: WebView, url: String) {
                barra.visibility = if (modeTv || modeVideo || url.startsWith("file:")) View.GONE else View.VISIBLE
                barra.text = if (ambPunter) "Fletxes: punter   ·   OK: clic   ·   ☰: desar   ·   Enrere: tornar"
                             else "Fletxes: moure's   ·   OK: obrir   ·   Enrere: tornar"
                // Abans s'hi treien les finestres emergents (galetes, condicions), però amb el punter ja es poden
                // respondre, i treure-les deixava el vel gris de fons tapant la pàgina (Didomi a Cuina.cat).
                // La barra d'ajuda s'amaga sola perquè no tapi botons de la cantonada.
                barra.removeCallbacks(amagaBarra)
                if (barra.visibility == View.VISIBLE) barra.postDelayed(amagaBarra, 8000)
            }
        }
        arrel.addView(web, FrameLayout.LayoutParams(-1, -1))

        barra = TextView(this)
        barra.setTextColor(Color.parseColor("#eef1f4"))
        barra.setBackgroundColor(Color.parseColor("#cc101418"))
        barra.textSize = 13f
        barra.setPadding(24, 10, 24, 10)
        barra.text = "Carregant..."
        arrel.addView(barra, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))

        // Punter per a les webs normals (Google, receptes, les meves webs...)
        ambPunter = !modeTv && !modeVideo && !propia
        val mida = (resources.displayMetrics.density * 26).toInt()
        punter = Punter(this)
        punter.visibility = if (ambPunter) View.VISIBLE else View.GONE
        arrel.addView(punter, FrameLayout.LayoutParams(mida, (mida * 36) / 26))
        // Quadre propi per escriure (el teclat dins de la pàgina es tanca sol al Fire TV)
        val d = resources.displayMetrics.density
        quadre = LinearLayout(this)
        quadre.orientation = LinearLayout.VERTICAL
        quadre.setBackgroundColor(Color.parseColor("#f0101418"))
        quadre.setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (16 * d).toInt())
        etiqueta = TextView(this)
        etiqueta.setTextColor(Color.parseColor("#aab4c0"))
        etiqueta.textSize = 14f
        quadre.addView(etiqueta)
        escriu = EditText(this)
        escriu.setTextColor(Color.WHITE)
        escriu.textSize = 22f
        escriu.setSingleLine(true)
        escriu.inputType = InputType.TYPE_CLASS_TEXT
        escriu.imeOptions = EditorInfo.IME_ACTION_GO
        escriu.setOnEditorActionListener { _, _, _ -> acceptaText(); true }
        quadre.addView(escriu, LinearLayout.LayoutParams(-1, -2))
        quadre.visibility = View.GONE
        arrel.addView(quadre, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.7f).toInt(), -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (40 * d).toInt() })

        arrel.post {
            px = arrel.width / 2f; py = arrel.height / 3f
            colocaPunter()
        }

        setContentView(arrel)
        // Marge a les vores: algunes teles retallen la imatge (sobreexploració). No a YouTube ni a les pàgines pròpies.
        ambMarge = !modeTv && !modeVideo && !propia
        arrel.post { posaMarge() }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        web.loadUrl(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com/?hl=ca")
        web.requestFocus()
    }

    // Ratolí: botó dret = opcions de la pàgina (com el botó ☰: desar la recepta o la web); en moure'l surt el botó Enrere flotant
    private val ratoli = Ratoli.Vigilant { onKeyUp(KeyEvent.KEYCODE_MENU, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) }
    private var botoEnrere: Ratoli.BotoEnrere? = null
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = ratoli.tracta(ev) || super.dispatchTouchEvent(ev)
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ratoli.tracta(ev)) return true
        if (ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            if (botoEnrere == null && Ratoli.actiu) botoEnrere = Ratoli.BotoEnrere(this, arrel, { enrere() }, { Ratoli.anaInici(this) },
                { corDeLaBotonera() }, { (web.url ?: "").startsWith("http") && !modeTv && !modeVideo }, { corPle() })
            botoEnrere?.mou(ev)
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    // Avançar i retrocedir ràpid del comandament: una pàgina avall o amunt
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (quadre.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) tancaQuadre()
                return true
            }
            // Si aquestes tecles arriben aquí, el teclat ja s'ha tancat
            if (event.flags and KeyEvent.FLAG_SOFT_KEYBOARD == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
                    if (event.action == KeyEvent.ACTION_UP) acceptaText()
                    return true
                }
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (event.action == KeyEvent.ACTION_UP) obreTeclat()
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }
        if (ambPunter && pantallaCompleta == null && tractaPunter(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && !modeTv && !modeVideo) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { web.pageDown(false); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { web.pageUp(false); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private val amagaBarra = Runnable { barra.visibility = View.GONE }

    private fun colocaPunter() {
        punter.translationX = px - punter.width * 0.08f
        punter.translationY = py - punter.height * 0.06f
    }

    /** Fletxes mouen el punter (més ràpid si es mantenen premudes); OK fa clic. */
    private fun tractaPunter(ev: KeyEvent): Boolean {
        val dx = when (ev.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }
        val dy = when (ev.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        // Tecles que envia el teclat de la pantalla: van al camp de text, no al punter
        if (ev.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0) return false
        val ok = ev.keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        if (dx == 0 && dy == 0 && !ok) return false
        if (ok) {
            if (ev.action == KeyEvent.ACTION_UP) clic()
            return true
        }
        if (ev.action != KeyEvent.ACTION_DOWN) return true
        val w = web.width.toFloat(); val h = web.height.toFloat()
        if (w <= 0f || h <= 0f) return true
        val pas = (w / 96f) * (1f + minOf(ev.repeatCount, 12) * 0.5f)
        val nx = px + dx * pas; val ny = py + dy * pas
        val marge = 4f
        // A la vora: desplaça la pàgina en lloc de sortir de la pantalla
        if (nx < marge || nx > w - marge || ny < marge || ny > h - marge) {
            web.evaluateJavascript("$DESPLACA(${px / w}, ${py / h}, $dx, $dy)", null)
        }
        px = nx.coerceIn(marge, w - marge); py = ny.coerceIn(marge, h - marge)
        colocaPunter()
        return true
    }

    /** Toc a la posició del punter, com si es toqués la pantalla. */
    private fun clic() {
        val t = SystemClock.uptimeMillis()
        val baix = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, px, py, 0)
        val dalt = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, px, py, 0)
        baix.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        dalt.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        web.dispatchTouchEvent(baix); web.dispatchTouchEvent(dalt)
        baix.recycle(); dalt.recycle()
        // Si s'ha tocat un camp de text, obre el quadre propi per escriure-hi
        web.postDelayed({
            web.evaluateJavascript(ES_CAMP) { r ->
                val txt = try { JSONArray("[$r]").optString(0, "") } catch (e: Exception) { "" }
                if (txt.isNotEmpty()) {
                    val o = try { JSONObject(txt) } catch (e: Exception) { null }
                    if (o != null) obreQuadre(o.optString("v"), o.optString("p"))
                }
            }
        }, 250)
    }

    private fun imm() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun obreQuadre(valor: String, pista: String) {
        // La pàgina no pot recuperar el focus mentre s'escriu (tancaria el teclat)
        web.isFocusable = false
        web.isFocusableInTouchMode = false
        web.clearFocus()
        etiqueta.text = (if (pista.isNotBlank()) "$pista · " else "") + "Escriu i prem «Ves». Sense teclat: OK envia, amunt o avall el torna a obrir, Enrere cancel·la."
        escriu.setText(valor)
        escriu.setSelection(escriu.text.length)
        quadre.visibility = View.VISIBLE
        punter.visibility = View.GONE
        escriu.postDelayed({ obreTeclat() }, 150)
    }

    private fun obreTeclat() {
        escriu.requestFocus()
        @Suppress("DEPRECATION")
        imm().showSoftInput(escriu, InputMethodManager.SHOW_FORCED)
    }

    private fun acceptaText() {
        val t = escriu.text.toString()
        tancaQuadre()
        web.evaluateJavascript("$POSA_TEXT(${JSONObject.quote(t)}, true)", null)
    }

    private fun tancaQuadre() {
        imm().hideSoftInputFromWindow(escriu.windowToken, 0)
        escriu.clearFocus()
        quadre.visibility = View.GONE
        if (ambPunter) punter.visibility = View.VISIBLE
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.requestFocus()
    }

    private fun marge(): Int = getSharedPreferences("ajustos", Context.MODE_PRIVATE).getInt("marge", 2)

    private fun posaMarge() {
        val pc = if (ambMarge) marge() else 0
        val dm = resources.displayMetrics
        val mx = dm.widthPixels * pc / 100; val my = dm.heightPixels * pc / 100
        arrel.setPadding(mx, my, mx, my)
        arrel.post {
            px = px.coerceIn(4f, maxOf(4f, web.width - 4f)); py = py.coerceIn(4f, maxOf(4f, web.height - 4f))
            colocaPunter()
        }
    }

    private fun lletra(): Int = getSharedPreferences("ajustos", Context.MODE_PRIVATE).getInt("lletra", 125)

    private fun triaLletra() {
        val valors = intArrayOf(100, 125, 150, 175, 200, 250)
        val noms = arrayOf("Normal", "Una mica més gran", "Gran", "Més gran", "Molt gran", "Enorme")
        val ara = lletra()
        val llista = valors.indices.map { noms[it] + " (${valors[it]} %)" + if (valors[it] == ara) "  (ara)" else "" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Mida de la lletra a les webs")
            .setItems(llista) { _, i ->
                getSharedPreferences("ajustos", Context.MODE_PRIVATE).edit().putInt("lletra", valors[i]).apply()
                web.settings.textZoom = valors[i]
            }
            .show()
    }

    private fun triaMarge() {
        val valors = intArrayOf(0, 1, 2, 3, 4, 5)
        val ara = marge()
        val noms = valors.map { (if (it == 0) "Sense marge" else "$it %") + if (it == ara) "  (ara)" else "" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Marge a les vores de la pantalla")
            .setItems(noms) { _, i ->
                getSharedPreferences("ajustos", Context.MODE_PRIVATE).edit().putInt("marge", valors[i]).apply()
                posaMarge()
            }
            .show()
    }

    // Botó ☰ del comandament. A la pàgina d'una recepta, omple o buida el cor («Receptes que m'agraden»);
    // si es torna a prémer de seguida (3 s), o la pàgina no és una recepta, obre el menú de sempre.
    private var darrerCor = 0L
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            val url = web.url ?: return true
            if (!url.startsWith("http")) return true
            val titol = (web.title ?: "").ifBlank { android.net.Uri.parse(url).host ?: url }
            if (SystemClock.uptimeMillis() - darrerCor < 3000) { darrerCor = 0L; obreMenu(titol, url); return true }
            web.evaluateJavascript(JS_RECEPTA) { res ->
                var o = JSONObject()
                try { o = JSONObject(JSONArray("[$res]").getString(0)) } catch (e: Exception) {}
                if (o.optBoolean("recepta", false)) {
                    darrerCor = SystemClock.uptimeMillis()
                    canviaCor(titol, url, o)
                } else obreMenu(titol, url)
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun obreMenu(titol: String, url: String) {
        val cor = if (agrada(url)) "Ja no m'agrada aquesta recepta" else "M'agrada aquesta recepta"
        AlertDialog.Builder(this)
            .setTitle(titol)
            .setItems(arrayOf(cor, if (esMusica(url)) "Desa a «Música» de maite TV" else "Desa a les meves webs", "Mida de la lletra (ara ${lletra()} %)", "Marge a les vores (ara ${marge()} %)", "Torna a maite TV")) { _, quin ->
                when (quin) {
                    0 -> web.evaluateJavascript(JS_RECEPTA) { res ->
                        var o = JSONObject()
                        try { o = JSONObject(JSONArray("[$res]").getString(0)) } catch (e: Exception) {}
                        canviaCor(titol, url, o)
                    }
                    1 -> desaWeb(titol, url); 2 -> triaLletra(); 3 -> triaMarge(); else -> finish()
                }
            }
            .show()
    }

    // Cor de la botonera del ratolí (Proves): la Maite desa la pàgina a les receptes (o la treu, si ja hi era);
    // les altres sessions la desen a les seves webs. maite TV ho recull en tornar (cua «pendents»).
    private val websDesades = mutableSetOf<String>()
    private fun corPle(): Boolean {
        val url = web.url ?: return false
        return if (Ratoli.corRecepta) agrada(url) else websDesades.contains(netaUrl(url))
    }
    private fun corDeLaBotonera() {
        val url = web.url ?: return
        if (!url.startsWith("http")) return
        val titol = (web.title ?: "").ifBlank { android.net.Uri.parse(url).host ?: url }
        if (esMusica(url)) {
            // Una llista, un àlbum o una cançó de Spotify: va a «Música» (de qualsevol sessió), mai a les receptes
            if (websDesades.contains(netaUrl(url))) Toast.makeText(this, "Ja és a «Música»", Toast.LENGTH_SHORT).show()
            else { desaWeb(titol, url); websDesades.add(netaUrl(url)) }
        } else if (Ratoli.corRecepta) {
            web.evaluateJavascript(JS_RECEPTA) { res ->
                var o = JSONObject()
                try { o = JSONObject(JSONArray("[$res]").getString(0)) } catch (e: Exception) {}
                canviaCor(titol, url, o, false)
                botoEnrere?.refrescaCor()
            }
        } else if (websDesades.contains(netaUrl(url))) {
            Toast.makeText(this, "Ja és a «Les meves webs»", Toast.LENGTH_SHORT).show()
        } else {
            desaWeb(titol, url); websDesades.add(netaUrl(url))
        }
    }

    private fun netaUrl(u: String) = u.replace(Regex("^https?://(www\\.)?"), "").replace(Regex("[?#].*$"), "").trimEnd('/')
    private fun agradades(): JSONArray = try { JSONArray(getSharedPreferences("webs", Context.MODE_PRIVATE).getString("agradades", "[]")) } catch (e: Exception) { JSONArray() }
    private fun agrada(url: String): Boolean {
        val a = agradades(); val n = netaUrl(url)
        for (i in 0 until a.length()) if (netaUrl(a.optString(i)) == n) return true
        return false
    }

    // Omple o buida el cor de la pàgina; Cuina ho recull en tornar (cua «pendents»)
    private fun canviaCor(titol: String, url: String, o: JSONObject, ambMenu: Boolean = true) {
        val prefs = getSharedPreferences("webs", Context.MODE_PRIVATE)
        val treu = agrada(url)
        val a = agradades(); val n = netaUrl(url); val nova = JSONArray()
        for (i in 0 until a.length()) if (netaUrl(a.optString(i)) != n) nova.put(a.optString(i))
        if (!treu) nova.put(url)
        val nom = o.optString("nom", "").ifBlank { titol }
        val llista = try { JSONArray(prefs.getString("pendents", "[]")) } catch (e: Exception) { JSONArray() }
        llista.put(JSONObject().put("nom", nom.take(90)).put("url", url).put("foto", o.optString("foto", ""))
            .put("tipus", "recepta").put("accio", if (treu) "treu" else "posa"))
        prefs.edit().putString("pendents", llista.toString()).putString("agradades", nova.toString()).apply()
        val mes = if (ambMenu) " Torna a prémer ☰ per a més opcions." else ""
        Toast.makeText(this, (if (treu) "Ja no t'agrada." else "T'agrada: és a «Receptes que m'agraden».") + mes, Toast.LENGTH_LONG).show()
    }

    // Mira si la pàgina és una recepta (dades schema.org Recipe) i en treu el nom i la foto
    private val JS_RECEPTA = "(function(){var r=false;try{document.querySelectorAll('script[type=\"application/ld+json\"]').forEach(function(s){if(/\"@type\"\\s*:\\s*(\\[[^\\]]*)?\"Recipe\"/.test(s.textContent))r=true;});}catch(e){}" +
            "if(document.querySelector('[itemtype*=\"schema.org/Recipe\"]'))r=true;" +
            "var m=document.querySelector('meta[property=\"og:image\"],meta[name=\"og:image\"],meta[name=\"twitter:image\"]');var f=m&&!/logo|icon/i.test(m.content)?m.content:'';" +
            // Sense foto declarada: la de les dades de la recepta, o la imatge més gran de la pàgina
            "if(!f){try{document.querySelectorAll('script[type=\"application/ld+json\"]').forEach(function(s){var x=s.textContent.match(/\"image\"\\s*:\\s*(?:\\[\\s*)?(?:\\{[^}]*?\"url\"\\s*:\\s*)?\"([^\"]+)\"/);if(!f&&x&&!/logo|icon/i.test(x[1]))f=x[1];});}catch(e){}}" +
            "if(!f){var g=0;document.querySelectorAll('img').forEach(function(i){var a=(i.naturalWidth||0)*(i.naturalHeight||0);if(i.naturalWidth>=300&&a>g&&!/logo|icon|avatar/i.test(i.src)){g=a;f=i.currentSrc||i.src;}});}" +
            "var t=document.querySelector('meta[property=\"og:title\"]');" +
            "return JSON.stringify({recepta:r,foto:f,nom:t?t.content:''});})()"

    private fun esMusica(url: String) =
        Regex("^https?://open\\.spotify\\.com/(intl-[a-z-]+/)?(playlist|album|track|artist|show|episode)/").containsMatchIn(url)

    private fun desaWeb(titol: String, url: String) {
        val prefs = getSharedPreferences("webs", Context.MODE_PRIVATE)
        val llista = try { JSONArray(prefs.getString("pendents", "[]")) } catch (e: Exception) { JSONArray() }
        llista.put(JSONObject().put("nom", titol.take(40)).put("url", url))
        prefs.edit().putString("pendents", llista.toString()).apply()
        Toast.makeText(this, if (esMusica(url)) "Desada a «Música» de maite TV" else "Desada a «Les meves webs»", Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Ratoli.enrereRecent()) return
        enrere()
    }

    private fun enrere() {
        when {
            quadre.visibility == View.VISIBLE -> tancaQuadre()
            modeVideo -> finish()
            pantallaCompleta != null -> clientCrom.onHideCustomView()
            (web.url ?: "").startsWith("file:") ->
                // Pàgina pròpia (tele): primer tanca el que tingui obert (la graella)
                web.evaluateJavascript("window.enrere ? window.enrere() : false") { r -> if (r != "true") finish() }
            web.canGoBack() -> web.goBack()
            else -> finish() // torna a Cuina
        }
    }

    override fun onDestroy() {
        web.destroy()
        Musica.tornaSiCal(this, musicaAbans)
        super.onDestroy()
    }
}
