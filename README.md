# ANFHLYTV - Android TV App

[![Version](https://img.shields.io/badge/version-1.1.9-blue.svg)](https://github.com/Adriavc15/anfhly-tv-releases)
[![Platform](https://img.shields.io/badge/platform-Android%20TV-green.svg)](https://developer.android.com/tv)

Plataforma de Streaming para Android TV desarrollada en Kotlin con Jetpack Compose.

<img width="1897" height="990" alt="image" src="https://github.com/user-attachments/assets/6f166cf7-6fbc-443c-8d2a-90d21e1c4aa9" />

## Características

- **Autenticación Firebase**: Login/Registro con email y contraseña
- **Gestión de Perfiles**: Soporte multi-perfil con hasta 5 perfiles por usuario
- **Navegación TV-Optimized**: Navegación completa con control remoto D-Pad (flechas, Enter, Escape)
- **Home Screen**: Carrusel destacado interactivo, filas de contenido categorizado y animación fluida de foco
- **Películas y Series**: Interfaz dedicada para cada tipo de contenido
- **Búsqueda**: Búsqueda en tiempo real de películas y series
- **Configuración**: Ajustes de audio, video, subtítulos y privacidad
- **Reproductor Multimedia**: Reproductor de video avanzado con ExoPlayer (HLS, DASH, MP4) con aceleración por hardware
- **Motor de Extractores**: Soporte integrado para más de 50 servidores de streaming (ByseSukior con descifrado AES-GCM, Okru, VidHide, Vidmoly, Streamtape, etc.)
- **Actualizaciones OTA Integradas**: Diálogo monocromático en Compose con verificación contra GitHub Releases y descarga directa con barra de progreso

## Estructura del Proyecto

```
android-tv/
├── app/
│   ├── src/main/java/com/anfhly/streaming/
│   │   ├── data/
│   │   │   ├── model/           # Modelos de datos (User, Profile, Content, etc.)
│   │   │   ├── repository/      # Repositorios Firebase (Auth, Profile, Content, Watchlist)
│   │   │   └── local/           # DataStore para preferencias locales
│   │   ├── extractors/          # Motor de extracción de video (Byse, Okru, VidHide, etc.)
│   │   ├── updater/             # Sistema de actualización automática desde GitHub
│   │   ├── ui/
│   │   │   ├── screens/         # Pantallas (Login, Profiles, Home, Settings, Player, etc.)
│   │   │   ├── theme/           # Colores y temas TV
│   │   │   └── viewmodel/       # ViewModels
│   │   ├── MainActivity.kt      # Actividad principal y navegación
│   │   ├── PlayerActivity.kt    # Reproductor de video
│   │   └── AnfhlyApplication.kt # Configuración de Firebase
│   └── src/main/res/            # Recursos (layouts, strings, colores, drawables)
├── build.gradle                 # Configuración del proyecto
├── publish_release.ps1          # Automatización de compilación y publicación a GitHub Releases
└── settings.gradle
```

## Requisitos

- Android 5.0+ (API 21)
- Android TV con Leanback
- Conexión a Internet
- Firebase Project configurado

## Configuración Firebase

1. Crea un proyecto en [Firebase Console](https://console.firebase.google.com/)
2. Agrega una app Android con el package `com.anfhly.streaming`
3. Descarga `google-services.json` y colócalo en `app/`
4. Habilita Authentication (Email/Password) y Firestore Database

## Compilación y Publicación

```powershell
# Compilar proyecto en modo depuración
./gradlew.bat assembleDebug

# Compilar e instalar directamente en emulador/dispositivo conectado
./gradlew.bat installDebug

# Compilar y publicar automáticamente nueva release en GitHub
./publish_release.ps1 -Version "1.1.9"
```

## Controles del Control Remoto

| Tecla | Acción |
|-------|--------|
| Flechas ↑↓←→ | Navegación entre elementos |
| Enter/OK | Seleccionar elemento enfocado |
| Escape/Back | Volver atrás |
| Home | Ir al inicio |
| Play/Pause | Reproducir/Pausar en reproductor |

## Pantallas Implementadas

### 1. Splash Screen
- Logo animado ANFHLY
- Transición automática a Login o Home

### 2. Login Screen
- Pantalla de bienvenida
- Formulario de email/contraseña
- "Remember email" checkbox
- Navegación completa por control remoto
- Mensajes de error específicos

### 3. Profiles Screen
- Grid de perfiles (máx 5)
- Crear, editar, eliminar perfiles
- Perfiles bloqueados con PIN
- Avatares personalizables
- Selección de perfil

### 4. Home Screen
- Header con menú (Inicio, Películas, Series, Buscar, Perfil, Config)
- Carrusel destacado auto-rotativo
- Filas de contenido por categoría con animaciones suaves de foco y pivote
- Navegación 2D fluida optimizada para TV

### 5. Movies/Series Screens
- Carrusel destacado
- Grid de contenido
- Información detallada (rating, año, duración)

### 6. Search Screen
- Barra de búsqueda
- Resultados en tiempo real
- Filtros por tipo

### 7. Settings Screen
- Audio (idioma, habilitar/deshabilitar)
- Subtítulos (idioma, habilitar/deshabilitar)
- Video (calidad, auto-calidad)
- General (autoplay, idioma interfaz)
- Privacidad (control parental, notificaciones)
- Cuenta (logout, eliminar cuenta)
- Guardado automático

### 8. Player Screen
- ExoPlayer integrado
- Controles on-screen optimizados para D-Pad
- Seek adelante/atrás (10s)
- Indicador de progreso
- Buffering indicator y recuperación automática de fallos de red

## Extractores Multimedia Soportados

El reproductor cuenta con un motor modular de extracción con más de 50 servidores compatibles, entre ellos:
- **ByseSukior** (`bysesukior.com` y mirrors): Soporte con descifrado AES-GCM del playback
- **Okru**: Decodificación optimizada, compatibilidad Brotli y timeouts elásticos
- **VidHide**: Tiempos de conexión extendidos para servidores de alta latencia
- **Vidmoly, Streamtape, DoodStream, Filemoon, MixDrop, Voe, LuluVdo, UpZur, Vidoza**, y más.

## Historial de Versiones Recientes

Consulte el archivo [CHANGELOG.md](file:///d:/WEBS%20Sites%20personal/anfhly%20android/android-tv/CHANGELOG.md) para ver el historial detallado de cambios.

- **v1.1.9** (2026-10-18):
  - Nuevo extractor ByseSukior con descifrado de playback AES-GCM.
  - Registro de autodetección en `Extractor.kt`.
- **v1.1.8** (2026-10-18):
  - Aumento de timeouts HTTP en extractor VidHide para evitar fallos por conexiones lentas.
- **v1.1.7** (2026-10-18):
  - Diálogo de actualización moderno monocromático en Compose con barra de progreso integrada.
- **v1.1.6** (2026-10-18):
  - Corrección de rebote y fluidez en el scroll del Home Screen al alternar foco entre filas y tarjetas.
- **v1.1.5** (2026-10-18):
  - Offsets de pivote de foco en filas de plataformas y animaciones de alfa.
- **v1.1.4** (2026-10-18):
  - Corrección en Okru (resolución HTTP 400 y decodificación Brotli con timeouts de conexión).

## Arquitectura

- **MVVM**: Model-View-ViewModel
- **Repository Pattern**: Abstracción de fuentes de datos
- **Dependency Injection**: Manual con factories
- **State Flow**: Para UI reactiva
- **Navigation**: State-based composition

## Dependencias Principales

- Jetpack Compose for TV (`androidx.tv:tv-material`, `tv-foundation`)
- Firebase Auth & Firestore
- ExoPlayer (`androidx.media3`)
- Retrofit & OkHttp
- Coil (carga de imágenes)
- Kotlin Coroutines & Serialization
- AndroidX TV Leanback

## Licencia

Proyecto privado - ANFHLY Streaming Platform
