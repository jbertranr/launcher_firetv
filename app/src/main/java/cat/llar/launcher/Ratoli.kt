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

/**
 * Proves: ús amb ratolí. El botó dret obre les opcions del que hi ha sota el punter (com el botó ☰);
 * l'Enrere és un botó visible: al reproductor i al navegador, el flotant d'aquí.
 * La pàgina diu si és a Proves (Pont.modeRatoli); fins aleshores la principal queda tal com era.
 */
object Ratoli {
    /** Ara mateix es fa servir la zona de Proves (ho diu la pàgina). */
    @Volatile var actiu = false
    /** Proves: al costat de l'Enrere surt la caseta per tornar a l'inici (ho diu la pàgina). */
    @Volatile var caseta = false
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

    /** Fletxa d'enrere, dibuixada (sense imatges ni lletres especials). */
    private class Fletxa(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val c = Path()
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.strokeWidth = w * 0.13f
            p.strokeWidth = w * 0.11f
            // Fletxa d'enrere: punta a l'esquerra i tija
            c.reset(); c.moveTo(w * 0.5f, h * 0.18f); c.lineTo(w * 0.18f, h * 0.5f); c.lineTo(w * 0.5f, h * 0.82f)
            c.moveTo(w * 0.2f, h * 0.5f); c.lineTo(w * 0.84f, h * 0.5f)
        }
        override fun onDraw(cv: Canvas) { cv.drawPath(c, p) }
    }

    /** Caseta (tornar a l'inici), dibuixada amb el mateix traç que la fletxa. */
    private class Caseta(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val c = Path()
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.strokeWidth = w * 0.11f
            // Teulada i parets, amb la porta al mig
            c.reset()
            c.moveTo(w * 0.12f, h * 0.48f); c.lineTo(w * 0.5f, h * 0.14f); c.lineTo(w * 0.88f, h * 0.48f)
            c.moveTo(w * 0.24f, h * 0.38f); c.lineTo(w * 0.24f, h * 0.86f); c.lineTo(w * 0.76f, h * 0.86f); c.lineTo(w * 0.76f, h * 0.38f)
            c.moveTo(w * 0.42f, h * 0.86f); c.lineTo(w * 0.42f, h * 0.62f); c.lineTo(w * 0.58f, h * 0.62f); c.lineTo(w * 0.58f, h * 0.86f)
        }
        override fun onDraw(cv: Canvas) { cv.drawPath(c, p) }
    }

    /** Caseta: tanca aquesta pantalla i les que hi hagi entremig, i maite TV torna a l'escriptori inicial. */
    fun anaInici(act: android.app.Activity) {
        val i = android.content.Intent(act, MainActivity::class.java)
            .putExtra("inici", true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        act.startActivity(i)
        act.finish()
    }

    /** Botó Enrere flotant a dalt a l'esquerra: rodó, només la fletxa, una mica transparent; al costat, la caseta
     *  per tornar de cop a l'inici. Surten en moure el ratolí i s'amaguen sols al cap de 3 segons. */
    class BotoEnrere(ctx: Context, private val arrel: FrameLayout, enrere: () -> Unit, inici: (() -> Unit)? = null) {
        private val dens = ctx.resources.displayMetrics.density
        private fun dp(v: Int) = (v * dens).toInt()
        private val vistes = mutableListOf<View>()
        private fun boto(ctx: Context, dibuix: View, esquerra: Int, fer: () -> Unit) {
            val vista = FrameLayout(ctx)
            val fons = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#B816234A")) }
            vista.background = fons
            vista.addView(dibuix, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            vista.visibility = View.GONE
            vista.isFocusable = false
            vista.setOnClickListener { fer() }
            vista.setOnHoverListener { v, e ->
                val dins = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
                fons.setColor(Color.parseColor(if (dins) "#FF3A4A72" else "#B816234A"))
                v.alpha = if (dins) 1f else 0.85f
                false
            }
            arrel.addView(vista, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.START).apply { setMargins(dp(esquerra), dp(18), 0, 0) })
            vistes.add(vista)
        }
        private val amaga = Runnable {
            for (v in vistes) v.animate().alpha(0f).setDuration(400).withEndAction { v.visibility = View.GONE }
        }
        init {
            boto(ctx, Fletxa(ctx), 18, enrere)
            if (inici != null && caseta) boto(ctx, Caseta(ctx), 58, inici)
        }
        /** Cridar-ho amb cada moviment del ratolí. */
        fun mou(ev: MotionEvent) {
            if (!actiu || !esRatoli(ev)) return
            for (v in vistes) {
                if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.visibility = View.VISIBLE; v.animate().alpha(0.85f).setDuration(150) }
                v.bringToFront()
            }
            val p = vistes[0]
            p.removeCallbacks(amaga); p.postDelayed(amaga, 3000)
        }
    }
}
