package ec.jat.impresion

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Pantalla "Impresoras": busca las impresoras WiFi y deja elegir una. */
class ImpresorasActivity : Pantalla() {

    override val pestana = 1

    private val guardadas = ArrayList<Impresora>()
    private val nuevas = LinkedHashMap<String, Impresora>()
    private var busqueda: Descubrir? = null

    private lateinit var lista: LinearLayout
    private lateinit var tEstado: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }
        caja.addView(boton("🔍  Buscar impresoras", true) { buscar() })
        caja.addView(boton("➕  Agregar por dirección (IP)") { pedirIp() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        tEstado = texto("", 18f, GRIS).apply { setPadding(dp(4), dp(12), dp(4), dp(8)) }
        caja.addView(tEstado)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        caja.addView(lista)
        caja.addView(texto(
            "Si no aparece tu impresora:\n" +
                "• El celular y la impresora deben estar en el mismo WiFi.\n" +
                "• Revisa que la impresora esté encendida.\n" +
                "• Usa \"Agregar por dirección (IP)\". La IP sale al imprimir la hoja de configuración de red de la impresora.",
            16f, GRIS).apply { setPadding(dp(4), dp(16), dp(4), 0) })

        armar("Impresoras", ScrollView(this).apply { addView(caja) })

        guardadas.addAll(Almacen.impresoras(this))
        pintar()
        buscar() // arranca sola al abrir
    }

    override fun onDestroy() {
        busqueda?.detener()
        super.onDestroy()
    }

    private fun buscar() {
        busqueda?.detener()
        nuevas.clear()
        val d = Descubrir(this, { encontrada ->
            if (guardadas.none { it.id == encontrada.id }) nuevas[encontrada.id] = encontrada
            else {
                // Si ya la tenía guardada, se refresca (puede haber cambiado de nombre o de formatos)
                val pos = guardadas.indexOfFirst { it.id == encontrada.id }
                guardadas[pos] = encontrada
                Almacen.guardarImpresora(this, encontrada)
            }
            pintar()
        }, { texto -> tEstado.text = texto })
        busqueda = d
        d.iniciar()
    }

    private fun pintar() {
        lista.removeAllViews()
        val elegida = Almacen.elegidaId(this)
        val todas = guardadas.map { Pair(it, false) } + nuevas.values.map { Pair(it, true) }
        for ((imp, esNueva) in todas) lista.addView(fila(imp, esNueva, imp.id == elegida),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun fila(imp: Impresora, esNueva: Boolean, enUso: Boolean): LinearLayout {
        val t = tarjeta()
        if (enUso) t.background = fondoRedondo(AZUL_CLARO, dp(18).toFloat(), dp(2), AZUL)
        t.addView(texto(imp.nombre, 21f, TEXTO, true))
        val marca = when {
            enUso -> "✓ En uso"
            esNueva -> "Nueva"
            else -> "Guardada"
        }
        t.addView(texto(marca + " · " + imp.host, 16f, if (enUso) AZUL else GRIS, enUso).apply { setPadding(0, dp(2), 0, 0) })
        if (imp.modelo.isNotBlank() && imp.modelo != imp.nombre) t.addView(texto(imp.modelo, 16f, GRIS))
        t.addView(texto(imp.resumenFormatos(), 16f, GRIS))
        val botones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        botones.addView(boton(if (enUso) "Usando" else "Usar esta", !enUso) { usar(imp) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        if (!esNueva) botones.addView(boton("Olvidar") { olvidar(imp) }, LinearLayout.LayoutParams(0, -2, 1f))
        t.addView(botones)
        return t
    }

    private fun usar(imp: Impresora) {
        Almacen.elegir(this, imp)
        nuevas.remove(imp.id)
        if (guardadas.none { it.id == imp.id }) guardadas.add(imp)
        Toast.makeText(this, imp.nombre + " lista para imprimir", Toast.LENGTH_SHORT).show()
        irA(0)
    }

    private fun olvidar(imp: Impresora) {
        AlertDialog.Builder(this)
            .setTitle("¿Olvidar esta impresora?")
            .setMessage(imp.nombre + "\n" + imp.host)
            .setPositiveButton("Olvidar") { _, _ ->
                Almacen.olvidarImpresora(this, imp.id)
                guardadas.removeAll { it.id == imp.id }
                pintar()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pedirIp() {
        val campo = EditText(this).apply {
            hint = "Ejemplo: 192.168.1.50"
            textSize = 22f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        AlertDialog.Builder(this)
            .setTitle("Dirección de la impresora")
            .setView(campo)
            .setPositiveButton("Probar") { _, _ -> probarIp(campo.text.toString().trim()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun probarIp(texto: String) {
        if (texto.isBlank()) return
        val limpio = texto.removePrefix("ipp://").removePrefix("ipps://").removePrefix("http://").removePrefix("https://").substringBefore('/')
        val host = limpio.substringBefore(':')
        val puertoDado = limpio.substringAfter(':', "").toIntOrNull()
        tEstado.text = "Probando $host…"
        thread {
            val intentos = if (puertoDado != null) listOf(Pair(puertoDado, false), Pair(puertoDado, true))
            else listOf(Pair(631, false), Pair(631, true), Pair(443, true))
            var hallada: Impresora? = null
            for ((p, tls) in intentos) {
                val r = try { IppCliente.sondear(host, p, tls) } catch (_: Exception) { null }
                if (r != null) { hallada = Impresora.nueva(r.first, r.second); break }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val h = hallada
                if (h == null) {
                    tEstado.text = "No encontré una impresora en $host. Revisa la dirección y que estés en el mismo WiFi."
                } else {
                    tEstado.text = "Encontrada: " + h.nombre
                    if (guardadas.none { it.id == h.id }) nuevas[h.id] = h
                    pintar()
                }
            }
        }
    }
}
