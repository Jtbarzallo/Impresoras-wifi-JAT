package ec.jat.impresion

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Busca impresoras WiFi de dos maneras a la vez:
 * 1) Bonjour/mDNS (lo que usan AirPrint y Mopria): las impresoras se anuncian solas.
 * 2) Revisando las direcciones de la red (192.168.x.1 al 254) por si la impresora no se anuncia.
 * Todos los avisos llegan en el hilo principal.
 */
class Descubrir(
    private val c: Context,
    private val alEncontrar: (Impresora) -> Unit,
    private val alEstado: (String) -> Unit
) {
    private val nsd = c.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val principal = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(40)
    private val escuchas = ArrayList<NsdManager.DiscoveryListener>()
    private val cola = java.util.ArrayDeque<NsdServiceInfo>()
    private var resolviendo = false
    private var ficha = 0

    @Volatile private var activo = false
    private val conocidas = ConcurrentHashMap<String, Impresora>()
    private val conNombreDeRed = ConcurrentHashMap.newKeySet<String>()
    private val pendientes = AtomicInteger(0)

    private fun enPrincipal(f: () -> Unit) = principal.post { if (activo) f() }

    fun iniciar() {
        if (activo) return
        activo = true
        conocidas.clear(); conNombreDeRed.clear()
        val red = redLocal()
        if (red == null) {
            alEstado("No hay WiFi. Conecta el celular a la misma red WiFi de la impresora.")
            activo = false
            return
        }
        alEstado("Buscando impresoras…")

        for (tipo in listOf("_ipp._tcp", "_ipps._tcp")) {
            val e = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onStartDiscoveryFailed(t: String, code: Int) {}
                override fun onStopDiscoveryFailed(t: String, code: Int) {}
                override fun onServiceLost(s: NsdServiceInfo) {}
                override fun onServiceFound(s: NsdServiceInfo) {
                    synchronized(cola) { cola.add(s) }
                    siguiente()
                }
            }
            try { nsd.discoverServices(tipo, NsdManager.PROTOCOL_DNS_SD, e); escuchas.add(e) } catch (_: Exception) {}
        }

        escanearRed(red.first)

        // A los 25 segundos se da por terminada la búsqueda
        principal.postDelayed({ if (activo) detener(true) }, 25000)
    }

    fun detener(mostrarFinal: Boolean = false) {
        if (!activo) return
        activo = false
        for (e in escuchas) try { nsd.stopServiceDiscovery(e) } catch (_: Exception) {}
        escuchas.clear()
        synchronized(cola) { cola.clear(); resolviendo = false }
        pool.shutdownNow()
        if (mostrarFinal) {
            val n = conocidas.size
            alEstado(if (n == 0) "No encontré impresoras" else if (n == 1) "Encontré 1 impresora" else "Encontré $n impresoras")
        }
    }

    // ---------- mDNS ----------

    private fun siguiente() {
        val s: NsdServiceInfo
        synchronized(cola) {
            if (resolviendo) return
            s = cola.poll() ?: return
            resolviendo = true
        }
        val mi = ++ficha
        try {
            nsd.resolveService(s, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, code: Int) { fin(mi) }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    try { procesar(i) } catch (_: Exception) {}
                    fin(mi)
                }
            })
        } catch (_: Exception) { fin(mi) }
        // Por si Android nunca responde
        principal.postDelayed({ if (ficha == mi) fin(mi) }, 6000)
    }

    private fun fin(mi: Int) {
        if (mi != ficha && mi != 0) return
        synchronized(cola) { resolviendo = false }
        if (activo) siguiente()
    }

    private fun procesar(i: NsdServiceInfo) {
        val dir = i.host ?: return
        if (dir is Inet6Address) return // las direcciones IPv6 locales no sirven para imprimir; el escaneo encuentra la IPv4
        val ip = dir.hostAddress ?: return
        val puerto = i.port
        val tls = i.serviceType?.contains("_ipps") == true
        val rp = i.attributes["rp"]?.let { String(it) }
        val nombre = i.attributes["ty"]?.let { String(it) }?.takeIf { it.isNotBlank() } ?: limpiarNombre(i.serviceName)
        pendientes.incrementAndGet()
        try {
            pool.execute {
                try { comprobar(ip, puerto, tls, rp, nombre, true) } finally { pendientes.decrementAndGet() }
            }
        } catch (_: Exception) {}
    }

    private fun limpiarNombre(n: String?): String =
        (n ?: "Impresora").replace(Regex("\\\\(\\d{3})")) { m -> m.groupValues[1].toInt().toChar().toString() }

    // ---------- Escaneo de la red ----------

    private fun escanearRed(miIp: String) {
        val p = miIp.split('.')
        if (p.size != 4) return
        val base = p[0] + "." + p[1] + "." + p[2] + "."
        for (n in 1..254) {
            val ip = base + n
            if (ip == miIp) continue
            try {
                pool.execute {
                    if (!activo) return@execute
                    if (puertoAbierto(ip, 631)) comprobar(ip, 631, false, null, null, false)
                }
            } catch (_: Exception) {}
        }
    }

    private fun puertoAbierto(ip: String, puerto: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, puerto), 450); true }
    } catch (_: Exception) { false }

    // ---------- Comprobar y avisar ----------

    private fun comprobar(ip: String, puerto: Int, tls: Boolean, rp: String?, nombreRed: String?, deMdns: Boolean) {
        if (!activo) return
        val previa = conocidas[ip]
        // El escaneo no pisa lo que ya encontró mDNS; ipp (sin cifrar) se prefiere sobre ipps
        if (previa != null && !deMdns) return
        if (previa != null && conNombreDeRed.contains(ip) && !(previa.tls && !tls)) return

        val r = IppCliente.sondear(ip, puerto, tls, rp)
        val imp: Impresora = if (r != null) {
            Impresora.nueva(r.first, r.second, nombreRed)
        } else if (deMdns) {
            // Se anunció pero no contestó: se muestra igual, con la ruta que dijo
            Impresora(ip, puerto, (rp ?: "ipp/print").trim('/'), tls, nombreRed ?: ip)
        } else return

        if (!activo) return
        conocidas[ip] = imp
        if (deMdns) conNombreDeRed.add(ip)
        enPrincipal { alEncontrar(imp) }
    }

    /** (mi dirección IPv4, largo del prefijo) si el celular está en una red WiFi o cable. */
    private fun redLocal(): Pair<String, Int>? {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val red = cm.activeNetwork ?: return null
        val cap = cm.getNetworkCapabilities(red) ?: return null
        if (!cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        val lp = cm.getLinkProperties(red) ?: return null
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        return Pair(la.address.hostAddress ?: return null, la.prefixLength)
    }
}
