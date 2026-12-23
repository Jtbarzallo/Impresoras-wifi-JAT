package ec.jat.impresion

import java.io.InputStream
import java.io.OutputStream

/** Una hoja lista para imprimir. [leer] llena px con n filas (colores 0xRRGGBB) desde la fila y. */
class Hoja(val ancho: Int, val alto: Int, val leer: (y: Int, n: Int, px: IntArray) -> Unit)

/** Papel en puntos (1/72 de pulgada) y con el nombre que usan las impresoras. */
class Papel(val nombre: String, val ancho: Int, val alto: Int) {
    fun px(puntos: Int, dpi: Int) = if (this === A4) Math.round((if (puntos == ancho) 210 else 297) / 25.4f * dpi) else puntos * dpi / 72

    companion object {
        val A4 = Papel("iso_a4_210x297mm", 595, 842)
        val CARTA = Papel("na_letter_8.5x11in", 612, 792)
        fun de(nombre: String?) = if (nombre?.startsWith("na_letter") == true) CARTA else A4
    }
}

/**
 * Convierte hojas a los idiomas de las impresoras que no entienden PDF ni JPEG:
 * URF (AirPrint), PWG Raster (Mopria / IPP Everywhere), PCL 5 (láser) y PostScript.
 * No usa nada de Android: así se puede probar en una computadora.
 */
object Raster {

    // ---------- URF y PWG ----------

    fun inicioUrf(o: OutputStream, hojas: Int) { o.write("UNIRAST\u0000".toByteArray()); u32(o, hojas) }

    fun hojaUrf(o: OutputStream, h: Hoja, dpi: Int, color: Boolean, dosCaras: Boolean, girarX: Boolean, girarY: Boolean) {
        o.write(byteArrayOf(if (color) 24 else 8, if (color) 1 else 0, if (dosCaras) 3 else 1, 4, 0, 0, 0, 0))
        u32(o, 0); u32(o, h.ancho); u32(o, h.alto); u32(o, dpi); u32(o, 0); u32(o, 0)
        lineas(o, h, color, girarX, girarY)
    }

    fun inicioPwg(o: OutputStream) = o.write("RaS2".toByteArray())

    fun hojaPwg(o: OutputStream, h: Hoja, papel: Papel, dpi: Int, color: Boolean, dosCaras: Boolean, girarX: Boolean, girarY: Boolean, total: Int) {
        val c = ByteArray(1796)
        fun t(p: Int, s: String) = s.toByteArray().copyInto(c, p)
        fun n(p: Int, v: Int) { for (k in 0..3) c[p + k] = (v shr (24 - 8 * k)).toByte() }
        val bits = if (color) 24 else 8
        t(0, "PwgRaster")
        n(272, if (dosCaras) 1 else 0)
        n(276, dpi); n(280, dpi)
        n(340, 1)
        n(352, papel.ancho); n(356, papel.alto)
        n(372, h.ancho); n(376, h.alto)
        n(384, 8); n(388, bits); n(392, h.ancho * bits / 8)
        n(400, if (color) 19 else 18) // sRGB / gris
        n(420, bits / 8)
        n(452, total)
        n(456, if (girarX) -1 else 1); n(460, if (girarY) -1 else 1)
        n(480, 0xFFFFFF)
        t(1732, papel.nombre)
        o.write(c)
        lineas(o, h, color, girarX, girarY)
    }

    private fun u32(o: OutputStream, v: Int) { for (k in 0..3) o.write(v shr (24 - 8 * k)) }

    private fun gris(p: Int) = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8

    /** Recorre la hoja por franjas (ahorra memoria) y entrega cada fila: (franja, dónde empieza la fila). */
    private inline fun filas(h: Hoja, girarY: Boolean, usar: (IntArray, Int) -> Unit) {
        val n = (3_000_000 / h.ancho).coerceIn(1, h.alto)
        val px = IntArray(h.ancho * n)
        var hechas = 0
        while (hechas < h.alto) {
            val k = minOf(n, h.alto - hechas)
            h.leer(if (girarY) h.alto - hechas - k else hechas, k, px)
            for (i in 0 until k) usar(px, (if (girarY) k - 1 - i else i) * h.ancho)
            hechas += k
        }
    }

