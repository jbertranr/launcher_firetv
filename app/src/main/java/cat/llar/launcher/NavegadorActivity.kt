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
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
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
private const val TREU_FINESTRES = """
(function(){
  var sel = '[role=dialog],[aria-modal=true],.modal,.popup,[class*=cookie],[id*=cookie],[class*=consent],[id*=consent],[class*=banner--],[class*=Overlay]';
  function neteja(){
    document.querySelectorAll(sel).forEach(function(e){
      var st = getComputedStyle(e);
      if (st.position === 'fixed' || st.position === 'sticky' || e.getAttribute('aria-modal') === 'true') e.remove();
    });
    document.documentElement.style.overflow = 'auto'; document.body.style.overflow = 'auto';
  }
  neteja(); setTimeout(neteja, 1500); setTimeout(neteja, 4000);
})();
"""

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

/** Diu si l'element actiu és un camp on s'escriu. */
private const val ES_CAMP = """
(function(){
  var e = document.activeElement; if (!e) return false;
  if (e.isContentEditable) return true;
  if (e.tagName === 'TEXTAREA') return true;
  if (e.tagName !== 'INPUT') return false;
  return !/^(button|submit|reset|checkbox|radio|range|color|file|image|hidden)$/i.test(e.type || 'text');
})()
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
    private var pantallaCompleta: View? = null
    private lateinit var clientCrom: WebChromeClient

    private lateinit var web: WebView
    private lateinit var barra: TextView
    private lateinit var punter: Punter
    private var ambPunter = false
    private var px = 0f
    private var py = 0f

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val arrel = FrameLayout(this)
        arrel.setBackgroundColor(Color.parseColor("#101418"))

        modeTv = intent.getStringExtra(EXTRA_MODE) == "tv"

        // Rebutja les galetes no essencials de Google i YouTube perquè no surti
        // la finestra de consentiment (que no es pot fer servir amb el comandament).
        val galetes = CookieManager.getInstance()
        galetes.setAcceptCookie(true)
        for (d in listOf("https://www.youtube.com", "https://m.youtube.com", "https://www.google.com", "https://consent.youtube.com", "https://consent.google.com")) {
            val domini = if (d.contains("youtube")) ".youtube.com" else ".google.com"
            galetes.setCookie(d, "SOCS=CAI; Domain=$domini; Path=/; Secure")
        }
        galetes.flush()

        web = WebView(this)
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
        } else if (!modeTv) web.settings.textZoom = 125
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        clientCrom = object : WebChromeClient() {
            // Vídeo a pantalla completa
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                pantallaCompleta = view
                (web.parent as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
            }
            override fun onHideCustomView() {
                pantallaCompleta?.let { (web.parent as FrameLayout).removeView(it) }
                pantallaCompleta = null
            }
        }
        web.webChromeClient = clientCrom
        web.webViewClient = object : WebViewClient() {
            // Tot s'obre dins d'aquesta mateixa pantalla
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val esquema = req.url.scheme ?: ""
                return !(esquema == "http" || esquema == "https")
            }
            override fun onPageFinished(view: WebView, url: String) {
                barra.visibility = if (modeTv || url.startsWith("file:")) View.GONE else View.VISIBLE
                barra.text = if (ambPunter) "Fletxes: punter   ·   OK: clic   ·   ☰: desar   ·   Enrere: tornar"
                             else "Fletxes: moure's   ·   OK: obrir   ·   Enrere: tornar"
                // Treu finestres emergents que tapen la pàgina i no es poden tancar amb el comandament
                if (!modeTv && !url.startsWith("file:")) view.evaluateJavascript(TREU_FINESTRES, null)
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
        ambPunter = !modeTv && !propia
        val mida = (resources.displayMetrics.density * 26).toInt()
        punter = Punter(this)
        punter.visibility = if (ambPunter) View.VISIBLE else View.GONE
        arrel.addView(punter, FrameLayout.LayoutParams(mida, (mida * 36) / 26))
        arrel.post {
            px = arrel.width / 2f; py = arrel.height / 3f
            colocaPunter()
        }

        setContentView(arrel)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        web.loadUrl(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com/?hl=ca")
        web.requestFocus()
    }

    // Avançar i retrocedir ràpid del comandament: una pàgina avall o amunt
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (ambPunter && pantallaCompleta == null && tractaPunter(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && !modeTv) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { web.pageDown(false); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { web.pageUp(false); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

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
        // Si s'ha tocat un camp de text, obre el teclat de la pantalla
        web.postDelayed({
            web.evaluateJavascript(ES_CAMP) { r ->
                if (r == "true") {
                    web.requestFocus()
                    // Com a la pantalla de Cuina: el Fire TV només obre el teclat si es força
                    @Suppress("DEPRECATION")
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .showSoftInput(web, InputMethodManager.SHOW_FORCED)
                }
            }
        }, 250)
    }

    // Botó ☰ del comandament: desar la pàgina a «Les meves webs»
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            val url = web.url ?: return true
            if (!url.startsWith("http")) return true
            val titol = (web.title ?: "").ifBlank { android.net.Uri.parse(url).host ?: url }
            AlertDialog.Builder(this)
                .setTitle(titol)
                .setItems(arrayOf("Desa a les meves webs", "Torna a Cuina")) { _, quin ->
                    if (quin == 0) desaWeb(titol, url) else finish()
                }
                .show()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun desaWeb(titol: String, url: String) {
        val prefs = getSharedPreferences("webs", Context.MODE_PRIVATE)
        val llista = try { JSONArray(prefs.getString("pendents", "[]")) } catch (e: Exception) { JSONArray() }
        llista.put(JSONObject().put("nom", titol.take(40)).put("url", url))
        prefs.edit().putString("pendents", llista.toString()).apply()
        Toast.makeText(this, "Desada a «Les meves webs»", Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            pantallaCompleta != null -> clientCrom.onHideCustomView()
            web.canGoBack() -> web.goBack()
            else -> finish() // torna a Cuina
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
