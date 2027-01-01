package cat.llar.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray

/** Proves: reproductor propi per a un canal en directe. El so va on va tot (l'altaveu Bluetooth si n'hi ha,
 *  si no la tele) i mai sonen dues coses alhora: en obrir el canal la música s'atura i, si cal, torna en sortir.
 *  El volum, només amb els botons de volum del comandament. Amunt i avall canvien de canal; OK obre la graella. */
class ReproductorActivity : Activity() {
    companion object {
        const val EXTRA_URL = "url"; const val EXTRA_NOM = "nom"
        const val EXTRA_LLISTA = "llista"; const val EXTRA_I = "i"
        const val EXTRA_MUSICA = "musica_aturada"
        /** Proves: tots els canals d'internet van amb aquest reproductor. */
        fun esNatiu(nom: String) = true
        private val vistos = mutableListOf<String>()
        /** Canals mirats aquí (canviant amb amunt i avall), perquè maite TV els compti com a vistos. */
        @Synchronized fun treuVistos(): List<String> { val l = vistos.toList(); vistos.clear(); return l }
        @Synchronized private fun anota(nom: String) { vistos.add(nom) }
        private val logos = HashMap<String, android.graphics.Bitmap>()
    }

    private class Canal(val nom: String, val urls: List<String>, val grup: String, val logo: String)
    private var graella: FrameLayout? = null
    private var scroll: android.widget.ScrollView? = null
    private val files = mutableListOf<LinearLayout>()
    private var sel = -1
    private var primer = true
    private val feina = java.util.concurrent.Executors.newFixedThreadPool(3)

    private var player: ExoPlayer? = null
    private var musicaAbans = false
    private var llista = listOf<Canal>()
    private var idx = 0
    private var intentUrl = 0
    private lateinit var et: TextView
    private val amagaEt = Runnable { et.animate().alpha(0f).duration = 600 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val arrel = FrameLayout(this); arrel.setBackgroundColor(Color.BLACK)
        val vista = PlayerView(this); vista.useController = false
        arrel.addView(vista, FrameLayout.LayoutParams(-1, -1))
        et = TextView(this); et.setTextColor(Color.WHITE); et.textSize = 18f; et.setPadding(40, 30, 40, 30)
        et.setBackgroundColor(Color.parseColor("#99000000"))
        arrel.addView(et, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(48, 40, 0, 0) })

        setContentView(arrel)
        // Ratolí (Proves): un clic obre o tanca la graella de canals; el botó «Enrere» flotant surt en moure'l
        arrel.setOnClickListener { if (graella?.visibility == android.view.View.VISIBLE) tancaGraella() else obreGraella() }
        if (android.os.Build.VERSION.SDK_INT >= 24) Ratoli.punter(this)?.let { arrel.pointerIcon = it; vista.pointerIcon = it; findViewById<FrameLayout>(android.R.id.content).pointerIcon = it }
        botoEnrere = Ratoli.BotoEnrere(this, findViewById(android.R.id.content), { enrere() }, { Ratoli.anaInici(this) })

        // Llista de canals (amb tota la llista, amunt i avall hi canvien); si no n'hi ha, només aquest canal
        try {
            val a = JSONArray(intent.getStringExtra(EXTRA_LLISTA) ?: "[]")
            llista = (0 until a.length()).map { k ->
                val o = a.getJSONObject(k); val u = o.optJSONArray("urls")
                Canal(o.optString("nom", "Canal"), if (u == null) listOf() else (0 until u.length()).map { u.getString(it) },
                    o.optString("grup", ""), o.optString("logo", ""))
            }
        } catch (e: Exception) {}
        if (llista.isEmpty()) llista = listOf(Canal(intent.getStringExtra(EXTRA_NOM) ?: "Canal", listOf(intent.getStringExtra(EXTRA_URL) ?: ""), "", ""))
        idx = intent.getIntExtra(EXTRA_I, 0).coerceIn(0, llista.size - 1)

        // Una sola cosa sona: si hi havia música, s'atura ara (i torna en sortir si està triat que torni)
        musicaAbans = Musica.sona(this) || intent.getBooleanExtra(EXTRA_MUSICA, false)
        if (Musica.sona(this)) Musica.tecla(this, KeyEvent.KEYCODE_MEDIA_PAUSE)

