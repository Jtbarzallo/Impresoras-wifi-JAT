# **Impresión WiFi JAT**

App para Android (hecha para el Redmi Note 11) que **busca las impresoras WiFi** de la casa u oficina y **manda a imprimir** PDF y fotos. Interfaz clara con el mismo estilo del Reproductor JAT, letra grande.

**Descargar:** sección *Releases* → `ImpresionWiFiJAT.apk` (se compila sola con GitHub Actions en cada cambio).
La app avisa sola cuando hay una versión nueva (⚙ Ajustes → Actualizaciones).

## Cómo se usa
1. **Impresoras** → la app busca sola (tarda unos segundos) → **Usar esta**.
2. **Imprimir** → **Elegir PDF o fotos** (o compartir un PDF/foto desde WhatsApp, Galería o Archivos hacia la app).
3. Elegir copias, color o blanco y negro, 1 o 2 caras → **IMPRIMIR**. La app avisa si salió bien o qué falló (sin papel, tapa abierta, etc.).

## Cómo busca
- **Bonjour/mDNS** (`_ipp._tcp` y `_ipps._tcp`), lo que usan AirPrint y Mopria.
- **Revisión de la red** (direcciones .1 a .254, puerto 631) por si la impresora no se anuncia.
- **Agregar por dirección (IP)** si aun así no aparece.

## Cómo imprime
Protocolo **IPP** (el estándar de AirPrint/Mopria), directo a la impresora, sin servicios en internet.
- Si la impresora acepta **PDF**: se manda el PDF tal cual (todas las hojas, copias y dos caras).
- Si solo acepta **JPEG**: cada hoja del PDF se pasa a foto y se manda una por una.
- Fotos: se enderezan según la cámara, se ponen sobre fondo blanco y se mandan como JPEG (o como PDF si la impresora no acepta JPEG).
- Solo se imprime en direcciones de la red local (192.168.x.x, 10.x.x.x, 172.16-31.x.x).

## Respaldo
Impresoras e historial se guardan solos en **Descargas/JATImpresion/respaldo_impresion_jat.json**. No se borra si se desinstala la app o se borran sus datos. Ajustes → *Restaurar desde un respaldo…* lo recupera.

## Requisitos
Android 10 o más nuevo. Celular e impresora en el mismo WiFi. Impresora con AirPrint / Mopria / IPP (casi todas desde 2015).

---
JanOceans · JAT – Jorge Andrés Toledo · Cuenca, Ecuador · diciembre 2026
