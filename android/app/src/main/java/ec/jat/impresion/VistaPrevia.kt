package ec.jat.impresion

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.concurrent.Executors

/** Muestra cómo va a salir cada hoja: flechas para pasar de hoja y, al tocarla, se ve grande. */
@SuppressLint("ViewConstructor")
class VistaPrevia(private val act: Activity) : LinearLayout(act) {
    private val hilo = Executors.newSingleThreadExecutor()
    private var hojas: List<Pair<Archivo, Int>> = emptyList()
    private var actual = 0
    private var gris = false
    private var papel = Papel.A4
    private var archivos: List<Archivo> = emptyList()
    @Volatile private var turno = 0

    private val titulo = act.texto("Así va a salir", 20f, TEXTO, true).apply { setPadding(0, act.dp(14), 0, act.dp(8)) }
    private val imagen = ImageView(act).apply {
        background = fondoRedondo(0xFFFFFFFF.toInt(), 0f, act.dp(1), 0xFFB9BDC6.toInt())
        val b = act.dp(1); setPadding(b, b, b, b)
        contentDescription = "Vista previa de la hoja"
        setOnClickListener { verGrande() }
    }
    private val numero = act.texto("", 18f, TEXTO, true).apply { gravity = Gravity.CENTER }
    private var tamano = Almacen.tamano(act)
    private val tTamano = act.texto("", 24f, TEXTO, true).apply { gravity = Gravity.CENTER }
    private val antes = act.boton("◀") { mover(-1) }
    private val despues = act.boton("▶") { mover(1) }

    init {
        orientation = VERTICAL
        visibility = View.GONE
        addView(titulo)
        addView(imagen, LayoutParams(act.dp(240), act.dp(340)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(antes, LayoutParams(act.dp(64), -2))
            addView(numero, LayoutParams(0, -2, 1f))
            addView(despues, LayoutParams(act.dp(64), -2))
        }, LayoutParams(-1, -2).apply { topMargin = act.dp(10) })
        addView(act.texto("Toca la hoja para verla grande", 16f, GRIS).apply { gravity = Gravity.CENTER; setPadding(0, act.dp(6), 0, 0) })
        addView(act.texto("Tamaño de la letra", 19f, TEXTO).apply { setPadding(0, act.dp(16), 0, act.dp(6)) })
        addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(act.boton("A −") { cambiarTamano(-10) }.apply { contentDescription = "Letra más pequeña" }, LayoutParams(act.dp(84), -2))
            addView(tTamano, LayoutParams(0, -2, 1f))
            addView(act.boton("A +") { cambiarTamano(10) }.apply { contentDescription = "Letra más grande" }, LayoutParams(act.dp(84), -2))
        })
        pintarTamano()
    }

    private fun cambiarTamano(d: Int) {
        val n = (tamano + d).coerceIn(40, 100)
        if (n == tamano) return
        tamano = n
        Almacen.setTamano(act, n)
        pintarTamano()
        if (hojas.isNotEmpty()) pintar()
    }

    private fun pintarTamano() { tTamano.text = if (tamano == 100) "Normal" else "$tamano %" }

    fun mostrar(lista: List<Archivo>, p: Papel) {
        if (hilo.isShutdown || (lista == archivos && p === papel)) return
        archivos = ArrayList(lista); papel = p
        visibility = if (lista.isEmpty()) View.GONE else View.VISIBLE
        val t = ++turno
        imagen.setImageDrawable(null); hojas = emptyList(); actual = 0
        antes.visibility = View.INVISIBLE; despues.visibility = View.INVISIBLE
        numero.text = "Cargando…"
        if (lista.isEmpty()) return
        val copia = archivos
        hilo.execute {
            val r = ArrayList<Pair<Archivo, Int>>()
            for (a in copia) {
                val n = if (!a.esPdf) 1 else try { Documento(a, p).use { it.hojas } } catch (_: Exception) { 1 }
                for (i in 0 until n) r.add(Pair(a, i))
            }
            act.runOnUiThread { if (t == turno) { hojas = r; pintar() } }
        }
    }

    fun setGris(v: Boolean) { gris = v; imagen.colorFilter = filtro() }

    private fun filtro() = if (gris) ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) else null

    private fun mover(d: Int) {
        val n = actual + d
        if (n in hojas.indices) { actual = n; pintar() }
    }

    private fun pintar() {
        antes.visibility = if (actual > 0) View.VISIBLE else View.INVISIBLE
        despues.visibility = if (actual < hojas.size - 1) View.VISIBLE else View.INVISIBLE
        numero.text = "Hoja ${actual + 1} de ${hojas.size}"
        dibujar(act.dp(240) * 3 / 2, { imagen.setImageBitmap(it) }, { imagen.setImageDrawable(null); numero.text = it })
    }

    private fun dibujar(ancho: Int, listo: (Bitmap) -> Unit, falla: (String) -> Unit) {
        val (a, i) = hojas.getOrNull(actual) ?: return
        val t = ++turno; val p = papel; val e = tamano / 100f
        hilo.execute {
            if (t != turno) return@execute // ya pidió otra hoja
            var error = "No se pudo mostrar"
            val b = try { Documento(a, p, ancho * 2, e).use { it.imagen(i, ancho) } }
            catch (e: Exception) { error = e.message ?: error; null } catch (_: OutOfMemoryError) { null }
            act.runOnUiThread { if (t == turno && !act.isDestroyed) { if (b != null) listo(b) else falla(error) } }
        }
    }

    private fun verGrande() {
        if (hojas.isEmpty() || imagen.drawable == null) return
        val zoom = ImagenZoom(act).apply { colorFilter = filtro() }
        val d = Dialog(act, android.R.style.Theme_Material_Light_NoActionBar)
        d.setContentView(LinearLayout(act).apply {
            orientation = VERTICAL; setBackgroundColor(0xFF4A4D54.toInt())
            addView(zoom, LayoutParams(-1, 0, 1f))
            addView(act.texto("Separa dos dedos o toca dos veces para ampliar", 16f, 0xFFFFFFFF.toInt()).apply {
                gravity = Gravity.CENTER; setPadding(0, act.dp(8), 0, 0)
            })
            addView(act.boton("Cerrar", true) { d.dismiss() }, LayoutParams(-1, -2).apply { val m = act.dp(14); setMargins(m, m, m, m) })
        })
        d.show()
        dibujar(act.resources.displayMetrics.widthPixels * 2, { zoom.setImageBitmap(it) }, { d.dismiss() })
    }

    fun cerrar() { turno++; hilo.shutdownNow() }
}

