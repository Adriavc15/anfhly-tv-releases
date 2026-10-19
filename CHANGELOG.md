# Changelog

Todas las novedades y cambios notables del proyecto ANFHLY TV se documentan en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.0.0/).

---

## [1.1.9] - 2026-10-18

### Añadido
- Nuevo extractor **ByseSukior** (`bysesukior.com` y dominios espejo):
  - Algoritmo de descifrado AES-GCM en el payload del reproductor web para extracción de URLs de streaming.
  - Registro centralizado en `Extractor.kt` con autodetección de patrones de URL.
- Actualización de documentación y manifiesto de versiones `app/update.json`.

---

## [1.1.8] - 2026-10-18

### Corregido
- Extractor **VidHide**:
  - Incremento de timeouts de red HTTP para mitigar fallas de carga prematuras en conexiones lentas o servidores congestionados.

---

## [1.1.7] - 2026-10-18

### Añadido
- Nuevo diálogo de actualización integrado en Jetpack Compose:
  - Estética moderna monocromática adaptada para Android TV.
  - Indicador dinámico de progreso de descarga y botón de confirmación por D-Pad.

---

## [1.1.6] - 2026-10-18

### Corregido
- Scroll en Home Screen:
  - Eliminado el efecto de rebote y lentitud al alternar foco entre las tarjetas de contenido y el banner principal (Hero).

---

## [1.1.5] - 2026-10-18

### Añadido
- Ajuste de offsets de pivote de enfoque en filas de plataformas (`PlatformRow`).
- Animaciones fluidas de opacidad (`animated alpha`) durante la navegación por D-Pad.

---

## [1.1.4] - 2026-10-18

### Corregido
- Extractor **Okru**:
  - Corrección de fallo de reproducción con error HTTP 400.
  - Soporte de descompresión Brotli.
  - Inclusión de timeouts elásticos para evitar desconexiones inesperadas del socket.
