package cat.llar.launcher

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/** Música de fons (Spotify): saber si sona, engegar-la o aturar-la amb les tecles multimèdia, i fer-la tornar. */
object Musica {
    private val PAQUETS = listOf("com.spotify.tv.android", "com.spotify.music")

    fun paquet(ctx: Context): String? = PAQUETS.firstOrNull {
        try { ctx.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false }
    }

    fun sona(ctx: Context): Boolean =
        (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).isMusicActive

    fun tecla(ctx: Context, codi: Int) {
        val so = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        so.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codi))
        so.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codi))
    }

    fun tornaAMaite(ctx: Context) {
        try {
            ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (e: Exception) {}
    }

    fun repren(ctx: Context): Boolean =
        ctx.getSharedPreferences("ajustos", Context.MODE_PRIVATE).getBoolean("musica_repren", false)

    /** Si abans sonava música i ara ja no, la torna a engegar (en sortir d'un canal o d'un vídeo). */
    fun tornaSiCal(ctx: Context, sonavaAbans: Boolean) {
        if (!sonavaAbans || !repren(ctx)) return
        val app = ctx.applicationContext
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({
            if (sona(app)) return@postDelayed
            tecla(app, KeyEvent.KEYCODE_MEDIA_PLAY)
            // Si Spotify s'ha posat al davant en rebre el «play», maite TV hi torna: la música continua de fons
            for (t in longArrayOf(900L, 2000L, 3500L)) h.postDelayed({ if (!MainActivity.davant) tornaAMaite(app) }, t)
        }, 1200)
    }
}