/** Imagen que se amplía con dos dedos (o doble toque) y se mueve con uno. */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor", "AppCompatCustomView")
class ImagenZoom(c: Context) : ImageView(c) {
    private var base = 1f; private var z = 1f; private var x = 0f; private var y = 0f
    private val pinza = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { ampliar(z * d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val dedo = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean { ampliar(if (z > 1.2f) 1f else 2.5f, e.x, e.y); return true }
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean { x -= dx; y -= dy; aplicar(); return true }
    })

    init { scaleType = ScaleType.MATRIX }

    override fun onTouchEvent(e: MotionEvent): Boolean { pinza.onTouchEvent(e); dedo.onTouchEvent(e); return true }
    override fun setImageBitmap(b: Bitmap?) { super.setImageBitmap(b); aplicar() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); aplicar() }

    private fun ampliar(nuevo: Float, fx: Float, fy: Float) {
        val n = nuevo.coerceIn(1f, 6f); val f = n / z
        x = fx - (fx - x) * f; y = fy - (fy - y) * f; z = n
        aplicar()
    }

    private fun aplicar() {
        val d = drawable ?: return
        if (width == 0) return
        base = minOf(width.toFloat() / d.intrinsicWidth, height.toFloat() / d.intrinsicHeight)
        val w = d.intrinsicWidth * base * z; val h = d.intrinsicHeight * base * z
        x = if (w <= width) (width - w) / 2 else x.coerceIn(width - w, 0f)
        y = if (h <= height) (height - h) / 2 else y.coerceIn(height - h, 0f)
        imageMatrix = Matrix().apply { setScale(base * z, base * z); postTranslate(x, y) }
    }
}
