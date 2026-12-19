package ec.jat.impresion

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Una impresora de la red. El id es su dirección (host), así no se repite. */
class Impresora(
    val host: String,
    val puerto: Int,
    val ruta: String,
    val tls: Boolean,
    var nombre: String,
    var modelo: String = "",
    var formatos: List<String> = emptyList(),
    var caras: List<String> = emptyList(),
    var colores: List<String> = emptyList(),
    var escala: List<String> = emptyList(),
    var copiasMax: Int = 99
) {
    val id: String get() = host

    fun cliente() = IppCliente(host, puerto, ruta, tls)

    val aceptaPdf: Boolean get() = formatos.isEmpty() || "application/pdf" in formatos
    val aceptaJpeg: Boolean get() = formatos.isEmpty() || "image/jpeg" in formatos

    /** Texto corto de lo que sabe imprimir. */
    fun resumenFormatos(): String = when {
        formatos.isEmpty() -> "Formatos sin comprobar"
        "application/pdf" in formatos && "image/jpeg" in formatos -> "Acepta PDF y fotos"
        "application/pdf" in formatos -> "Acepta PDF"
        "image/jpeg" in formatos -> "Acepta fotos (los PDF se pasan a foto)"
        else -> "No acepta PDF ni fotos por WiFi"
    }

    /** Actualiza lo que la impresora dijo de sí misma. */
    fun actualizar(cli: IppCliente, r: IppRespuesta, nombreRed: String? = null) {
        modelo = r.texto("printer-make-and-model") ?: modelo
        val n = nombreRed?.takeIf { it.isNotBlank() } ?: r.texto("printer-info")?.takeIf { it.isNotBlank() }
            ?: r.texto("printer-name") ?: modelo
        if (n.isNotBlank()) nombre = n
        formatos = r.lista("document-format-supported").ifEmpty { formatos }
        caras = r.lista("sides-supported")
        colores = r.lista("print-color-mode-supported")
        escala = r.lista("print-scaling-supported")
        copiasMax = r.texto("copies-supported")?.substringAfter('-')?.toIntOrNull() ?: 99
    }

    fun aJson(): JSONObject = JSONObject().apply {
        put("host", host); put("puerto", puerto); put("ruta", ruta); put("tls", tls)
        put("nombre", nombre); put("modelo", modelo)
        put("formatos", JSONArray(formatos)); put("caras", JSONArray(caras))
        put("colores", JSONArray(colores)); put("escala", JSONArray(escala))
        put("copiasMax", copiasMax)
    }

    companion object {
        private fun lista(a: JSONArray?): List<String> =
            if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

        fun desdeJson(j: JSONObject) = Impresora(
            j.getString("host"), j.optInt("puerto", 631), j.optString("ruta", "ipp/print"), j.optBoolean("tls", false),
            j.optString("nombre", j.getString("host")), j.optString("modelo", ""),
            lista(j.optJSONArray("formatos")), lista(j.optJSONArray("caras")),
            lista(j.optJSONArray("colores")), lista(j.optJSONArray("escala")), j.optInt("copiasMax", 99)
        )

        fun nueva(cli: IppCliente, r: IppRespuesta, nombreRed: String? = null): Impresora {
            val i = Impresora(cli.host, cli.puerto, cli.ruta, cli.tls, cli.host)
            i.actualizar(cli, r, nombreRed)
            return i
        }
    }
}

/** Una línea del historial de impresiones. */
class Registro(val fecha: Long, val archivo: String, val impresora: String, val copias: Int, val ok: Boolean, val detalle: String) {
    fun aJson(): JSONObject = JSONObject().apply {
        put("fecha", fecha); put("archivo", archivo); put("impresora", impresora)
        put("copias", copias); put("ok", ok); put("detalle", detalle)
    }

    companion object {
        fun desdeJson(j: JSONObject) = Registro(
            j.optLong("fecha"), j.optString("archivo"), j.optString("impresora"),
            j.optInt("copias", 1), j.optBoolean("ok"), j.optString("detalle")
        )
    }
}

/** Lo que la app recuerda. Cada cambio también se guarda en el archivo de respaldo. */
object Almacen {
    private fun p(c: Context) = c.getSharedPreferences("datos", Context.MODE_PRIVATE)

    @Synchronized
    fun impresoras(c: Context): MutableList<Impresora> {
        val txt = p(c).getString("impresoras", "[]") ?: "[]"
        val lista = ArrayList<Impresora>()
        try {
            val a = JSONArray(txt)
            for (i in 0 until a.length()) lista.add(Impresora.desdeJson(a.getJSONObject(i)))
        } catch (_: Exception) {}
        return lista
    }

    @Synchronized
    private fun guardarImpresoras(c: Context, l: List<Impresora>) {
        p(c).edit().putString("impresoras", JSONArray(l.map { it.aJson() }).toString()).apply()
    }

    fun guardarImpresora(c: Context, i: Impresora) {
        val l = impresoras(c)
        val pos = l.indexOfFirst { it.id == i.id }
        if (pos >= 0) l[pos] = i else l.add(i)
        guardarImpresoras(c, l)
        Respaldo.guardar(c)
    }

    fun olvidarImpresora(c: Context, id: String) {
        guardarImpresoras(c, impresoras(c).filter { it.id != id })
        if (elegidaId(c) == id) p(c).edit().remove("elegida").apply()
        Respaldo.guardar(c)
    }

