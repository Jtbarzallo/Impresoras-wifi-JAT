package ec.jat.impresion

import android.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pantalla "Historial": lo que se mandó a imprimir y cómo salió. */
class HistorialActivity : Pantalla() {

    override val pestana = 2

    private lateinit var caja: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }
        armar("Historial", ScrollView(this).apply { addView(caja) })
        pintar()
    }

    private fun pintar() {
        caja.removeAllViews()
        val datos = Almacen.historial(this)
        if (datos.isEmpty()) {
            caja.addView(texto("Todavía no has imprimido nada.", 19f, GRIS).apply { setPadding(dp(4), dp(16), dp(4), 0) })
            return
        }
        val formato = SimpleDateFormat("d MMM yyyy · HH:mm", Locale("es", "EC"))
        for (r in datos) {
            val t = tarjeta()
            t.addView(texto(r.archivo, 20f, TEXTO, true).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            val copias = if (r.copias == 1) "1 copia" else r.copias.toString() + " copias"
            t.addView(texto(formato.format(Date(r.fecha)) + " · " + copias, 16f, GRIS).apply { setPadding(0, dp(2), 0, 0) })
            t.addView(texto(r.impresora, 16f, GRIS))
            t.addView(texto((if (r.ok) "✓ " else "✗ ") + r.detalle, 17f, if (r.ok) 0xFF1E7D4B.toInt() else ROJO, true)
                .apply { setPadding(0, dp(6), 0, 0) })
            caja.addView(t, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        caja.addView(boton("Borrar historial") {
            AlertDialog.Builder(this)
                .setTitle("¿Borrar el historial?")
                .setPositiveButton("Borrar") { _, _ -> Almacen.borrarHistorial(this); pintar() }
                .setNegativeButton("Cancelar", null)
                .show()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }
}
