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

## Ideas pendientes (lluvia de ideas, sin hacer)
- [ ] Imprimir páginas elegidas de un PDF (ej. "1-3, 5").
- [ ] Vista previa del PDF/foto antes de imprimir.
- [ ] Tamaño de papel (A4 / Carta) y calidad.
- [ ] Imprimir desde el escáner de JAT Cámara (enviar directo a esta app).
- [ ] Estado de tinta/tóner de la impresora.
- [ ] Impresoras que solo aceptan formatos propios (PCL/PostScript): por ahora la app avisa que no puede.
- [ ] Imprimir documentos Word/Excel (hoy hay que pasarlos a PDF).
- [ ] PDF de varias hojas en impresoras que solo aceptan JPEG: hoy no se respetan "2 caras" ni el orden de copias.
