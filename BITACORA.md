# Bitácora — Impresión WiFi JAT

## 2026-12-19 · v1.0
- Jorge pidió una aplicación que busque las impresoras WiFi y mande a imprimir. Repositorio: Impresi-n-WiFi-JAT (vacío al empezar).
- App nativa Android (Kotlin, sin librerías extra). Misma llave jat.keystore, mismo estilo del Reproductor JAT y mismo sistema de actualización que JAT Cámara (Releases de GitHub).
- Decisión: hablar IPP directo con la impresora (es el protocolo de AirPrint/Mopria) en vez de usar el servicio de impresión de Android, porque así la app busca, elige y manda sin depender de complementos instalados.
- Búsqueda: NsdManager (mDNS) + revisión de las 254 direcciones de la red con puerto 631. Se ignoran direcciones IPv6 de mDNS (no sirven para HTTP local); el escaneo encuentra la IPv4. Mismo equipo = una sola entrada (por dirección).
- Rutas IPP probadas en orden: la que anuncia la impresora (rp), ipp/print, ipp, (vacía), ipp/printer, printers/ipp.
- Formatos: PDF si la impresora lo acepta; si no, JPEG (PDF → una foto por hoja a 200 ppp, tope 2600 px). Fotos con fondo blanco y orientación EXIF corregida.
- Seguridad: solo direcciones privadas; para ipps se aceptan certificados propios de la impresora (solo en red local).
- Regla de respaldo aplicada: impresoras e historial se escriben a Descargas/JATImpresion/respaldo_impresion_jat.json cada vez que cambian; Ajustes tiene "Restaurar".

### Pruebas duras hechas antes de entregar
- Codificador/lector IPP probado contra una impresora simulada independiente (Python): Get-Printer-Attributes, Print-Job (100 000 bytes, nombre con ñ/tildes, copias/caras/color), Get-Job-Attributes. Verificado byte a byte el pedido que recibe la impresora.
- Valores múltiples (formatos), rangos (copias 1-99), colecciones ignoradas sin dañar los atributos siguientes.
- Ruta mala → prueba las demás y encuentra la buena; 404 detectado; puerto cerrado → null; IP pública bloqueada; respuesta dañada detectada.
- HTTPS con certificado propio (ipps) probado.
- Todo el código de Android compilado contra android.jar (API 33) sin errores; recursos y XML revisados.
- NO probado aún en un celular ni con una impresora real: falta la prueba de Jorge (ver "Pendiente de probar").

### Pendiente de probar con impresora real
- Búsqueda por mDNS en el Redmi Note 11.
- Impresión de PDF, de foto y de PDF en impresora que solo acepta JPEG.
- Guardado/restauración del respaldo después de desinstalar y reinstalar.
