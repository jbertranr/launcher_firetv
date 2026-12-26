package cat.llar.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Proves: ús amb ratolí. El botó dret fa d'Enrere a totes les pantalles (també al reproductor i al navegador),
 * i en aquestes dues un botó «Enrere» flotant surt a la cantonada quan es mou el ratolí.
 * La pàgina diu si és a Proves (Pont.modeRatoli); fins aleshores la principal queda tal com era.
 */
object Ratoli {
    /** Ara mateix es fa servir la zona de Proves (ho diu la pàgina). */
    @Volatile var actiu = false
    @Volatile private var ultim = 0L

    private fun esRatoli(ev: MotionEvent) = ev.isFromSource(InputDevice.SOURCE_MOUSE)

    private fun ambDret(ev: MotionEvent): Boolean {
        if (ev.buttonState and MotionEvent.BUTTON_SECONDARY != 0) return true
        return Build.VERSION.SDK_INT >= 23 &&
            (ev.actionMasked == MotionEvent.ACTION_BUTTON_PRESS || ev.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) &&
            ev.actionButton and MotionEvent.BUTTON_SECONDARY != 0
    }

    /** Fa poc que el botó dret ha fet Enrere: si el sistema n'envia un altre pel seu compte, no compta. */
    fun enrereRecent() = SystemClock.uptimeMillis() - ultim < 700

    /** Un vigilant per pantalla: s'empassa els clics del botó dret i, un cop per clic, crida «enrere». */
    class Vigilant(private val enrere: () -> Unit) {
        private var premut = false
        private fun dispara() {
            val t = SystemClock.uptimeMillis()
            if (t - ultim > 400) { ultim = t; enrere() }
        }
        /** Cert si l'esdeveniment era del botó dret (i ja s'ha fet servir). */
        fun tracta(ev: MotionEvent): Boolean {
            if (!actiu || !esRatoli(ev)) return false
            val a = ev.actionMasked
            if (premut) {
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) premut = false
                return true
            }
            if (!ambDret(ev)) return false
            when (a) {
                MotionEvent.ACTION_DOWN -> { premut = true; dispara() }
                MotionEvent.ACTION_BUTTON_PRESS -> dispara()
            }
            return true
        }
    }

    private var icona: android.view.PointerIcon? = null

    /** Punter modern (Proves): fletxa blanca de puntes arrodonides, vora fosca fina i una ombra suau.
     *  Substitueix el punter del sistema, que a la tele es veu antiquat. */
    fun punter(ctx: Context): android.view.PointerIcon? {
        if (!actiu || Build.VERSION.SDK_INT < 24) return null
        icona?.let { return it }
        val d = ctx.resources.displayMetrics.density.coerceAtLeast(1.5f)
        val k = d * 0.95f
        val w = (26 * k).toInt(); val h = (34 * k).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ox = 3 * k; val oy = 2 * k
        val cami = Path().apply {
            moveTo(ox, oy)
            lineTo(ox, oy + 21 * k)
            lineTo(ox + 5.2f * k, oy + 16.4f * k)
            lineTo(ox + 8.6f * k, oy + 24.4f * k)
            lineTo(ox + 12.2f * k, oy + 22.9f * k)
            lineTo(ox + 8.9f * k, oy + 15.2f * k)
            lineTo(ox + 15.6f * k, oy + 15.2f * k)
            close()
        }
        val ombra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 0, 0, 0); style = Paint.Style.FILL
            maskFilter = android.graphics.BlurMaskFilter(2.4f * k, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        c.save(); c.translate(0.6f * k, 1.6f * k); c.drawPath(cami, ombra); c.restore()
        val ple = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL; pathEffect = android.graphics.CornerPathEffect(1.6f * k) }
        val vora = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B2230"); style = Paint.Style.STROKE; strokeWidth = 1.4f * k
            strokeJoin = Paint.Join.ROUND; pathEffect = android.graphics.CornerPathEffect(1.6f * k)
        }
        c.drawPath(cami, ple); c.drawPath(cami, vora)
        icona = android.view.PointerIcon.create(bmp, ox, oy)
        return icona
    }

    /** Fletxa cap a l'esquerra, dibuixada (sense imatges ni lletres especials). */
    private class Fletxa(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val c = Path()
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.strokeWidth = w * 0.13f
            c.reset(); c.moveTo(w * 0.62f, h * 0.2f); c.lineTo(w * 0.3f, h * 0.5f); c.lineTo(w * 0.62f, h * 0.8f)
        }
        override fun onDraw(cv: Canvas) { cv.drawPath(c, p) }
    }

    /** Botó «Enrere» flotant a dalt a l'esquerra: surt en moure el ratolí i s'amaga sol al cap de 3 segons. */
    class BotoEnrere(ctx: Context, arrel: FrameLayout, enrere: () -> Unit) {
        private val dens = ctx.resources.displayMetrics.density
        private fun dp(v: Int) = (v * dens).toInt()
        private val vista = LinearLayout(ctx)
        private val amaga = Runnable { vista.animate().alpha(0f).setDuration(400).withEndAction { vista.visibility = View.GONE } }
        init {
            vista.orientation = LinearLayout.HORIZONTAL
            vista.gravity = Gravity.CENTER_VERTICAL
            vista.setPadding(dp(12), dp(8), dp(18), dp(8))
            vista.background = GradientDrawable().apply { setColor(Color.parseColor("#E6101418")); cornerRadius = dp(22).toFloat(); setStroke(dp(1), Color.parseColor("#40FFFFFF")) }
            vista.addView(Fletxa(ctx), LinearLayout.LayoutParams(dp(20), dp(20)))
            val t = TextView(ctx); t.text = "Enrere"; t.setTextColor(Color.WHITE); t.textSize = 15f; t.setPadding(dp(8), 0, 0, 0)
            vista.addView(t)
            vista.visibility = View.GONE
            vista.isFocusable = false
            vista.setOnClickListener { enrere() }
            vista.setOnHoverListener { v, e ->
                val dins = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
                (v.background as? GradientDrawable)?.setColor(Color.parseColor(if (dins) "#FFEA5B2A" else "#E6101418"))
                false
            }
            arrel.addView(vista, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(24), dp(20), 0, 0) })
        }
        /** Cridar-ho amb cada moviment del ratolí. */
        fun mou(ev: MotionEvent) {
            if (!actiu || !esRatoli(ev)) return
            if (vista.visibility != View.VISIBLE) { vista.alpha = 0f; vista.visibility = View.VISIBLE; vista.animate().alpha(1f).setDuration(150) }
            vista.bringToFront()
            vista.removeCallbacks(amaga); vista.postDelayed(amaga, 3000)
        }
    }
}
