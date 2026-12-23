package ec.jat.impresion

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Respuesta de la impresora (protocolo IPP, el mismo que usan AirPrint y Mopria). */
class IppRespuesta(val estado: Int, val atributos: Map<String, List<Any>>) {
    /** 0x0000 a 0x00FF = la impresora aceptó el pedido. */
    val ok: Boolean get() = estado < 0x0100
    fun texto(nombre: String): String? = atributos[nombre]?.firstOrNull()?.toString()
    fun lista(nombre: String): List<String> = atributos[nombre]?.map { it.toString() } ?: emptyList()
    fun entero(nombre: String): Int? = atributos[nombre]?.firstOrNull() as? Int
    fun booleano(nombre: String): Boolean? = atributos[nombre]?.firstOrNull() as? Boolean
}

/** Arma el encabezado de un pedido IPP. */
class IppPeticion(operacion: Int, idPeticion: Int = 1) {
    private val sal = ByteArrayOutputStream()

    init {
        sal.write(0x01); sal.write(0x01) // IPP 1.1
        u16(operacion)
        u32(idPeticion)
    }

    private fun u16(v: Int) { sal.write((v shr 8) and 0xFF); sal.write(v and 0xFF) }
    private fun u32(v: Int) { u16((v ushr 16) and 0xFFFF); u16(v and 0xFFFF) }

    private fun cabecera(tag: Int, nombre: String) {
        sal.write(tag)
        val n = nombre.toByteArray(Charsets.UTF_8)
        u16(n.size); sal.write(n)
    }

    fun grupo(tag: Int): IppPeticion { sal.write(tag); return this }

    fun texto(tag: Int, nombre: String, valor: String): IppPeticion {
        cabecera(tag, nombre)
        val v = valor.toByteArray(Charsets.UTF_8)
        u16(v.size); sal.write(v)
        return this
    }

    fun entero(nombre: String, valor: Int, tag: Int = 0x21): IppPeticion {
        cabecera(tag, nombre)
        u16(4); u32(valor)
        return this
    }

    /** Lista de palabras clave (keyword); el primer valor lleva el nombre, los demás van sin nombre. */
    fun claves(nombre: String, valores: List<String>): IppPeticion {
        for ((i, v) in valores.withIndex()) texto(0x44, if (i == 0) nombre else "", v)
        return this
    }

    /** Cierra el encabezado (la marca 0x03 va antes de los datos del documento). */
    fun terminar(): ByteArray { sal.write(0x03); return sal.toByteArray() }
}

object Ipp {
    const val OP_IMPRIMIR = 0x0002
    const val OP_ATRIBUTOS_TRABAJO = 0x0009
    const val OP_ATRIBUTOS_IMPRESORA = 0x000B

    // Etiquetas de valor
    const val T_CHARSET = 0x47
    const val T_IDIOMA = 0x48
    const val T_URI = 0x45
    const val T_NOMBRE = 0x42
    const val T_MIME = 0x49

    /** Primeras líneas obligatorias de todo pedido. */
    fun base(operacion: Int, uriImpresora: String, idPeticion: Int = 1): IppPeticion =
        IppPeticion(operacion, idPeticion)
            .grupo(0x01)
            .texto(T_CHARSET, "attributes-charset", "utf-8")
            .texto(T_IDIOMA, "attributes-natural-language", "es")
            .texto(T_URI, "printer-uri", uriImpresora)
            .texto(T_NOMBRE, "requesting-user-name", "JAT")

