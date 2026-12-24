package cat.llar.launcher

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Proves: reproductor propi per a un canal en directe. Demana que el so surti per la tele (HDMI)
 *  encara que hi hagi un altaveu Bluetooth connectat; així Spotify pot continuar a l'altaveu. */
class ReproductorActivity : Activity() {
    companion object { const val EXTRA_URL = "url"; const val EXTRA_NOM = "nom" }

    private var player: ExoPlayer? = null
    private var musicaAbans = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val arrel = FrameLayout(this); arrel.setBackgroundColor(Color.BLACK)
        val vista = PlayerView(this); vista.useController = false
        arrel.addView(vista, FrameLayout.LayoutParams(-1, -1))
        val et = TextView(this); et.setTextColor(Color.WHITE); et.textSize = 18f; et.setPadding(40, 30, 40, 30)
        et.setBackgroundColor(Color.parseColor("#99000000")); et.text = (intent.getStringExtra(EXTRA_NOM) ?: "Canal") + " · Connectant..."
        arrel.addView(et, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(48, 40, 0, 0) })
        setContentView(arrel)

        // La música d'Spotify NO s'atura aquí: si hi ha altaveu, la música hi continua i el canal sona per la tele
        musicaAbans = Musica.sona(this)
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sortides = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val tele = sortides.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
        val bt = sortides.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        if (bt && musicaAbans.not()) { /* res: sense música, tot pot anar a l'altaveu */ }

        val p = ExoPlayer.Builder(this).build()
        player = p; vista.player = p
        // Sense focus d'àudio: així Spotify no es posa en pausa
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), !bt)
        if (bt && tele != null) p.setPreferredAudioDevice(tele)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) {
                    et.text = (intent.getStringExtra(EXTRA_NOM) ?: "Canal") + (if (bt) " · so per la tele, música a l'altaveu" else "")
                    et.postDelayed({ et.animate().alpha(0f).duration = 600 }, 4000)
                }
            }
            override fun onPlayerError(e: PlaybackException) { et.alpha = 1f; et.text = "No es pot veure aquest canal ara." }
        })
        p.setMediaItem(MediaItem.fromUri(Uri.parse(intent.getStringExtra(EXTRA_URL) ?: "")))
        p.prepare(); p.playWhenReady = true
        if (!bt && musicaAbans) {
            // Sense altaveu, música i canal sonarien junts per la tele: la música s'atura i torna en sortir
            Musica.tecla(this, KeyEvent.KEYCODE_MEDIA_PAUSE)
        } else musicaAbans = false
        Toast.makeText(this, if (bt) "Altaveu Bluetooth connectat: el canal demana sonar per la tele" else "Sense altaveu Bluetooth", Toast.LENGTH_SHORT).show()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) { finish(); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() { super.onStop(); player?.pause() }

    override fun onDestroy() {
        player?.release(); player = null
        Musica.tornaSiCal(this, musicaAbans)
        super.onDestroy()
    }
}
