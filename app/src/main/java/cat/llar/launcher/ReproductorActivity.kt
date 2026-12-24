package cat.llar.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray

/** Proves: reproductor propi per a un canal en directe. Demana que el so surti per la tele (HDMI)
 *  encara que hi hagi un altaveu Bluetooth connectat; així Spotify pot continuar a l'altaveu.
 *  Amunt i avall canvien de canal (si el següent no va amb aquest reproductor, es passa al de sempre);
 *  esquerra i dreta pugen i baixen el volum del canal, i els botons de volum queden per a la música. */
class ReproductorActivity : Activity() {
    companion object {
        const val EXTRA_URL = "url"; const val EXTRA_NOM = "nom"
        const val EXTRA_LLISTA = "llista"; const val EXTRA_I = "i"
        const val EXTRA_VOL = "vol"; const val EXTRA_MUSICA = "musica_aturada"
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
    private var vol = 1f
    private lateinit var et: TextView
    private lateinit var caixaVol: LinearLayout
    private lateinit var barraVol: ProgressBar
    private var bt = false
    private val amagaVol = Runnable { caixaVol.animate().alpha(0f).duration = 300 }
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

        // Barra petita del volum del canal, a baix al mig
        caixaVol = LinearLayout(this); caixaVol.orientation = LinearLayout.HORIZONTAL; caixaVol.gravity = Gravity.CENTER_VERTICAL
        caixaVol.setPadding(36, 22, 36, 22); caixaVol.alpha = 0f
        caixaVol.background = GradientDrawable().apply { setColor(Color.parseColor("#B8000000")); cornerRadius = 24f }
        val tv = TextView(this); tv.text = "Volum del canal"; tv.setTextColor(Color.WHITE); tv.textSize = 15f
        caixaVol.addView(tv)
        barraVol = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); barraVol.max = 10
        barraVol.progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#EA5B2A"))
        caixaVol.addView(barraVol, LinearLayout.LayoutParams(420, 18).apply { setMargins(28, 0, 0, 0) })
        arrel.addView(caixaVol, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(0, 0, 0, 70) })
        setContentView(arrel)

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
        val prefs = getSharedPreferences("ajustos", Context.MODE_PRIVATE)
        vol = if (intent.hasExtra(EXTRA_VOL)) intent.getFloatExtra(EXTRA_VOL, 1f) else prefs.getFloat("vol_canal", 1f)
        vol = vol.coerceIn(0f, 1f)

        // La música d'Spotify NO s'atura aquí: si hi ha altaveu, la música hi continua i el canal sona per la tele
        val jaAturada = intent.getBooleanExtra(EXTRA_MUSICA, false)
        musicaAbans = Musica.sona(this)
        val musicaSonava = musicaAbans
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sortides = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val tele = sortides.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
        bt = sortides.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        musicaAlAltaveu = bt && (musicaSonava || intent.getBooleanExtra(EXTRA_MUSICA, false))

        // Connexió amb redireccions http/https i temps límit curts; els directes comencen pel punt en viu
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(8000).setReadTimeoutMs(8000)
            .setUserAgent("Mozilla/5.0 (Linux; Android 9; AFTKA) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
        val fonts = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, http))
        val p = ExoPlayer.Builder(this).setMediaSourceFactory(fonts).build()
        player = p; vista.player = p
        // Sense focus d'àudio quan hi ha altaveu: així Spotify no es posa en pausa
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), !bt)
        if (bt && tele != null) p.setPreferredAudioDevice(tele)
        p.volume = vol
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) {
                    et.removeCallbacks(vigila)
                    et.text = llista[idx].nom + (if (bt) " · so per la tele, música a l'altaveu" else "")
                    et.removeCallbacks(amagaEt); et.postDelayed(amagaEt, 4000)
                }
            }
            override fun onPlayerError(e: PlaybackException) {
                et.removeCallbacks(vigila)
                // El directe s'ha avançat massa: es torna al punt en viu sense canviar de canal
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player?.seekToDefaultPosition(); player?.prepare(); return
                }
                endavant()
            }
        })
        posa()
        if (!bt && musicaAbans) {
            // Sense altaveu, música i canal sonarien junts per la tele: la música s'atura i torna en sortir
            Musica.tecla(this, KeyEvent.KEYCODE_MEDIA_PAUSE)
        } else musicaAbans = false
        if (jaAturada) {
            // Venia del reproductor de sempre, que havia aturat la música: amb altaveu torna a sonar-hi ara mateix
            if (bt) { Musica.tecla(this, KeyEvent.KEYCODE_MEDIA_PLAY); musicaAbans = false } else musicaAbans = true
        }
        Toast.makeText(this, if (bt) "Altaveu Bluetooth connectat: el canal sona per la tele" else "Sense altaveu Bluetooth", Toast.LENGTH_SHORT).show()
    }

    private var provatVell = false
    private var reintentat = false
    private var musicaAlAltaveu = false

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
                .putExtra(NavegadorActivity.EXTRA_URL, "file:///android_asset/web/tele/tele.html?i=$idx&proves=1&vol=$vol")
                .putExtra(EXTRA_MUSICA, musicaAbans))
            musicaAbans = false; musicaAlAltaveu = false // ara se n'encarrega l'altre reproductor
            finish()
        } catch (e: Exception) { posa() }
    }

    private fun volum(d: Float) {
        vol = (Math.round((vol + d) * 10f) / 10f).coerceIn(0f, 1f)
        player?.volume = vol
        getSharedPreferences("ajustos", Context.MODE_PRIVATE).edit().putFloat("vol_canal", vol).apply()
        barraVol.progress = Math.round(vol * 10f)
        caixaVol.animate().cancel(); caixaVol.alpha = 1f
        caixaVol.removeCallbacks(amagaVol); caixaVol.postDelayed(amagaVol, 2000)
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
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DPAD_RIGHT -> { tancaGraella(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> return true
            }
        }
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { finish(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { canvia(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { canvia(1); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { volum(-0.1f); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { volum(0.1f); return true }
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
        val cap = TextView(this); cap.text = "Canals · OK canvia · Enrere tanca"; cap.setTextColor(Color.parseColor("#AAB4C0")); cap.textSize = 13f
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
    private fun marca(i: Int) {
        sel = i
        files.forEachIndexed { k, f ->
            f.background = when {
                k == sel -> GradientDrawable().apply { setColor(Color.parseColor("#EA5B2A")); cornerRadius = dp(8).toFloat() }
                k == idx -> GradientDrawable().apply { setColor(Color.parseColor("#33FFFFFF")); cornerRadius = dp(8).toFloat() }
                else -> null
            }
        }
        val f = files.getOrNull(sel) ?: return
        val sc = scroll ?: return
        sc.post { sc.smoothScrollTo(0, Math.max(0, f.top - sc.height / 2 + f.height / 2)) }
    }

    override fun onStop() { super.onStop(); player?.pause() }

    override fun onDestroy() {
        et.removeCallbacks(vigila)
        player?.release(); player = null
        feina.shutdownNow()
        // Amb altaveu, la música no s'havia d'aturar: si en sortir no sona, se li torna a donar al play
        if (musicaAlAltaveu && !musicaAbans) {
            val ctx = applicationContext
            android.os.Handler(mainLooper).postDelayed({ if (!Musica.sona(ctx)) Musica.tecla(ctx, KeyEvent.KEYCODE_MEDIA_PLAY) }, 1200)
        }
        Musica.tornaSiCal(this, musicaAbans)
        super.onDestroy()
    }
}