    /** Lee la respuesta de la impresora. Lanza IllegalArgumentException si viene dañada. */
    fun parsear(b: ByteArray): IppRespuesta {
        if (b.size < 8) throw IllegalArgumentException("Respuesta muy corta")
        var p = 2 // versión
        fun u8(): Int { if (p >= b.size) throw IllegalArgumentException("Respuesta cortada"); return b[p++].toInt() and 0xFF }
        fun u16(): Int { val a = u8(); return (a shl 8) or u8() }
        fun u32(): Int { val a = u16(); return (a shl 16) or u16() }
        fun bytes(n: Int): ByteArray {
            if (n < 0 || p + n > b.size) throw IllegalArgumentException("Respuesta cortada")
            val r = b.copyOfRange(p, p + n); p += n; return r
        }

        val estado = u16()
        u32() // número de pedido
        val attrs = LinkedHashMap<String, MutableList<Any>>()
        var ultimo: String? = null
        var profundidad = 0 // dentro de colecciones (no las usamos)

        while (p < b.size) {
            val tag = u8()
            if (tag == 0x03) break           // fin de atributos
            if (tag < 0x10) { ultimo = null; continue } // inicio de otro grupo
            val nombre = String(bytes(u16()), Charsets.UTF_8)
            val valor = bytes(u16())

            if (tag == 0x34) { profundidad++; ultimo = null; continue } // begCollection
            if (tag == 0x37) { if (profundidad > 0) profundidad--; continue } // endCollection
            if (profundidad > 0 || tag == 0x4A) continue

            val clave = if (nombre.isEmpty()) ultimo else nombre
            if (clave == null) continue
            ultimo = clave

            val v: Any = when (tag) {
                0x21, 0x23 -> if (valor.size == 4)
                    ((valor[0].toInt() and 0xFF) shl 24) or ((valor[1].toInt() and 0xFF) shl 16) or
                        ((valor[2].toInt() and 0xFF) shl 8) or (valor[3].toInt() and 0xFF) else 0
                0x22 -> valor.isNotEmpty() && valor[0].toInt() != 0
                0x33 -> if (valor.size == 8) {
                    fun e(i: Int) = ((valor[i].toInt() and 0xFF) shl 24) or ((valor[i + 1].toInt() and 0xFF) shl 16) or
                        ((valor[i + 2].toInt() and 0xFF) shl 8) or (valor[i + 3].toInt() and 0xFF)
                    "${e(0)}-${e(4)}"
                } else ""
                0x32 -> if (valor.size == 9) { // resolución, en puntos por pulgada
                    val n = ((valor[2].toInt() and 0xFF) shl 8) or (valor[3].toInt() and 0xFF)
                    if (valor[8].toInt() == 4) Math.round(n * 2.54f) else n
                } else 0
                else -> if (tag >= 0x40) String(valor, Charsets.UTF_8) else ""
            }
            attrs.getOrPut(clave) { ArrayList() }.add(v)
        }
        return IppRespuesta(estado, attrs)
    }

    /** Solo se habla con impresoras de la red de la casa (192.168.x.x, 10.x.x.x, 172.16-31.x.x). */
    fun esRedLocal(host: String): Boolean = try {
        val a = InetAddress.getByName(host)
        a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress
    } catch (_: Exception) { false }

    fun mensajeEstado(estado: Int): String = when (estado) {
        0x0400 -> "La impresora no entendió el pedido"
        0x0401, 0x0402, 0x0403 -> "La impresora pide usuario y clave"
        0x0404 -> "La impresora no puede hacer eso ahora"
        0x0406 -> "No se encontró la impresora en esa dirección"
        0x0408, 0x0409 -> "El archivo es muy grande para la impresora"
        0x040A -> "La impresora no acepta ese tipo de archivo"
        0x040B, 0x040E -> "La impresora no acepta esas opciones"
        0x0500 -> "Error interno de la impresora"
        0x0502 -> "La impresora no está disponible"
        0x0506 -> "La impresora no está recibiendo trabajos (revisa papel, tapa o tinta)"
        0x0507 -> "La impresora está ocupada, intenta en un momento"
        else -> "La impresora respondió con el código 0x" + estado.toString(16)
    }
}

/** Habla con una impresora por la red (HTTP o HTTPS en el puerto 631, normalmente). */
class IppCliente(val host: String, val puerto: Int, val ruta: String, val tls: Boolean) {

    private val hostUrl get() = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
    private val rutaLimpia get() = ruta.trim().trimStart('/')

    /** Dirección que va dentro del pedido IPP (siempre ipp:// o ipps://). */
    val uriIpp: String get() = (if (tls) "ipps" else "ipp") + "://" + hostUrl + ":" + puerto + "/" + rutaLimpia

    private val urlHttp: String get() = (if (tls) "https" else "http") + "://" + hostUrl + ":" + puerto + "/" + rutaLimpia

