package ec.jat.impresion

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.concurrent.thread

/** Pantalla "Imprimir": elegir impresora, archivos y opciones, y mandar a imprimir. */
class MainActivity : Pantalla() {

    override val pestana = 0

    private val archivos = ArrayList<Archivo>()
    private var copias = 1
    private var color = true
    private var dosCaras = false
    private var imprimiendo = false

    private lateinit var tImpresora: TextView
    private lateinit var tDetalle: TextView
    private lateinit var cajaArchivos: LinearLayout
    private lateinit var tCopias: TextView
    private lateinit var bImprimir: TextView
    private lateinit var tEstado: TextView
    private lateinit var barra: ProgressBar
    private lateinit var bAndroid: TextView
    private lateinit var vista: VistaPrevia
    private val chipsColor = ArrayList<TextView>()
    private val chipsCaras = ArrayList<TextView>()

    private val elegirArchivos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) agregar(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        copias = Almacen.copias(this)
        color = Almacen.color(this)
        dosCaras = Almacen.dosCaras(this)

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }

        // --- Impresora ---
        val t1 = tarjeta()
        t1.addView(texto("Impresora", 20f, TEXTO, true).apply { setPadding(0, 0, 0, dp(8)) })
        tImpresora = texto("", 22f, TEXTO, true)
        tDetalle = texto("", 16f, GRIS).apply { setPadding(0, dp(2), 0, dp(10)) }
        t1.addView(tImpresora); t1.addView(tDetalle)
        t1.addView(boton("Buscar o cambiar impresora") { irA(1) })
        caja.addView(t1, espacio())

        // --- Documento ---
        val t2 = tarjeta()
        t2.addView(texto("Qué imprimir", 20f, TEXTO, true).apply { setPadding(0, 0, 0, dp(8)) })
        t2.addView(boton("Elegir PDF o fotos", true) {
            elegirArchivos.launch(arrayOf("application/pdf", "image/*"))
        })
        cajaArchivos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        t2.addView(cajaArchivos)
        vista = VistaPrevia(this).apply { setGris(!color) }
        t2.addView(vista)
        caja.addView(t2, espacio())

        // --- Opciones ---
        val t3 = tarjeta()
        t3.addView(texto("Opciones", 20f, TEXTO, true).apply { setPadding(0, 0, 0, dp(8)) })

        val filaCopias = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        filaCopias.addView(texto("Copias", 19f, TEXTO), LinearLayout.LayoutParams(0, -2, 1f))
        filaCopias.addView(boton("−") { cambiarCopias(-1) }.apply { textSize = 24f }, LinearLayout.LayoutParams(dp(64), -2))
        tCopias = texto("1", 26f, TEXTO, true).apply { gravity = Gravity.CENTER }
        filaCopias.addView(tCopias, LinearLayout.LayoutParams(dp(64), -2))
        filaCopias.addView(boton("+") { cambiarCopias(1) }.apply { textSize = 24f }, LinearLayout.LayoutParams(dp(64), -2))
        t3.addView(filaCopias)

        t3.addView(texto("Color", 19f, TEXTO).apply { setPadding(0, dp(14), 0, dp(6)) })
        t3.addView(grupoChips(listOf("A color", "Blanco y negro"), chipsColor, if (color) 0 else 1) {
            color = it == 0; Almacen.setColor(this, color); vista.setGris(!color)
        })
        t3.addView(texto("Caras de la hoja", 19f, TEXTO).apply { setPadding(0, dp(14), 0, dp(6)) })
        t3.addView(grupoChips(listOf("1 cara", "2 caras"), chipsCaras, if (dosCaras) 1 else 0) {
            dosCaras = it == 1; Almacen.setDosCaras(this, dosCaras)
        })
        caja.addView(t3, espacio())

        // --- Imprimir ---
        bImprimir = boton("🖨  IMPRIMIR", true) { imprimir() }.apply { textSize = 24f; setPadding(dp(14), dp(22), dp(14), dp(22)) }
        caja.addView(bImprimir, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        barra = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        caja.addView(barra, LinearLayout.LayoutParams(-2, dp(40)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
        tEstado = texto("", 19f, TEXTO).apply { gravity = Gravity.CENTER; setPadding(dp(6), dp(8), dp(6), dp(8)) }
        caja.addView(tEstado, LinearLayout.LayoutParams(-1, -2))
        // Salida segura si la app no puede con esta impresora
        bAndroid = boton("Imprimir con Android") {
            archivos.firstOrNull()?.let { Impresion.conAndroid(this, it, Opciones(copias, color, dosCaras, Almacen.tamano(this) / 100f)) }
        }.apply { visibility = View.GONE }
        caja.addView(bAndroid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        armar("Impresión WiFi JAT", ScrollView(this).apply { addView(caja) })

        Impresion.limpiarEntrada(this)
        pintarCopias()
        pintarArchivos()
        manejarIntent(intent)
        if (Ajustes.autoActualizar(this)) ActualizarUI.revisar(this, true)
    }

    override fun onResume() {
        super.onResume()
        pintarImpresora()
        vista.mostrar(ArrayList(archivos), papel())
    }

    override fun onDestroy() { vista.cerrar(); super.onDestroy() }

    private fun papel() = Almacen.elegida(this)?.papel ?: Papel.A4

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        manejarIntent(intent)
    }

    private fun espacio() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }

    private fun grupoChips(textos: List<String>, lista: ArrayList<TextView>, activo: Int, elegir: (Int) -> Unit): LinearLayout {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lista.clear()
        for ((i, t) in textos.withIndex()) {
            val c = chip(t) {}
            c.setOnClickListener { elegir(i); lista.forEachIndexed { k, x -> pintarChip(x, k == i) } }
            pintarChip(c, i == activo)
            lista.add(c)
            fila.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        return fila
    }

    // ---------- Impresora elegida ----------

    private fun pintarImpresora() {
        val i = Almacen.elegida(this)
        if (i == null) {
            tImpresora.text = "Ninguna todavía"
            tDetalle.text = "Toca \"Buscar o cambiar impresora\""
        } else {
            tImpresora.text = i.nombre
            tDetalle.text = i.host + (if (i.modelo.isNotBlank() && i.modelo != i.nombre) " · " + i.modelo else "") + "\n" + i.resumenFormatos()
        }
    }

    // ---------- Archivos ----------

    private fun manejarIntent(i: Intent?) {
        if (i == null) return
        val uris = ArrayList<Uri>()
        @Suppress("DEPRECATION")
        when (i.action) {
            Intent.ACTION_SEND -> (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
            Intent.ACTION_VIEW -> i.data?.let { uris.add(it) }
        }
        if (uris.isNotEmpty()) {
            setIntent(Intent()) // para no agregarlos dos veces
            agregar(uris)
        }
    }

    private fun agregar(uris: List<Uri>) {
        tEstado.text = "Preparando archivos…"
        thread {
            var rechazados = 0
            for (u in uris) {
                val a = Impresion.copiarEntrada(this, u)
                if (a == null) rechazados++ else synchronized(archivos) { archivos.add(a) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                tEstado.text = if (rechazados > 0) "Solo se pueden imprimir PDF y fotos. No se agregaron $rechazados archivo(s)." else ""
                pintarArchivos()
            }
        }
    }

    private fun pintarArchivos() {
        cajaArchivos.removeAllViews()
        vista.mostrar(ArrayList(archivos), papel())
        if (archivos.isEmpty()) bAndroid.visibility = View.GONE
        if (archivos.isEmpty()) {
            cajaArchivos.addView(texto(
                "Nada elegido todavía.\nTambién puedes compartir un PDF o una foto desde otra app (WhatsApp, Galería, Archivos) hacia Impresión WiFi JAT.",
                16f, GRIS))
            return
        }
        for (a in ArrayList(archivos)) {
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            fila.addView(texto((if (a.esPdf) "📄  " else "🖼  ") + a.nombre, 18f, TEXTO).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            }, LinearLayout.LayoutParams(0, -2, 1f))
            fila.addView(texto("✕", 24f, ROJO, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(16), dp(10), dp(8), dp(10))
                setOnClickListener { if (!imprimiendo) { archivos.remove(a); a.ruta.delete(); pintarArchivos() } }
            })
            cajaArchivos.addView(fila)
        }
        if (archivos.size > 1) {
            cajaArchivos.addView(boton("Quitar todo") {
                if (!imprimiendo) { archivos.forEach { it.ruta.delete() }; archivos.clear(); pintarArchivos() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
    }

    // ---------- Opciones ----------

    private fun cambiarCopias(d: Int) {
        copias = (copias + d).coerceIn(1, 99)
        Almacen.setCopias(this, copias)
        pintarCopias()
    }

    private fun pintarCopias() { tCopias.text = copias.toString() }

    // ---------- Imprimir ----------

    private fun imprimir() {
        if (imprimiendo) return
        val imp = Almacen.elegida(this)
        if (imp == null) {
            aviso("Primero elige una impresora", "Toca \"Buscar o cambiar impresora\".")
            return
        }
        if (archivos.isEmpty()) {
            aviso("No hay nada para imprimir", "Toca \"Elegir PDF o fotos\".")
            return
        }
        val lista = ArrayList(archivos)
        val op = Opciones(copias, color, dosCaras, Almacen.tamano(this) / 100f)
        imprimiendo = true
        bImprimir.alpha = 0.5f
        barra.visibility = View.VISIBLE
        bAndroid.visibility = View.GONE
        tEstado.setTextColor(TEXTO)
        tEstado.text = "Preparando…"

        thread {
            val resultados = try {
                Impresion.imprimir(this, imp, lista, op) { txt -> runOnUiThread { tEstado.text = txt } }
            } catch (e: Throwable) {
                registrarError(this, "imprimir: $e")
                listOf(Resultado("", false, "Error inesperado: " + (e.message ?: e.javaClass.simpleName)))
            }
            runOnUiThread {
                imprimiendo = false
                bImprimir.alpha = 1f
                barra.visibility = View.GONE
                val buenos = resultados.count { it.ok }
                val malos = resultados.filter { !it.ok }
                if (malos.isEmpty()) {
                    tEstado.setTextColor(0xFF1E7D4B.toInt())
                    tEstado.text = "✓ " + (if (buenos == 1) resultados[0].detalle.ifBlank { "Enviado" } else "Listo: $buenos archivos enviados")
                    // Lo ya impreso sale de la lista
                    lista.forEach { archivos.remove(it); it.ruta.delete() }
                    pintarArchivos()
                } else {
                    tEstado.setTextColor(ROJO)
                    bAndroid.visibility = View.VISIBLE
                    tEstado.text = "✗ " + malos.joinToString("\n") { (if (it.nombre.isNotBlank()) it.nombre + ": " else "") + it.detalle }
                    // Quita los que sí salieron y deja los que fallaron para reintentar
                    val fallaron = malos.map { it.nombre }.toSet()
                    lista.filter { it.nombre !in fallaron }.forEach { archivos.remove(it); it.ruta.delete() }
                    pintarArchivos()
                }
                pintarImpresora()
            }
        }
    }

    private fun aviso(titulo: String, texto: String) {
        AlertDialog.Builder(this).setTitle(titulo).setMessage(texto).setPositiveButton("Entendido", null).show()
    }
}
