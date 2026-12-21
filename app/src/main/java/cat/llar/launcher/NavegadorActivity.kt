package cat.llar.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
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
class NavegadorActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
    }

    private lateinit var web: WebView
    private lateinit var barra: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val arrel = FrameLayout(this)
        arrel.setBackgroundColor(Color.parseColor("#101418"))

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        web.settings.textZoom = 125
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            // Tot s'obre dins d'aquesta mateixa pantalla
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val esquema = req.url.scheme ?: ""
                return !(esquema == "http" || esquema == "https")
            }
            override fun onPageFinished(view: WebView, url: String) {
                barra.text = "Enrere: tornar   ·   Amunt i avall: desplaçar   ·   Esquerra i dreta: enllaços"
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

        web.loadUrl(intent.getStringExtra(EXTRA_URL) ?: "https://duckduckgo.com/")
        web.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val pas = (web.height * 0.4).toInt()
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { web.scrollBy(0, pas); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { web.scrollBy(0, -pas); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { web.pageDown(false); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { web.pageUp(false); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else finish()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