        // Connexió amb redireccions http/https i temps límit curts; els directes comencen pel punt en viu
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(8000).setReadTimeoutMs(8000)
            .setUserAgent("Mozilla/5.0 (Linux; Android 9; AFTKA) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
        val fonts = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, http))
        val p = ExoPlayer.Builder(this).setMediaSourceFactory(fonts).build()
        player = p; vista.player = p
        // Focus d'àudio normal: el so surt per on surt tot el sistema i la resta de sons callen
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) {
                    et.removeCallbacks(vigila)
                    et.text = llista[idx].nom
                    et.removeCallbacks(amagaEt); et.postDelayed(amagaEt, 4000)
                }
            }
            override fun onPlayerError(e: PlaybackException) {
                et.removeCallbacks(vigila)
                if (e.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
                    Informe.apunta("canal", "Un canal no arrenca al reproductor: " + e.errorCodeName + " (" + (llista.getOrNull(idx)?.nom ?: "") + ")")
                // El directe s'ha avançat massa: es torna al punt en viu sense canviar de canal
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player?.seekToDefaultPosition(); player?.prepare(); return
                }
                endavant()
            }
        })
        posa()
    }

    private var provatVell = false
    private var reintentat = false

    /** Si en 12 s el canal no ha arrencat, es torna a provar un cop i després es passa a la següent adreça. */
    private val vigila = Runnable {
        val p = player
        if (p != null && p.playbackState != Player.STATE_READY) {
            if (!reintentat) { reintentat = true; et.text = llista[idx].nom + " · Tornant-ho a provar..."; p.stop(); p.prepare(); p.playWhenReady = true; rearma() }
            else endavant()
        }
    }
    private fun rearma() { et.removeCallbacks(vigila); et.postDelayed(vigila, 12000) }

    /** Aquesta adreça no va: la següent, i si no n'hi ha cap més, el reproductor de sempre. */
    private fun endavant() {
        val c = llista[idx]
        reintentat = false
        if (intentUrl + 1 < c.urls.size) { intentUrl++; posa(); return }
        if (!provatVell) { provatVell = true; passaAlVell(); return }
        et.animate().cancel(); et.alpha = 1f
        et.text = "Ara no es pot veure " + c.nom + ". Prova un altre canal amb amunt o avall."
        Informe.apunta("canal", "Canal que no es pot veure (ha provat totes les adreces): " + c.nom)
    }

    private fun posa() {
        val c = llista[idx]
        if (intentUrl == 0) { if (primer) primer = false else anota(c.nom) } // el primer ja l'ha comptat maite TV
        et.animate().cancel(); et.alpha = 1f; et.text = c.nom + " · Connectant..."
        val p = player ?: return
        p.setMediaItem(MediaItem.fromUri(Uri.parse(c.urls.getOrElse(intentUrl) { "" })))
        p.stop(); p.prepare(); p.playWhenReady = true
        rearma()
    }

    private fun canvia(d: Int) {
        if (llista.size < 2) return
        idx = (idx + d + llista.size) % llista.size; intentUrl = 0; reintentat = false
        provatVell = false
        if (esNatiu(llista[idx].nom)) { posa(); return }
        passaAlVell()
    }

    /** El canal triat va amb el reproductor de sempre: s'hi passa amb la mateixa llista i el mateix volum. */
    private fun passaAlVell() {
        try {
            startActivity(Intent(this, NavegadorActivity::class.java)
                .putExtra(NavegadorActivity.EXTRA_URL, "file:///android_asset/web/tele/tele.html?i=$idx&proves=1")
                .putExtra(EXTRA_MUSICA, musicaAbans))
            musicaAbans = false // ara se n'encarrega l'altre reproductor
            finish()
        } catch (e: Exception) { posa() }
    }


    // Ratolí: la rodeta canvia de canal (amb la graella oberta, la fa córrer)
    // Botó dret = opcions: obre o tanca la graella de canals
    private val ratoli = Ratoli.Vigilant { if (graella?.visibility == android.view.View.VISIBLE) tancaGraella() else obreGraella() }
    private var botoEnrere: Ratoli.BotoEnrere? = null
    private var rodaT = 0L
    private fun enrere() { if (graella?.visibility == android.view.View.VISIBLE) tancaGraella() else finish() }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = ratoli.tracta(ev) || super.dispatchTouchEvent(ev)
    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        if (ratoli.tracta(ev)) return true
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_HOVER_MOVE -> botoEnrere?.mou(ev)
            android.view.MotionEvent.ACTION_SCROLL -> if (graella?.visibility != android.view.View.VISIBLE) {
                val v = ev.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                val t = android.os.SystemClock.uptimeMillis()
                if (v != 0f && t - rodaT > 350) { rodaT = t; canvia(if (v > 0) -1 else 1) }
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (graella?.visibility == android.view.View.VISIBLE) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { marca((sel - 1 + llista.size) % llista.size); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { marca((sel + 1) % llista.size); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    tancaGraella()
                    if (sel != idx) { canvia(sel - idx) }
                    return true
                }
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (!Ratoli.enrereRecent()) tancaGraella(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { tancaGraella(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> return true
            }
        }
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (!Ratoli.enrereRecent()) finish(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { canvia(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { canvia(1); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true // el volum, amb els botons de volum
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { obreGraella(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    /* Graella de canals a l'esquerra, a sobre del vídeo, que continua sonant */
    private fun obreGraella() {
        if (llista.size < 2) return
        if (graella == null) pintaGraella()
        graella?.visibility = android.view.View.VISIBLE
        marca(idx)
    }
    private fun tancaGraella() { graella?.visibility = android.view.View.GONE }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pintaGraella() {
        val g = FrameLayout(this)
        g.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#F0101418"), Color.parseColor("#D8101418"), Color.parseColor("#00101418")))
        val sc = android.widget.ScrollView(this); sc.isVerticalScrollBarEnabled = false; sc.isFocusable = false
        val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL; col.setPadding(dp(24), dp(20), dp(16), dp(40))
        val cap = TextView(this); cap.text = "Canals · OK o clic canvia · Enrere tanca"; cap.setTextColor(Color.parseColor("#AAB4C0")); cap.textSize = 13f
        cap.setPadding(dp(8), 0, 0, dp(10)); col.addView(cap)
        var grup = ""
        files.clear()
        llista.forEachIndexed { i, c ->
            if (c.grup.isNotEmpty() && c.grup != grup) {
                grup = c.grup
                val h = TextView(this); h.text = grup.uppercase(); h.setTextColor(Color.parseColor("#EA5B2A")); h.textSize = 11f
                h.setPadding(dp(8), dp(12), 0, dp(4)); h.letterSpacing = 0.08f; col.addView(h)
            }
            val f = LinearLayout(this); f.orientation = LinearLayout.HORIZONTAL; f.gravity = Gravity.CENTER_VERTICAL
            f.setPadding(dp(8), dp(5), dp(8), dp(5))
            val im = android.widget.ImageView(this); im.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            im.background = GradientDrawable().apply { setColor(Color.parseColor("#26FFFFFF")); cornerRadius = dp(4).toFloat() }
            im.setPadding(dp(3), dp(3), dp(3), dp(3))
            f.addView(im, LinearLayout.LayoutParams(dp(56), dp(32)))
            val t = TextView(this); t.text = c.nom; t.setTextColor(Color.WHITE); t.textSize = 15f; t.setSingleLine(); t.setPadding(dp(12), 0, 0, 0)
            f.addView(t, LinearLayout.LayoutParams(-1, -2))
            col.addView(f, LinearLayout.LayoutParams(-1, -2))
            files.add(f)
            // Ratolí: clic al canal per anar-hi; passar-hi per sobre el marca
            f.setOnClickListener { tancaGraella(); if (i != idx) canvia(i - idx) }
            f.setOnHoverListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_HOVER_ENTER) marcaSenseMoure(i); false }
            if (c.logo.isNotEmpty()) posaLogo(im, c.logo)
        }
        sc.addView(col)
        g.addView(sc, FrameLayout.LayoutParams(-1, -1))
        val arrel = findViewById<FrameLayout>(android.R.id.content)
        arrel.addView(g, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.34f).toInt(), -1, Gravity.START))
        graella = g; scroll = sc
    }
    private fun posaLogo(im: android.widget.ImageView, url: String) {
        synchronized(logos) { logos[url] }?.let { im.setImageBitmap(it); return }
        feina.execute {
            try {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val b = c.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                c.disconnect()
                if (b != null) { synchronized(logos) { logos[url] = b }; runOnUiThread { im.setImageBitmap(b) } }
            } catch (e: Exception) {}
        }
    }
    private fun marcaSenseMoure(i: Int) {
        sel = i
        files.forEachIndexed { k, f ->
            f.background = when {
                k == sel -> GradientDrawable().apply { setColor(Color.parseColor("#EA5B2A")); cornerRadius = dp(8).toFloat() }
                k == idx -> GradientDrawable().apply { setColor(Color.parseColor("#33FFFFFF")); cornerRadius = dp(8).toFloat() }
                else -> null
            }
        }
    }
    private fun marca(i: Int) {
        marcaSenseMoure(i)
        val f = files.getOrNull(sel) ?: return
        val sc = scroll ?: return
        sc.post { sc.smoothScrollTo(0, Math.max(0, f.top - sc.height / 2 + f.height / 2)) }
    }

    override fun onStop() { super.onStop(); player?.pause() }

    override fun onDestroy() {
        et.removeCallbacks(vigila)
        player?.release(); player = null
        feina.shutdownNow()
        Musica.tornaSiCal(this, musicaAbans)
        super.onDestroy()
    }
}
