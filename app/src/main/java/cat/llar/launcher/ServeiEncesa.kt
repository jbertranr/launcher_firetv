package cat.llar.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Obre Cuina quan el Fire TV es desperta del repòs (la pantalla s'encén) i quan arrenca de zero.
 *
 * Fire OS 7 és Android 9: un servei en primer pla pot obrir una pantalla sense cap permís especial
 * (la restricció d'obrir pantalles des del fons arriba amb Android 10). L'avís d'encesa de pantalla
 * (SCREEN_ON) només es rep si algú l'escolta en marxa, per això el servei es queda engegat.
 *
 * No s'obre en prémer la caseta ni en sortir a una altra aplicació (no hi ha cap encesa de pantalla),
 * ni si en despertar ja sona alguna cosa (una altra aplicació reproduint).
 */
class ServeiEncesa : Service() {

    companion object {
        const val PREFS = "ajustos"
        const val CLAU = "obre_en_encendre"
        const val EXTRA_ARRENCADA = "arrencada"
        private const val CANAL = "cuina-encesa"

        fun actiu(c: Context): Boolean =
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLAU, true)

        fun engega(c: Context, arrencada: Boolean = false) {
            if (!actiu(c)) return
            val i = Intent(c, ServeiEncesa::class.java).putExtra(EXTRA_ARRENCADA, arrencada)
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (e: Exception) { }
        }

        fun atura(c: Context) {
            try { c.stopService(Intent(c, ServeiEncesa::class.java)) } catch (e: Exception) { }
        }
    }

    private val ma = Handler(Looper.getMainLooper())
    private var registrat = false

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_ON) {
                ma.removeCallbacksAndMessages(null)
                // El Fire TV s'ha despertat (amb el comandament o el ratolí): si la tele és apagada, s'engega per la xarxa
                TeleLG.desperta(c, true)
                // Deixem que el Fire TV acabi de despertar i torni a la seva pantalla d'inici
                ma.postDelayed({ obreCuina() }, 2500)
            } else if (i.action == Intent.ACTION_SCREEN_OFF) {
                ma.removeCallbacksAndMessages(null)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        posaEnPrimerPla()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(receptor, f)
        registrat = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        posaEnPrimerPla()
        if (!actiu(this)) { stopSelf(); return START_NOT_STICKY }
        if (intent?.getBooleanExtra(EXTRA_ARRENCADA, false) == true) {
            // Arrencada de zero: la pantalla d'inici d'Amazon triga una mica a sortir
            ma.postDelayed({ obreCuina() }, 6000)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ma.removeCallbacksAndMessages(null)
        if (registrat) { try { unregisterReceiver(receptor) } catch (e: Exception) { } }
        registrat = false
        super.onDestroy()
    }

    private fun obreCuina() {
        if (!actiu(this)) return
        val so = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (so.isMusicActive) return // ja hi ha alguna cosa en marxa: no la tapem
        try {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("encesa", true)) // en encendre la tele, maite TV torna a la Maite
        } catch (e: Exception) { }
    }

    private fun posaEnPrimerPla() {
        val n: Notification = if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CANAL) == null) {
                nm.createNotificationChannel(NotificationChannel(CANAL, "Obre maite TV en encendre", NotificationManager.IMPORTANCE_MIN))
            }
            Notification.Builder(this, CANAL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setPriority(Notification.PRIORITY_MIN)
        }.setSmallIcon(R.mipmap.icona)
            .setContentTitle("maite TV")
            .setContentText("maite TV s'obrirà sola en encendre la tele")
            .setOngoing(true)
            .build()
        startForeground(46, n)
    }
}

/** En arrencar el Fire TV de zero, engega el servei, que obre Cuina. */
class ArrencadaReceptor : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == "android.intent.action.QUICKBOOT_POWERON") {
            ServeiEncesa.engega(c, arrencada = true)
        }
    }
}