    fun elegidaId(c: Context): String? = p(c).getString("elegida", null)

    fun elegida(c: Context): Impresora? = impresoras(c).firstOrNull { it.id == elegidaId(c) }

    fun elegir(c: Context, i: Impresora) {
        guardarImpresora(c, i)
        p(c).edit().putString("elegida", i.id).apply()
        Respaldo.guardar(c)
    }

    @Synchronized
    fun historial(c: Context): MutableList<Registro> {
        val lista = ArrayList<Registro>()
        try {
            val a = JSONArray(p(c).getString("historial", "[]") ?: "[]")
            for (i in 0 until a.length()) lista.add(Registro.desdeJson(a.getJSONObject(i)))
        } catch (_: Exception) {}
        return lista
    }

    @Synchronized
    fun anotar(c: Context, r: Registro) {
        val l = historial(c)
        l.add(0, r)
        while (l.size > 300) l.removeAt(l.size - 1)
        p(c).edit().putString("historial", JSONArray(l.map { it.aJson() }).toString()).apply()
        Respaldo.guardar(c)
    }

    fun borrarHistorial(c: Context) {
        p(c).edit().putString("historial", "[]").apply()
        Respaldo.guardar(c)
    }

    // Opciones de la última impresión
    fun copias(c: Context) = p(c).getInt("copias", 1)
    fun setCopias(c: Context, v: Int) = p(c).edit().putInt("copias", v).apply()
    fun color(c: Context) = p(c).getBoolean("color", true)
    fun setColor(c: Context, v: Boolean) = p(c).edit().putBoolean("color", v).apply()
    fun dosCaras(c: Context) = p(c).getBoolean("dos_caras", false)
    fun setDosCaras(c: Context, v: Boolean) = p(c).edit().putBoolean("dos_caras", v).apply()

    fun aJson(c: Context): JSONObject = JSONObject().apply {
        put("app", "Impresión WiFi JAT")
        put("guardado", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        put("elegida", elegidaId(c) ?: "")
        put("impresoras", JSONArray(impresoras(c).map { it.aJson() }))
        put("historial", JSONArray(historial(c).map { it.aJson() }))
    }

    /** Pone en la app lo que dice un archivo de respaldo. Devuelve cuántas impresoras recuperó. */
    fun desdeJson(c: Context, j: JSONObject): Int {
        val imps = ArrayList<Impresora>()
        val a = j.optJSONArray("impresoras") ?: JSONArray()
        for (i in 0 until a.length()) imps.add(Impresora.desdeJson(a.getJSONObject(i)))
        guardarImpresoras(c, imps)
        val h = j.optJSONArray("historial") ?: JSONArray()
        p(c).edit().putString("historial", h.toString())
            .apply { val e = j.optString("elegida"); if (e.isNotBlank()) putString("elegida", e) }
            .apply()
        return imps.size
    }
}

/**
 * Respaldo en Descargas/JATImpresion/respaldo_impresion_jat.json.
 * Sobrevive si se desinstala la app o se borran sus datos.
 */
object Respaldo {
    const val CARPETA = "Download/JATImpresion"
    const val NOMBRE = "respaldo_impresion_jat.json"

    private fun existente(c: Context): Uri? {
        val col = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        c.contentResolver.query(
            col, arrayOf(MediaStore.MediaColumns._ID),
            MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
            arrayOf(NOMBRE, "$CARPETA%"), null
        )?.use {
            if (it.moveToFirst()) return Uri.withAppendedPath(col, it.getLong(0).toString())
        }
        return null
    }

    fun guardar(c: Context): Boolean {
        return try {
            val texto = Almacen.aJson(c).toString(2).toByteArray(Charsets.UTF_8)
            val r = c.contentResolver
            var uri = existente(c)
            if (uri != null) {
                try {
                    r.openOutputStream(uri, "wt")!!.use { it.write(texto) }
                    return true
                } catch (_: Exception) { uri = null } // era de una instalación anterior: se crea otro
            }
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, NOMBRE)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, CARPETA)
            }
            uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return false
            r.openOutputStream(uri, "wt")!!.use { it.write(texto) }
            true
        } catch (e: Exception) {
            registrarError(c, "Respaldo: " + e)
            false
        }
    }

    /** Devuelve cuántas impresoras se recuperaron, o -1 si el archivo no sirve. */
    fun restaurar(c: Context, uri: Uri): Int = try {
        val txt = c.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        Almacen.desdeJson(c, JSONObject(txt))
    } catch (e: Exception) {
        registrarError(c, "Restaurar: " + e)
        -1
    }
}

/** Errores en un archivo (para revisar fallas). */
fun registrarError(c: Context, texto: String) {
    try {
        val f = File(c.getExternalFilesDir(null), "errores.txt")
        val hora = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        f.appendText("\n[$hora] $texto")
    } catch (_: Exception) {}
}

/** Ajustes de la app. */
object Ajustes {
    private fun p(c: Context) = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun autoActualizar(c: Context) = p(c).getBoolean("auto_actualizar", true)
    fun setAutoActualizar(c: Context, v: Boolean) = p(c).edit().putBoolean("auto_actualizar", v).apply()
}
