package ec.jat.impresion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.IOException

/** Un PDF o una foto abiertos, colocados en la hoja. La vista previa y la impresión usan este mismo dibujo. */
class Documento(a: Archivo, private val papel: Papel, topeFoto: Int = 4000, private val escala: Float = 1f) : Closeable {
    private val pdf: PdfRenderer? = if (!a.esPdf) null else try {
        val fd = ParcelFileDescriptor.open(a.ruta, ParcelFileDescriptor.MODE_READ_ONLY)
        try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
    } catch (_: SecurityException) { throw IOException("El PDF tiene clave: ábrelo y guárdalo sin clave")
    } catch (_: IOException) { throw IOException("El PDF está dañado o no se puede abrir") }

    private val foto: Bitmap? = if (a.esPdf) null else Impresion.cargarFoto(a.ruta, topeFoto)

    val hojas: Int = pdf?.pageCount ?: 1

    /** Pinta en [bmp] la hoja [i] a [k] píxeles por punto, desde la fila [y]. */
    fun dibujar(bmp: Bitmap, i: Int, k: Float, y: Int = 0, paraImprimir: Boolean = false) {
        bmp.eraseColor(Color.WHITE)
        if (foto != null) {
            Canvas(bmp).drawBitmap(foto, colocar(foto.width, foto.height, 14f, true, k, y), Paint(Paint.FILTER_BITMAP_FLAG))
        } else pdf!!.openPage(i).use { p ->
            p.render(bmp, null, colocar(p.width, p.height, 0f, false, k, y),
                if (paraImprimir) PdfRenderer.Page.RENDER_MODE_FOR_PRINT else PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    /** Centra en el papel; si está acostada la gira. Las fotos se agrandan; los PDF solo se achican si no entran. */
    private fun colocar(w: Int, h: Int, margen: Float, agrandar: Boolean, k: Float, y: Int): Matrix {
        val girar = w > h
        val a = (if (girar) h else w).toFloat(); val b = (if (girar) w else h).toFloat()
        var s = minOf((papel.ancho - 2 * margen) / a, (papel.alto - 2 * margen) / b)
        if (!agrandar && s > 0.98f) s = 1f
        s *= escala
        // Un PDF achicado empieza arriba, como una hoja normal; lo demás va al centro
        val cy = if (!agrandar && !girar && escala < 1f) papel.alto * escala / 2 else papel.alto / 2f
        return Matrix().apply {
            postTranslate(-w / 2f, -h / 2f)
            if (girar) postRotate(90f)
            postScale(s, s)
            postTranslate(papel.ancho / 2f, cy)
            postScale(k, k)
            postTranslate(0f, -y.toFloat())
        }
    }

    /** Hoja completa como imagen de [ancho] píxeles. */
    fun imagen(i: Int, ancho: Int, paraImprimir: Boolean = false): Bitmap {
        val k = ancho.toFloat() / papel.ancho
        return Bitmap.createBitmap(ancho, Math.round(papel.alto * k), Bitmap.Config.ARGB_8888).also { dibujar(it, i, k, 0, paraImprimir) }
    }

    /** Hoja que se lee por franjas a la resolución de la impresora. */
    fun hoja(i: Int, dpi: Int): Hoja {
        val w = papel.px(papel.ancho, dpi)
        return Hoja(w, papel.px(papel.alto, dpi)) { y, n, px ->
            val bmp = Bitmap.createBitmap(w, n, Bitmap.Config.ARGB_8888)
            try { dibujar(bmp, i, dpi / 72f, y, true); bmp.getPixels(px, 0, w, 0, 0, w, n) } finally { bmp.recycle() }
        }
    }

    override fun close() { pdf?.close(); foto?.recycle() }
}
