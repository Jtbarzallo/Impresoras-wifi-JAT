package ec.jat.impresion

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts

/** Pantalla "Ajustes": actualizaciones, respaldo y firma. */
class AjustesActivity : Pantalla() {

    override val pestana = 3

    private val elegirRespaldo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val n = Respaldo.restaurar(this, uri)
            val msg = if (n < 0) "Ese archivo no es un respaldo válido"
            else "Listo: se recuperaron $n impresora(s) y el historial"
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }

        val act = seccion(caja, "Actualizaciones")
        act.addView(texto("Impresión WiFi JAT  v" + versionApp(), 19f, TEXTO, true).apply { setPadding(0, 0, 0, dp(6)) })
        val s = Switch(this).apply {
            text = "Buscar versión nueva al abrir"; textSize = 18f; setTextColor(TEXTO)
            isChecked = Ajustes.autoActualizar(this@AjustesActivity)
            setPadding(0, dp(10), 0, dp(10))
            setOnCheckedChangeListener { _, v -> Ajustes.setAutoActualizar(this@AjustesActivity, v) }
        }
        act.addView(s)
        val estado = texto("", 16f, GRIS)
        act.addView(boton("Buscar actualización ahora", true) {
            ActualizarUI.revisar(this, silencioso = false) { estado.text = it }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        act.addView(estado.apply { setPadding(0, dp(8), 0, 0) })

        val resp = seccion(caja, "Respaldo")
        resp.addView(texto(
            "Tus impresoras y el historial se guardan solos en:\nDescargas/JATImpresion/respaldo_impresion_jat.json\n" +
                "Ese archivo no se borra si desinstalas la app o borras sus datos.",
            16f, GRIS).apply { setPadding(0, 0, 0, dp(10)) })
        resp.addView(boton("Guardar respaldo ahora") {
            val ok = Respaldo.guardar(this)
            Toast.makeText(this, if (ok) "Respaldo guardado en Descargas/JATImpresion" else "No se pudo guardar el respaldo", Toast.LENGTH_LONG).show()
        })
        resp.addView(boton("Restaurar desde un respaldo…") {
            elegirRespaldo.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        caja.addView(firma(), LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(18); bottomMargin = dp(10)
        })
        armar("Ajustes", ScrollView(this).apply { addView(caja) })
    }

    private fun seccion(caja: LinearLayout, t: String): LinearLayout {
        val c = tarjeta()
        c.addView(texto(t, 20f, TEXTO, true).apply { setPadding(0, 0, 0, dp(8)) })
        caja.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        return c
    }
}
