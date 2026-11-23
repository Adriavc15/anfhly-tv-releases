# Changelog

Todas las novedades y cambios notables del proyecto ANFHLY TV se documentan en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.0.0/).

---

## [1.2.1] - 2026-11-23

### Mejorado
- **Reproductor de Video (PlayerActivity / SurfaceView)**:
  - Migración de `TextureView` a `SurfaceView` (`activity_player_tv.xml`): eliminación del cuello de botella de la GPU (cero caídas de frames) y soporte nativo completo para **HDR10, HLG y Dolby Vision** (corrección de colores lavados/desaturados).
  - Optimización inteligente para reproducción **4K / 2K**: detección de capacidades reales de silicio por códec (prevención de caída a decodificación lenta por CPU en flujos H.264 mayores a 1080p).
  - Optimización de memoria de buffer en televisores: reducción de buffer de 256 MB a 64 MB para mitigar pausas por Garbage Collector en dispositivos con 1.8 GB - 2 GB de RAM.
  - Ampliación del límite de bitrate en ExoPlayer a 35 Mbps para flujos 4K UHD.
  - Extractor Okru: desbloqueo de calidades 4K y 2K en el menú manual.

- **Navegación en Pantalla de Inicio (HomeScreen)**:
  - Navegación D-pad instantánea: sustitución de `SubcomposeAsyncImage` por `AsyncImage` ligero en tarjetas y banners.
  - Eliminación de animaciones de padding que provocaban relayouts continuos (60 passes/seg) en Compose for TV, reemplazándolas por escalado nativo por hardware (`ClickableSurfaceDefaults.scale`).
  - Optimización del cargador de imágenes Coil (`ImageLoaderFactory`): activación de `allowRgb565(true)` y desactivación de crossfade innecesario, reduciendo el consumo de RAM de texturas en un 50%.

---

## [1.2.0] - 2026-10-27

### Añadido
- Detección adaptativa de hardware y decodificadores (`DeviceCapabilityDetector`).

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
