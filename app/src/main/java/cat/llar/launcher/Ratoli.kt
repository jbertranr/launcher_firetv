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
    /** Proves: el cor de la botonera del navegador desa la pàgina com a recepta (sessió de la Maite) o a les webs (la resta). */
    @Volatile var corRecepta = true
    /** Proves: botonera plegable (la principal té la fletxa i la caseta sempre a la vista, sense cor). */
    @Volatile var botonera = false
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

    /** Cor (m'agrada), dibuixat amb el mateix traç; ple quan la pàgina ja està desada. */
    class Cor(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val c = Path()
        var ple = false
            set(v) { field = v; invalidate() }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.strokeWidth = w * 0.11f
            c.reset()
            c.moveTo(w * 0.5f, h * 0.86f)
            c.cubicTo(w * 0.1f, h * 0.6f, w * 0.02f, h * 0.36f, w * 0.18f, h * 0.22f)
            c.cubicTo(w * 0.32f, h * 0.1f, w * 0.46f, h * 0.18f, w * 0.5f, h * 0.32f)
            c.cubicTo(w * 0.54f, h * 0.18f, w * 0.68f, h * 0.1f, w * 0.82f, h * 0.22f)
            c.cubicTo(w * 0.98f, h * 0.36f, w * 0.9f, h * 0.6f, w * 0.5f, h * 0.86f)
            c.close()
        }
        override fun onDraw(cv: Canvas) {
            if (ple) { p.style = Paint.Style.FILL; p.color = Color.parseColor("#FF5A6E"); cv.drawPath(c, p) }
            p.style = Paint.Style.STROKE; p.color = if (ple) Color.parseColor("#FF5A6E") else Color.WHITE; cv.drawPath(c, p)
        }
    }

    /** Botonera flotant a dalt a l'esquerra. Plegada només es veu la fletxa d'enrere (rodona, una mica transparent);
     *  en posar-hi el ratolí a sobre es desplega cap a la dreta amb la caseta (tornar a l'inici) i el cor (desar la pàgina).
     *  Surt en moure el ratolí i s'amaga sola al cap de 3 segons, si el punter no hi és a sobre. */
    class BotoEnrere(ctx: Context, private val arrel: FrameLayout, enrere: () -> Unit, inici: (() -> Unit)? = null,
                     private val cor: (() -> Unit)? = null, private val corVisible: () -> Boolean = { true },
                     private val corPle: () -> Boolean = { false }) {
        private val dens = ctx.resources.displayMetrics.density
        private fun dp(v: Int) = (v * dens).toInt()
        private val fila = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        private val fonsFila = GradientDrawable().apply { cornerRadius = 999f; setColor(Color.TRANSPARENT) }
        private val extres = mutableListOf<View>()
        private var botoCor: View? = null
        private var dibuixCor: Cor? = null
        private var desplegada = false
        private fun boto(ctx: Context, dibuix: View, primer: Boolean, fer: () -> Unit): View {
            val vista = FrameLayout(ctx)
            val fons = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#B816234A")) }
            vista.background = fons
            vista.addView(dibuix, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            vista.isFocusable = false
            vista.setOnClickListener { fer() }
            vista.setOnHoverListener { _, e ->
                val dins = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
                fons.setColor(Color.parseColor(if (dins) "#FF3A4A72" else "#B816234A"))
                false
            }
            fila.addView(vista, android.widget.LinearLayout.LayoutParams(dp(30), dp(30)).apply { if (!primer) leftMargin = dp(10) })
            if (!primer) { vista.visibility = View.GONE; extres.add(vista) }
            return vista
        }
        private val amaga = Runnable {
            fila.animate().alpha(0f).setDuration(400).withEndAction { fila.visibility = View.GONE; plega() }
        }
        init {
            fila.background = fonsFila
            fila.setPadding(dp(4), dp(4), dp(4), dp(4))
            fila.visibility = View.GONE
            boto(ctx, Fletxa(ctx), true, enrere)
            if (inici != null && caseta) boto(ctx, Caseta(ctx), false, inici)
            if (cor != null && botonera) {
                val d = Cor(ctx); dibuixCor = d
                botoCor = boto(ctx, d, false) { cor?.invoke(); refrescaCor() }
            }
            arrel.addView(fila, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(14), dp(14), 0, 0) })
            // A la principal no es plega: la fletxa i la caseta sempre juntes, com a la 1.38
            if (!botonera) for (v in extres) v.visibility = View.VISIBLE
        }
        private fun desplega() {
            if (!botonera || desplegada || extres.isEmpty()) return
            desplegada = true
            for (v in extres) { v.visibility = View.VISIBLE; v.alpha = 0f; v.animate().alpha(1f).setDuration(150) }
            botoCor?.visibility = if (corVisible()) View.VISIBLE else View.GONE
            dibuixCor?.ple = corPle()
            fonsFila.setColor(Color.parseColor("#9910162E"))
        }
        private fun plega() {
            if (!botonera || !desplegada) return
            desplegada = false
            for (v in extres) v.visibility = View.GONE
            fonsFila.setColor(Color.TRANSPARENT)
        }
        /** El cor es torna a pintar (ple o buit) segons si la pàgina ja està desada. */
        fun refrescaCor() { dibuixCor?.ple = corPle() }
        /** Cridar-ho amb cada moviment del ratolí. */
        fun mou(ev: MotionEvent) {
            if (!actiu || !esRatoli(ev)) return
            fila.animate().cancel()
            if (fila.visibility != View.VISIBLE) { fila.alpha = 0f; fila.visibility = View.VISIBLE }
            fila.alpha = 0.9f
            fila.bringToFront()
            // Punter a sobre de la botonera (amb una mica de marge): es desplega i no s'amaga
            val loc = IntArray(2); fila.getLocationOnScreen(loc)
            val m = dp(12)
            val dins = fila.width > 0 && ev.rawX >= loc[0] - m && ev.rawX <= loc[0] + fila.width + m &&
                ev.rawY >= loc[1] - m && ev.rawY <= loc[1] + fila.height + m
            if (dins) desplega() else plega()
            fila.removeCallbacks(amaga)
            if (!dins) fila.postDelayed(amaga, 3000)
        }
    }
}
