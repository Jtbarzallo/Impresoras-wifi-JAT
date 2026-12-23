# Lista de mejoras — Impresión WiFi JAT

## Hechas (v1.0 — 2026-12-19)
- [x] App Android (APK) que se compila sola en GitHub y se publica en Releases, firmada con jat.keystore.
- [x] Búsqueda de impresoras por mDNS (`_ipp._tcp`, `_ipps._tcp`) y por revisión de la red (puerto 631).
- [x] Agregar impresora por IP (con puerto opcional; prueba ipp 631, ipps 631 y 443).
- [x] Impresión por IPP: PDF directo, hojas de PDF a JPEG, fotos a JPEG o a PDF según lo que acepte la impresora.
- [x] Opciones: copias, color / blanco y negro, 1 o 2 caras (solo si la impresora lo dice).
- [x] Seguimiento del trabajo (cola → imprimiendo → impreso) y mensajes claros de error (sin papel, tapa, atasco, sin conexión).
- [x] Compartir PDF/fotos desde otras apps hacia la app; "Abrir con" para PDF.
- [x] Historial de impresiones.
- [x] Respaldo automático en Descargas/JATImpresion + restaurar.
- [x] Actualizaciones desde GitHub (Releases).
- [x] Letra grande, botones grandes, firma JanOceans en Ajustes.

## Hechas (2026-12-23)
- [x] Vista previa "Así va a salir": hoja por hoja, con flechas, en gris si se elige blanco y negro; al tocarla se ve grande con zoom.
- [x] Impresoras que no aceptan PDF ni JPEG: la app convierte a URF (AirPrint), PWG Raster (Mopria), PostScript o PCL 5.
- [x] Si la impresora rechaza un formato, se prueba el siguiente.
- [x] Botón "Imprimir con Android" cuando algo falla.
- [x] Ícono sello de cera roja con impresora cromada.
- [x] "Tamaño de la letra" (A − / A +, de 40 % a normal) con vista previa al instante; la app recuerda el último.

## Ideas pendientes (lluvia de ideas, sin hacer)
- [ ] Imprimir páginas elegidas de un PDF (ej. "1-3, 5").
- [ ] Tamaño de papel (A4 / Carta) y calidad.
- [ ] Imprimir desde el escáner de JAT Cámara (enviar directo a esta app).
- [ ] Estado de tinta/tóner de la impresora.
- [ ] Formato propio de Epson (ESC/P-R): hoy sale por "Imprimir con Android" con el complemento de la marca.
- [ ] PCL a color (hoy el PCL sale en blanco y negro).
- [ ] Imprimir documentos Word/Excel (hoy hay que pasarlos a PDF).
- [ ] PDF de varias hojas en impresoras que solo aceptan JPEG: hoy no se respetan "2 caras" ni el orden de copias.
