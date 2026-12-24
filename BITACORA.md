# Bitácora — Impresión WiFi JAT

> 📌 **Regla fija de Jorge (24 dic 2026), para todas las aplicaciones:** estar siempre a la vanguardia.
> En cada cambio: hacer lluvia de ideas, buscar mejoras en cualquier aspecto (no solo las que pide Jorge), avisarle y proponerle innovaciones. Lo propuesto se anota en la lista de mejoras y lo hecho, aquí.

> El código vive en el repositorio **Impresoras-wifi-JAT** (Impresi-n-WiFi-JAT e Impresion-WiFi-JAT están vacíos).

## 2026-12-23 · Tamaño de la letra
- Jorge: la letra sale muy grande al imprimir. Control A − / A + bajo la vista previa: achica toda la hoja (letras, tablas e imágenes) y la deja arriba y centrada.
- A tamaño normal el PDF se manda original. Achicado, se arma un PDF nuevo (Raster.pdf, hoja por hoja, 300 ppp). Vale también para "Imprimir con Android".
- Pruebas: PDF de 1, 2 y 25 hojas abiertos con MuPDF sin reparaciones ni avisos y comparados con el original; el de 2 hojas, también con Poppler. FALTA: prueba en el celular y la impresora de Jorge.

## 2026-12-23 · Formatos de impresora + vista previa + sello de cera
- Falla de Jorge: "Esta impresora no acepta PDF ni fotos por WiFi". Causa: la app solo mandaba PDF o JPEG.
- Raster.kt (sin Android, se prueba en PC): URF, PWG Raster, PCL 5 y PostScript. Orden: PDF, JPEG, URF, PWG, PS, PCL; ante el error 0x040A se pasa al siguiente.
- Se leen urf-supported, resoluciones, reverso de dos caras, papel (A4/Carta) y la ficha printer-device-id (CMD) para impresoras que solo anuncian octet-stream.
- Documento.kt: un solo dibujo de la hoja para la vista previa y para convertir, por franjas para gastar poca memoria.
- Los PDF enviados tal cual los acomoda la impresora: la vista previa es muy parecida, no exacta.
- Si no hay formato común (ej. Epson solo ESC/P-R): el mensaje dice qué acepta y aparece "Imprimir con Android".
- Pruebas: URF y PWG (color y gris, reverso girado) decodificados punto por punto iguales al original, 300 tamaños raros; PCL decodificado; PostScript abierto con Ghostscript; 6 impresoras simuladas para la elección del formato.
- FALTA: probar con la impresora real de Jorge y la vista previa en el Redmi.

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
