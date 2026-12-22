package cat.llar.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Color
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
 *   - amunt / avall: desplaça la pàgina
 *   - esquerra / dreta: salta d'enllaç en enllaç
 *   - OK: obre l'enllaç triat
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
                barra.text = "Fletxes: moure's   ·   OK: obrir   ·   Enrere: tornar"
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

        setContentView(arrel)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        web.loadUrl(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com/?hl=ca")
        web.requestFocus()
    }

    // Avançar i retrocedir ràpid del comandament: una pàgina avall o amunt
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && !modeTv) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { web.pageDown(false); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { web.pageUp(false); return true }
            }
        }
        return super.dispatchKeyEvent(event)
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