    /** Filas comprimidas: las iguales seguidas se mandan una sola vez con su número de repeticiones. */
    private fun lineas(o: OutputStream, h: Hoja, color: Boolean, girarX: Boolean, girarY: Boolean) {
        val b = if (color) 3 else 1
        var actual = ByteArray(h.ancho * b)
        var previa = ByteArray(h.ancho * b)
        val sal = ByteArray(h.ancho * (b + 1) + 16)
        var veces = 0
        fun soltar() { if (veces > 0) { o.write(veces - 1); o.write(sal, 0, comprimir(previa, h.ancho, b, sal)) } }
        filas(h, girarY) { px, ini ->
            for (x in 0 until h.ancho) {
                val p = px[ini + if (girarX) h.ancho - 1 - x else x]
                if (color) {
                    actual[x * 3] = (p shr 16).toByte(); actual[x * 3 + 1] = (p shr 8).toByte(); actual[x * 3 + 2] = p.toByte()
                } else actual[x] = gris(p).toByte()
            }
            if (veces in 1..255 && actual.contentEquals(previa)) veces++
            else {
                soltar()
                val t = previa; previa = actual; actual = t
                veces = 1
            }
        }
        soltar()
    }

    private fun comprimir(f: ByteArray, ancho: Int, b: Int, s: ByteArray): Int {
        fun igual(i: Int): Boolean { // ¿el punto i es igual al siguiente?
            for (k in 0 until b) if (f[i * b + k] != f[i * b + b + k]) return false
            return true
        }
        var i = 0; var q = 0
        while (i < ancho) {
            var n = 1
            if (i + 1 < ancho && igual(i)) {
                while (n < 128 && i + n < ancho && igual(i + n - 1)) n++
                s[q++] = (n - 1).toByte()
                f.copyInto(s, q, i * b, i * b + b); q += b
            } else {
                while (n < 128 && i + n < ancho && !(i + n + 1 < ancho && igual(i + n))) n++
                s[q++] = (if (n == 1) 0 else 257 - n).toByte()
                f.copyInto(s, q, i * b, (i + n) * b); q += n * b
            }
            i += n
        }
        return q
    }

    // ---------- PCL 5 (láser, blanco y negro) ----------

    fun inicioPcl(o: OutputStream, papel: Papel, dpi: Int, dosCaras: Boolean) = o.write(
        ("\u001B%-12345X@PJL ENTER LANGUAGE=PCL\r\n\u001BE\u001B&l${if (papel === Papel.A4) 26 else 2}A\u001B&l0O" +
            "\u001B&l${if (dosCaras) 1 else 0}S\u001B&l0E\u001B&l0L\u001B*t${dpi}R").toByteArray())

    fun finPcl(o: OutputStream) = o.write("\u001BE\u001B%-12345X".toByteArray())

    fun hojaPcl(o: OutputStream, h: Hoja, papel: Papel, dpi: Int) {
        // El PCL empieza a contar un poco adentro del borde izquierdo
        val izq = (if (papel === Papel.A4) 71 else 75) * dpi / 300
        val ancho = h.ancho - 2 * izq
        val fila = ByteArray((ancho + 7) / 8)
        val sal = ByteArray(fila.size * 2 + 16)
        var err = IntArray(ancho + 2); var sig = IntArray(ancho + 2)
        var blancas = 0
        o.write("\u001B*p0x0Y\u001B*r0F\u001B*r${ancho}S\u001B*r1A\u001B*b2M".toByteArray())
        filas(h, false) { px, ini ->
            fila.fill(0); sig.fill(0)
            var tinta = false
            for (x in 0 until ancho) { // tramado Floyd–Steinberg: grises con puntitos negros
                val g = gris(px[ini + izq + x])
                val v = (if (g >= 250) 255 else g) + (if (g >= 250) 0 else err[x + 1] / 16)
                val negro = v < 128
                if (negro) { fila[x shr 3] = (fila[x shr 3].toInt() or (0x80 shr (x and 7))).toByte(); tinta = true }
                val e = if (g >= 250) 0 else if (negro) v else v - 255
                err[x + 2] += e * 7
                sig[x] += e * 3; sig[x + 1] += e * 5; sig[x + 2] += e
            }
            val t = err; err = sig; sig = t
            if (!tinta) blancas++
            else {
                if (blancas > 0) { o.write("\u001B*b${blancas}Y".toByteArray()); blancas = 0 }
                val n = packBits(fila, sal)
                o.write("\u001B*b${n}W".toByteArray()); o.write(sal, 0, n)
            }
        }
        o.write("\u001B*rB\u000C".toByteArray())
    }

