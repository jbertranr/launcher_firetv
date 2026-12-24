package cat.llar.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Proves: fa sonar un to de 3 s demanant que surti per la tele (HDMI) encara que hi hagi un altaveu Bluetooth connectat. */
object ProvaSo {
    private fun nom(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_HDMI -> "tele (HDMI)"
        AudioDeviceInfo.TYPE_HDMI_ARC -> "tele (HDMI ARC)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "altaveu Bluetooth"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "altaveu intern"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        else -> "altre ($t)"
    }

    /** Torna un text curt: quines sortides hi ha i per on ha dit Android que sonava el to. */
    fun toTele(ctx: Context): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sortides = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val tele = sortides.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
        val bt = sortides.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        val fm = 44100; val n = fm * 3
        val mostres = ShortArray(n) { i ->
            val env = minOf(1.0, minOf(i, n - i) / 4410.0)
            (sin(2 * PI * 660 * i / fm) * 9000 * env).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(fm).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(n * 2).build()
        track.write(mostres, 0, n)
        val triat = if (tele != null) track.setPreferredDevice(tele) else false
        track.play()
        Thread.sleep(400)
        val ruta = track.routedDevice?.let { nom(it.type) } ?: "desconeguda"
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ try { track.stop(); track.release() } catch (e: Exception) {} }, 3300)
        return "Sortides: " + sortides.joinToString(", ") { nom(it.type) } +
            ". Altaveu Bluetooth connectat: " + (if (bt) "sí" else "no") +
            ". Demanat per la tele: " + (if (triat) "sí" else "no") + ". Android diu que sona per: " + ruta + "."
    }
}
