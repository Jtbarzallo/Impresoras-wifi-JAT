package ec.jat.impresion

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.concurrent.thread

class Archivo(val ruta: File, val nombre: String, val esPdf: Boolean)
class Opciones(val copias: Int, val color: Boolean, val dosCaras: Boolean, val escala: Float = 1f)
/** [otroFormato]: la impresora rechazó el tipo de archivo; vale la pena probar con otro. */
class Resultado(val nombre: String, val ok: Boolean, val detalle: String, val otroFormato: Boolean = false)

object Impresion {

    private val EXT_FOTOS = listOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")

    /** Copia el archivo elegido a la memoria de la app (así sigue disponible aunque Android cierre el permiso). */
    fun copiarEntrada(c: Context, uri: Uri): Archivo? {
        try {
            var nombre = "documento"
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) nombre = it.getString(0) ?: nombre
            }
            val tipo = c.contentResolver.getType(uri) ?: ""
            val ext = nombre.substringAfterLast('.', "").lowercase()
            val esPdf = tipo == "application/pdf" || ext == "pdf"
            val esFoto = tipo.startsWith("image/") || ext in EXT_FOTOS
            if (!esPdf && !esFoto) return null

            val dir = File(c.cacheDir, "entrada").apply { mkdirs() }
            val destino = File(dir, System.currentTimeMillis().toString() + "_" + nombre.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            c.contentResolver.openInputStream(uri)!!.use { i -> FileOutputStream(destino).use { o -> i.copyTo(o) } }
            return Archivo(destino, nombre, esPdf)
        } catch (e: Exception) {
            registrarError(c, "copiarEntrada: $e")
            return null
        }
    }

    fun limpiarEntrada(c: Context) {
        File(c.cacheDir, "entrada").listFiles()?.forEach { it.delete() }
        File(c.cacheDir, "trabajo").listFiles()?.forEach { it.delete() }
        File(c.cacheDir, "android").listFiles()?.forEach { it.delete() }
    }

    /**
     * Manda todos los archivos a la impresora. Se llama desde un hilo aparte.
     * [progreso] recibe textos como "Enviando 2 de 3…".
     */
    fun imprimir(c: Context, imp: Impresora, archivos: List<Archivo>, op: Opciones, progreso: (String) -> Unit): List<Resultado> {
        val resultados = ArrayList<Resultado>()

        // 1. Comprobar que la impresora sigue ahí y refrescar lo que acepta
        progreso("Conectando con " + imp.nombre + "…")
        val sonda = try { IppCliente.sondear(imp.host, imp.puerto, imp.tls, imp.ruta) } catch (_: Exception) { null }
        if (sonda == null) {
            val msg = "No encuentro la impresora en " + imp.host + ". Revisa que esté encendida y en el mismo WiFi. " +
                "Si cambió de dirección, búscala de nuevo en Impresoras."
            for (a in archivos) resultados.add(anotar(c, imp, a.nombre, op, false, msg))
            return resultados
        }
        imp.actualizar(sonda.first, sonda.second)
        Almacen.guardarImpresora(c, imp)
        val cli = sonda.first
        if (sonda.second.booleano("printer-is-accepting-jobs") == false) {
            val msg = "La impresora no está recibiendo trabajos. Revisa papel, tapa y tinta."
            for (a in archivos) resultados.add(anotar(c, imp, a.nombre, op, false, msg))
            return resultados
        }

        // 2. Imprimir cada archivo
        for ((n, a) in archivos.withIndex()) {
            val etiqueta = if (archivos.size > 1) "Archivo ${n + 1} de ${archivos.size}: " else ""
            val r = try {
                imprimirArchivo(c, imp, cli, a, op) { progreso(etiqueta + it) }
            } catch (e: ConnectException) {
                Resultado(a.nombre, false, "Se perdió la conexión con la impresora")
            } catch (e: SocketTimeoutException) {
                Resultado(a.nombre, false, "La impresora tardó demasiado en contestar")
            } catch (e: UnknownHostException) {
                Resultado(a.nombre, false, "No se encontró la impresora en la red")
            } catch (e: IppHttpError) {
                Resultado(a.nombre, false, "La impresora rechazó el pedido (código " + e.codigo + ")")
            } catch (e: OutOfMemoryError) {
                Resultado(a.nombre, false, "El archivo es muy pesado para este celular")
            } catch (e: Exception) {
                registrarError(c, "imprimir ${a.nombre}: $e")
                Resultado(a.nombre, false, e.message ?: "Error al imprimir")
            }
            resultados.add(anotar(c, imp, r.nombre, op, r.ok, r.detalle))
        }
        File(c.cacheDir, "trabajo").listFiles()?.forEach { it.delete() }
        return resultados
    }

    private fun anotar(c: Context, imp: Impresora, nombre: String, op: Opciones, ok: Boolean, detalle: String): Resultado {
        Almacen.anotar(c, Registro(System.currentTimeMillis(), nombre, imp.nombre, op.copias, ok, detalle))
        return Resultado(nombre, ok, detalle)
    }

    private fun imprimirArchivo(c: Context, imp: Impresora, cli: IppCliente, a: Archivo, op: Opciones, progreso: (String) -> Unit): Resultado {
        val trabajo = File(c.cacheDir, "trabajo").apply { mkdirs() }
        val idiomas = imp.idiomas()
        // Las fotos van mejor como JPEG; los PDF, tal cual. Si la impresora rechaza un formato se prueba el siguiente.
        val orden = if (a.esPdf) idiomas.keys.toList() else idiomas.keys.sortedBy { it != Idioma.JPEG }
        var r = Resultado(a.nombre, false, "Tu impresora usa un formato propio (" +
            imp.formatos.joinToString(", ") { it.substringAfter('/') } + "). Toca \"Imprimir con Android\".")
        for (i in orden) {
            progreso("Preparando " + a.nombre + "…")
            r = enIdioma(c, imp, cli, a, op, i, idiomas.getValue(i), trabajo, progreso)
            if (!r.otroFormato) break
            registrarError(c, "${imp.modelo}: rechazó ${a.nombre} como $i")
        }
        return r
    }

    private fun enIdioma(c: Context, imp: Impresora, cli: IppCliente, a: Archivo, op: Opciones, i: Idioma, mime: String,
                         trabajo: File, progreso: (String) -> Unit): Resultado {
        if (i == Idioma.PDF) {
            val pdf = pdfListo(a, imp.papel, op, trabajo)
            progreso("Enviando " + a.nombre + "…")
            return enviar(imp, cli, a.nombre, mime, pdf, op, false, progreso)
        }
        if (i == Idioma.JPEG && !a.esPdf && op.escala == 1f) {
            progreso("Enviando " + a.nombre + "…")
            return enviar(imp, cli, a.nombre, mime, fotoAJpeg(a.ruta, File(trabajo, "foto.jpg")), op, true, progreso)
        }
        Documento(a, imp.papel, escala = op.escala).use { doc ->
            if (doc.hojas == 0) return Resultado(a.nombre, false, "El PDF no tiene hojas")
            if (i == Idioma.JPEG) {
                // Cada hoja va como una foto
                for (n in 0 until doc.hojas) {
                    progreso("Enviando hoja ${n + 1} de ${doc.hojas}…")
                    val f = hojaAJpeg(doc, n, File(trabajo, "hoja.jpg"), ancho = if (op.escala < 1f) 2480 else 1654)
                    val r = enviar(imp, cli, a.nombre + " (hoja ${n + 1})", mime, f, op, true, progreso)
                    if (!r.ok) return Resultado(a.nombre, false, "Hoja ${n + 1}: " + r.detalle, r.otroFormato && n == 0)
                }
                return Resultado(a.nombre, true, if (doc.hojas > 1) "Impreso (${doc.hojas} hojas)" else "Impreso")
            }
            val f = File(trabajo, "trabajo.bin")
            convertir(doc, imp, op, i, f, trabajo) { progreso("Preparando hoja $it de ${doc.hojas}…") }
            progreso("Enviando " + a.nombre + "…")
            return enviar(imp, cli, a.nombre, mime, f, op, false, progreso)
        }
    }

    /** Escribe todas las hojas en el idioma de la impresora. */
    private fun convertir(doc: Documento, imp: Impresora, op: Opciones, i: Idioma, destino: File, trabajo: File, hoja: (Int) -> Unit) {
        val papel = imp.papel
        val dos = op.dosCaras && "two-sided-long-edge" in imp.caras
        val total = doc.hojas
        BufferedOutputStream(FileOutputStream(destino), 1 shl 16).use { o ->
            when (i) {
                Idioma.URF, Idioma.PWG -> {
                    val esUrf = i == Idioma.URF
                    val dpis = if (esUrf) imp.urf.firstOrNull { it.startsWith("RS") }?.drop(2)?.split('-')?.mapNotNull { it.toIntOrNull() } ?: emptyList()
                        else imp.pwgPuntos
                    val dpi = if (dpis.isEmpty() || 300 in dpis) 300 else dpis.filter { it >= 200 }.minOrNull() ?: dpis.max()
                    val sabeColor = if (esUrf) "SRGB24" in imp.urf else "srgb_8" in imp.pwgTipos
                    val sabeGris = if (esUrf) "W8" in imp.urf || imp.urf.isEmpty() else "sgray_8" in imp.pwgTipos || imp.pwgTipos.isEmpty()
                    val color = sabeColor && (op.color || !sabeGris)
                    val rev = if (esUrf) when { "DM2" in imp.urf -> "flipped"; "DM3" in imp.urf -> "rotated"; else -> "normal" } else imp.pwgReverso
                    if (esUrf) Raster.inicioUrf(o, total) else Raster.inicioPwg(o)
                    for (n in 0 until total) {
                        hoja(n + 1)
                        val atras = dos && n % 2 == 1
                        val gx = atras && rev == "rotated"; val gy = atras && (rev == "rotated" || rev == "flipped")
                        var h = doc.hoja(n, dpi)
                        if (color && !op.color) h = sinColor(h)
                        if (esUrf) Raster.hojaUrf(o, h, dpi, color, dos, gx, gy)
                        else Raster.hojaPwg(o, h, papel, dpi, color, dos, gx, gy, total)
                    }
                }
                Idioma.PCL -> {
                    val dpi = if (600 in imp.puntos) 600 else 300
                    Raster.inicioPcl(o, papel, dpi, dos)
                    for (n in 0 until total) { hoja(n + 1); Raster.hojaPcl(o, doc.hoja(n, dpi), papel, dpi) }
                    Raster.finPcl(o)
                }
                else -> {
                    Raster.inicioPs(o, papel, dos)
                    for (n in 0 until total) {
                        hoja(n + 1)
                        val j = hojaAJpeg(doc, n, File(trabajo, "hoja.jpg"), !op.color, if (op.escala < 1f) 2480 else 1654)
                        val m = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(j.path, m)
                        j.inputStream().use { Raster.hojaPs(o, it, m.outWidth, m.outHeight, papel) }
                    }
                    Raster.finPs(o)
                }
            }
        }
    }

    private fun sinColor(h: Hoja) = Hoja(h.ancho, h.alto) { y, n, px ->
        h.leer(y, n, px)
        for (k in 0 until n * h.ancho) {
            val p = px[k]
            px[k] = (((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8) * 0x010101
        }
    }

    // ---------- Envío IPP ----------

    private fun cabeceraImpresion(cli: IppCliente, imp: Impresora, nombre: String, mime: String, op: Opciones, ajustar: Boolean, minimo: Boolean): ByteArray {
        val b = Ipp.base(Ipp.OP_IMPRIMIR, cli.uriIpp)
            .texto(Ipp.T_NOMBRE, "job-name", nombre.take(100))
            .texto(Ipp.T_MIME, "document-format", mime)
            .grupo(0x02)
        val copias = op.copias.coerceIn(1, imp.copiasMax.coerceAtLeast(1))
        if (copias > 1) b.entero("copies", copias)
        if (!minimo) {
            if (!op.color && "monochrome" in imp.colores) b.texto(0x44, "print-color-mode", "monochrome")
            if (op.color && "color" in imp.colores) b.texto(0x44, "print-color-mode", "color")
            if (op.dosCaras && "two-sided-long-edge" in imp.caras) b.texto(0x44, "sides", "two-sided-long-edge")
            else if (!op.dosCaras && "one-sided" in imp.caras) b.texto(0x44, "sides", "one-sided")
            if (imp.papelFijo.isNotEmpty() && imp.papelFijo != imp.papel.nombre) b.texto(0x44, "media", imp.papel.nombre)
            if (ajustar && "fit" in imp.escala) b.texto(0x44, "print-scaling", "fit")
        }
        return b.terminar()
    }

    private fun enviar(imp: Impresora, cli: IppCliente, nombre: String, mime: String, archivo: File,
                       op: Opciones, ajustar: Boolean, progreso: (String) -> Unit): Resultado {
        var resp = cli.enviar(cabeceraImpresion(cli, imp, nombre, mime, op, ajustar, false), archivo, 120000)
        if (!resp.ok && (resp.estado == 0x040B || resp.estado == 0x040E)) {
            // No aceptó alguna opción: se reintenta solo con las copias
            resp = cli.enviar(cabeceraImpresion(cli, imp, nombre, mime, op, ajustar, true), archivo, 120000)
        }
        if (!resp.ok) return Resultado(nombre, false, Ipp.mensajeEstado(resp.estado), resp.estado == 0x040A)

        val id = resp.entero("job-id") ?: return Resultado(nombre, true, "Enviado a la impresora")
        return seguir(cli, id, nombre, progreso)
    }

    /** Pregunta a la impresora cómo va el trabajo, hasta unos 40 segundos. */
    private fun seguir(cli: IppCliente, id: Int, nombre: String, progreso: (String) -> Unit): Resultado {
        var vistaImprimiendo = false
        for (i in 0 until 20) {
            try {
                val r = cli.estadoTrabajo(id)
                if (!r.ok) {
                    // 0x0406: la impresora ya no recuerda el trabajo = ya terminó
                    return Resultado(nombre, true, if (r.estado == 0x0406) "Impreso" else "Enviado a la impresora")
                }
                when (r.entero("job-state")) {
                    9 -> return Resultado(nombre, true, "Impreso")
                    7 -> return Resultado(nombre, false, "El trabajo fue cancelado en la impresora")
                    8 -> return Resultado(nombre, false, "La impresora no pudo imprimir: " + razon(r),
                        r.lista("job-state-reasons").any { it.startsWith("unsupported-document-format") || it.startsWith("document-format-error") })
                    6 -> return Resultado(nombre, false, "La impresora se detuvo: " + razon(r))
                    5 -> { vistaImprimiendo = true; progreso("Imprimiendo " + nombre + "…") }
                    else -> progreso("En la cola de la impresora…")
                }
            } catch (_: IOException) {
                return Resultado(nombre, true, "Enviado a la impresora")
            } catch (_: IllegalArgumentException) {
                return Resultado(nombre, true, "Enviado a la impresora")
            }
            Thread.sleep(2000)
        }
        return Resultado(nombre, true, if (vistaImprimiendo) "Imprimiendo" else "Enviado; la impresora lo tiene en cola")
    }

    private fun razon(r: IppRespuesta): String = when (val x = r.texto("job-state-reasons") ?: "") {
        "", "none" -> "revisa papel, tapa y tinta"
        else -> when {
            x.contains("media-empty") || x.contains("media-needed") -> "sin papel"
            x.contains("media-jam") -> "papel atascado"
            x.contains("door-open") || x.contains("cover-open") -> "tapa abierta"
            x.contains("toner") || x.contains("marker") || x.contains("ink") -> "revisa tinta o tóner"
            else -> x
        }
    }

    // ---------- Preparar archivos ----------

    /** Foto → JPEG derecho (según la orientación de la cámara), sobre fondo blanco, de tamaño razonable. */
    private fun fotoAJpeg(origen: File, destino: File): File {
        val bmp = cargarFoto(origen)
        FileOutputStream(destino).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return destino
    }

    fun cargarFoto(origen: File, tope: Int = 4000): Bitmap {
        val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(origen.path, medidas)
        var muestra = 1
        val lado = maxOf(medidas.outWidth, medidas.outHeight)
        while (lado / muestra > tope) muestra *= 2
        val op = BitmapFactory.Options().apply { inSampleSize = muestra }
        val bmp = BitmapFactory.decodeFile(origen.path, op) ?: throw IOException("No se pudo abrir la foto")

        val giro = try {
            when (ExifInterface(origen.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }

        val m = Matrix().apply { if (giro != 0f) postRotate(giro) }
        val girada = if (giro != 0f) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true) else bmp
        // Fondo blanco (las fotos con transparencia saldrían negras en JPEG)
        val sinAlfa = Bitmap.createBitmap(girada.width, girada.height, Bitmap.Config.ARGB_8888)
        Canvas(sinAlfa).apply { drawColor(Color.WHITE); drawBitmap(girada, 0f, 0f, null) }
        if (girada !== bmp) bmp.recycle()
        girada.recycle()
        return sinAlfa
    }

    /** Foto → PDF de una hoja A4 (para impresoras que solo aceptan PDF). */
    fun fotoAPdf(origen: File, destino: File): File {
        val bmp = cargarFoto(origen)
        val doc = PdfDocument()
        val ancho = 595; val alto = 842; val margen = 20f
        val pag = doc.startPage(PdfDocument.PageInfo.Builder(ancho, alto, 1).create())
        val area = RectF(margen, margen, ancho - margen, alto - margen)
        val escala = minOf(area.width() / bmp.width, area.height() / bmp.height)
        val w = bmp.width * escala; val h = bmp.height * escala
        val x = area.left + (area.width() - w) / 2; val y = area.top + (area.height() - h) / 2
        pag.canvas.drawBitmap(bmp, null, RectF(x, y, x + w, y + h), null)
        doc.finishPage(pag)
        FileOutputStream(destino).use { doc.writeTo(it) }
        doc.close(); bmp.recycle()
        return destino
    }

    /** El PDF que se manda: el original si va a tamaño normal; si no, uno nuevo con las hojas achicadas. */
    private fun pdfListo(a: Archivo, papel: Papel, op: Opciones, carpeta: File): File {
        if (op.escala == 1f) return if (a.esPdf) a.ruta else fotoAPdf(a.ruta, File(carpeta, "foto.pdf"))
        val destino = File(carpeta, "achicado.pdf")
        val temporal = File(carpeta, "achicado.jpg")
        Documento(a, papel, escala = op.escala).use { doc ->
            BufferedOutputStream(FileOutputStream(destino), 1 shl 16).use { o ->
                Raster.pdf(o, doc.hojas, papel) { n ->
                    val d = hojaAJpeg(doc, n, temporal, ancho = 2480).readBytes() // 300 puntos por pulgada: letra chica nítida
                    val m = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(d, 0, d.size, m)
                    Triple(d, m.outWidth, m.outHeight)
                }
            }
        }
        temporal.delete()
        return destino
    }

    /** Una hoja → JPEG (1654 de ancho = 200 puntos por pulgada). */
    private fun hojaAJpeg(doc: Documento, n: Int, destino: File, gris: Boolean = false, ancho: Int = 1654): File {
        var bmp = doc.imagen(n, ancho, true)
        if (gris) {
            val g = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            Canvas(g).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) })
            bmp.recycle(); bmp = g
        }
        FileOutputStream(destino).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        return destino
    }

    /** Abre la impresión de Android: sirve para impresoras con formato propio (usa el complemento de la marca). */
    fun conAndroid(act: Activity, a: Archivo, op: Opciones) {
        thread {
            val pdf = try { pdfListo(a, Papel.A4, op, File(act.cacheDir, "android").apply { mkdirs() }) }
            catch (e: Exception) { registrarError(act, "conAndroid: $e"); null }
            act.runOnUiThread {
                if (pdf == null || act.isFinishing || act.isDestroyed) return@runOnUiThread
                val ajustes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setColorMode(if (op.color) PrintAttributes.COLOR_MODE_COLOR else PrintAttributes.COLOR_MODE_MONOCHROME)
                    .setDuplexMode(if (op.dosCaras) PrintAttributes.DUPLEX_MODE_LONG_EDGE else PrintAttributes.DUPLEX_MODE_NONE).build()
                (act.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(a.nombre, object : PrintDocumentAdapter() {
                    override fun onLayout(v: PrintAttributes?, n: PrintAttributes, s: CancellationSignal, r: LayoutResultCallback, b: Bundle?) =
                        r.onLayoutFinished(PrintDocumentInfo.Builder(a.nombre).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), n != v)
                    override fun onWrite(p: Array<PageRange>, d: ParcelFileDescriptor, s: CancellationSignal, r: WriteResultCallback) = try {
                        pdf.inputStream().use { i -> FileOutputStream(d.fileDescriptor).use { o -> i.copyTo(o) } }
                        r.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) { r.onWriteFailed(e.message) }
                }, ajustes)
            }
        }
    }
}
