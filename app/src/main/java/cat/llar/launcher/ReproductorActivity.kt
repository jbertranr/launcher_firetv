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
        fun esNatiu(nom: String) = Regex("euronews", RegexOption.IGNORE_CASE).containsMatchIn(nom)
    }

    private class Canal(val nom: String, val urls: List<String>)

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
                Canal(o.optString("nom", "Canal"), if (u == null) listOf() else (0 until u.length()).map { u.getString(it) })
            }
        } catch (e: Exception) {}
        if (llista.isEmpty()) llista = listOf(Canal(intent.getStringExtra(EXTRA_NOM) ?: "Canal", listOf(intent.getStringExtra(EXTRA_URL) ?: "")))
        idx = intent.getIntExtra(EXTRA_I, 0).coerceIn(0, llista.size - 1)
        val prefs = getSharedPreferences("ajustos", Context.MODE_PRIVATE)
        vol = if (intent.hasExtra(EXTRA_VOL)) intent.getFloatExtra(EXTRA_VOL, 1f) else prefs.getFloat("vol_canal", 1f)
        vol = vol.coerceIn(0f, 1f)

        // La música d'Spotify NO s'atura aquí: si hi ha altaveu, la música hi continua i el canal sona per la tele
        val jaAturada = intent.getBooleanExtra(EXTRA_MUSICA, false)
        musicaAbans = Musica.sona(this)
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sortides = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val tele = sortides.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
        bt = sortides.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }

        val p = ExoPlayer.Builder(this).build()
        player = p; vista.player = p
        // Sense focus d'àudio quan hi ha altaveu: així Spotify no es posa en pausa
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), !bt)
        if (bt && tele != null) p.setPreferredAudioDevice(tele)
        p.volume = vol
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) {
                    et.text = llista[idx].nom + (if (bt) " · so per la tele, música a l'altaveu" else "")
                    et.removeCallbacks(amagaEt); et.postDelayed(amagaEt, 4000)
                }
            }
            override fun onPlayerError(e: PlaybackException) {
                val c = llista[idx]
                if (intentUrl + 1 < c.urls.size) { intentUrl++; posa(); return }
                et.animate().cancel(); et.alpha = 1f
                et.text = "Ara no es pot veure " + c.nom + ". Prova un altre canal amb amunt o avall."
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

    private fun posa() {
        val c = llista[idx]
        et.animate().cancel(); et.alpha = 1f; et.text = c.nom + " · Connectant..."
        val p = player ?: return
        p.setMediaItem(MediaItem.fromUri(Uri.parse(c.urls.getOrElse(intentUrl) { "" })))
        p.prepare(); p.playWhenReady = true
    }

    private fun canvia(d: Int) {
        if (llista.size < 2) return
        idx = (idx + d + llista.size) % llista.size; intentUrl = 0
        if (esNatiu(llista[idx].nom)) { posa(); return }
        // Aquest canal va amb el reproductor de sempre: s'hi passa amb la mateixa llista i el mateix volum
        try {
            startActivity(Intent(this, NavegadorActivity::class.java)
                .putExtra(NavegadorActivity.EXTRA_URL, "file:///android_asset/web/tele/tele.html?i=$idx&proves=1&vol=$vol")
                .putExtra(EXTRA_MUSICA, musicaAbans))
            musicaAbans = false // ara se n'encarrega l'altre reproductor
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
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { finish(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { canvia(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { canvia(1); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { volum(-0.1f); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { volum(0.1f); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                et.animate().cancel(); et.alpha = 1f; et.text = llista[idx].nom
                et.removeCallbacks(amagaEt); et.postDelayed(amagaEt, 3000); return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() { super.onStop(); player?.pause() }

    override fun onDestroy() {
        player?.release(); player = null
        Musica.tornaSiCal(this, musicaAbans)
        super.onDestroy()
    }
}