    private fun packBits(f: ByteArray, s: ByteArray): Int {
        var i = 0; var q = 0
        while (i < f.size) {
            var n = 1
            if (i + 1 < f.size && f[i] == f[i + 1]) {
                while (n < 128 && i + n < f.size && f[i + n] == f[i]) n++
                s[q++] = (257 - n).toByte(); s[q++] = f[i]
            } else {
                while (n < 128 && i + n < f.size && !(i + n + 1 < f.size && f[i + n] == f[i + n + 1])) n++
                s[q++] = (n - 1).toByte()
                f.copyInto(s, q, i, i + n); q += n
            }
            i += n
        }
        return q
    }

    // ---------- PostScript (cada hoja es un JPEG a todo el papel) ----------

    fun inicioPs(o: OutputStream, papel: Papel, dosCaras: Boolean) = o.write(
        ("%!PS-Adobe-3.0\n%%LanguageLevel: 2\n%%EndComments\n<< /PageSize [${papel.ancho} ${papel.alto}] >> setpagedevice\n" +
            "{ << /Duplex $dosCaras /Tumble false >> setpagedevice } stopped { clear } if\n").toByteArray())

    fun hojaPs(o: OutputStream, jpeg: InputStream, ancho: Int, alto: Int, papel: Papel) {
        o.write(("gsave ${papel.ancho} ${papel.alto} scale /DeviceRGB setcolorspace\n" +
            "<< /ImageType 1 /Width $ancho /Height $alto /BitsPerComponent 8 /Decode [0 1 0 1 0 1] " +
            "/ImageMatrix [$ancho 0 0 -$alto 0 $alto] /DataSource currentfile /ASCII85Decode filter /DCTDecode filter >> image\n").toByteArray())
        ascii85(o, jpeg)
        o.write("\ngrestore showpage\n".toByteArray())
    }

    fun finPs(o: OutputStream) = o.write("%%EOF\n".toByteArray())

    // ---------- PDF (cada hoja es un JPEG a todo el papel) ----------

    /** [jpeg] devuelve la hoja n: (datos, ancho, alto). Se escribe hoja por hoja para gastar poca memoria. */
    fun pdf(o: OutputStream, hojas: Int, papel: Papel, jpeg: (Int) -> Triple<ByteArray, Int, Int>) {
        var pos = 0
        val donde = IntArray(hojas * 3 + 3)
        fun e(b: ByteArray) { o.write(b); pos += b.size }
        fun e(s: String) = e(s.toByteArray())
        fun obj(n: Int, s: String) { donde[n] = pos; e("$n 0 obj\n$s") }
        e("%PDF-1.4\n")
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        obj(2, "<< /Type /Pages /Count $hojas /Kids [${(0 until hojas).joinToString(" ") { "${3 + it * 3} 0 R" }}] >>\nendobj\n")
        for (h in 0 until hojas) {
            val n = 3 + h * 3
            val (d, w, a) = jpeg(h)
            val dibujo = "${papel.ancho} 0 0 ${papel.alto} 0 0 cm /I Do"
            obj(n, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${papel.ancho} ${papel.alto}] /Contents ${n + 1} 0 R " +
                "/Resources << /XObject << /I ${n + 2} 0 R >> >> >>\nendobj\n")
            obj(n + 1, "<< /Length ${dibujo.length} >>\nstream\n$dibujo\nendstream\nendobj\n")
            obj(n + 2, "<< /Type /XObject /Subtype /Image /Width $w /Height $a /ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                "/Filter /DCTDecode /Length ${d.size} >>\nstream\n")
            e(d); e("\nendstream\nendobj\n")
        }
        val tabla = pos
        e("xref\n0 ${donde.size}\n0000000000 65535 f \n")
        for (n in 1 until donde.size) e(donde[n].toString().padStart(10, '0') + " 00000 n \n")
        e("trailer\n<< /Size ${donde.size} /Root 1 0 R >>\nstartxref\n$tabla\n%%EOF\n")
    }

    private fun ascii85(o: OutputStream, e: InputStream) {
        val d = e.readBytes()
        val g = ByteArray(5)
        var col = 0
        for (i in d.indices step 4) {
            val n = minOf(4, d.size - i)
            var v = 0L
            for (k in 0..3) v = v shl 8 or (if (k < n) d[i + k].toLong() and 255 else 0)
            if (v == 0L && n == 4) { o.write('z'.code); col++ }
            else {
                for (k in 4 downTo 0) { g[k] = (33 + v % 85).toByte(); v /= 85 }
                o.write(g, 0, n + 1); col += 5
            }
            if (col >= 75) { o.write(10); col = 0 }
        }
        o.write("~>".toByteArray())
    }
}