    fun enviar(cabecera: ByteArray, datos: File? = null, esperaMs: Int = 15000): IppRespuesta {
        if (!Ipp.esRedLocal(host)) throw IOException("Solo se imprime en impresoras de tu red local")
        val con = URL(urlHttp).openConnection() as HttpURLConnection
        if (con is HttpsURLConnection) {
            con.sslSocketFactory = ConfiarEnLaRed.fabrica
            con.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        try {
            val total = cabecera.size.toLong() + (datos?.length() ?: 0L)
            con.requestMethod = "POST"
            con.doOutput = true
            con.connectTimeout = 4000
            con.readTimeout = esperaMs
            con.instanceFollowRedirects = false
            con.setRequestProperty("Content-Type", "application/ipp")
            con.setRequestProperty("Accept", "application/ipp")
            con.setRequestProperty("User-Agent", "ImpresionWiFiJAT")
            con.setFixedLengthStreamingMode(total)
            con.outputStream.use { o ->
                o.write(cabecera)
                if (datos != null) {
                    FileInputStream(datos).use { i ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                        }
                    }
                }
                o.flush()
            }
            val codigo = con.responseCode
            if (codigo != 200) throw IppHttpError(codigo)
            val cuerpo = con.inputStream.use { it.readBytes() }
            return Ipp.parsear(cuerpo)
        } finally {
            con.disconnect()
        }
    }

    /** Pide a la impresora sus datos: nombre, modelo, formatos que acepta, caras, color. */
    fun atributos(): IppRespuesta {
        val c = Ipp.base(Ipp.OP_ATRIBUTOS_IMPRESORA, uriIpp)
            .claves("requested-attributes", listOf(
                "printer-name", "printer-make-and-model", "printer-info", "printer-state",
                "printer-state-reasons", "printer-is-accepting-jobs", "document-format-supported",
                "sides-supported", "print-color-mode-supported", "copies-supported",
                "print-scaling-supported", "printer-uuid", "printer-device-id", "media-default", "media-ready",
                "urf-supported", "pwg-raster-document-type-supported", "pwg-raster-document-resolution-supported",
                "pwg-raster-document-sheet-back", "printer-resolution-supported"
            ))
            .terminar()
        return enviar(c)
    }

    /** Pregunta cómo va un trabajo: 3 en cola, 5 imprimiendo, 9 terminado… */
    fun estadoTrabajo(idTrabajo: Int): IppRespuesta {
        val c = Ipp.base(Ipp.OP_ATRIBUTOS_TRABAJO, uriIpp)
            .entero("job-id", idTrabajo)
            .claves("requested-attributes", listOf("job-state", "job-state-reasons"))
            .terminar()
        return enviar(c)
    }

    companion object {
        /** Rutas más comunes donde las impresoras reciben pedidos IPP. */
        val RUTAS = listOf("ipp/print", "ipp", "", "ipp/printer", "printers/ipp")

        /**
         * Prueba cada ruta hasta que la impresora responda. Devuelve null si no es una impresora IPP.
         * Si no hay conexión en absoluto no sigue probando rutas.
         */
        fun sondear(host: String, puerto: Int, tls: Boolean, rutaConocida: String? = null): Pair<IppCliente, IppRespuesta>? {
            val rutas = ArrayList<String>()
            if (!rutaConocida.isNullOrBlank()) rutas.add(rutaConocida.trim('/'))
            for (r in RUTAS) if (r !in rutas) rutas.add(r)
            for (r in rutas) {
                val cli = IppCliente(host, puerto, r, tls)
                try {
                    val resp = cli.atributos()
                    if (resp.ok) return Pair(cli, resp)
                } catch (_: ConnectException) { return null
                } catch (_: SocketTimeoutException) { return null
                } catch (_: IppHttpError) { /* probar la siguiente ruta */
                } catch (_: IllegalArgumentException) { /* no hablaba IPP en esa ruta */
                } catch (_: IOException) { return null }
            }
            return null
        }
    }
}

class IppHttpError(val codigo: Int) : IOException("HTTP $codigo")

/** Las impresoras usan certificados propios: solo se aceptan para direcciones de la red local. */
object ConfiarEnLaRed {
    val fabrica by lazy {
        val todos = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, todos, SecureRandom())
        ctx.socketFactory
    }
}
