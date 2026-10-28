package com.anfhly.streaming.extractors

import android.util.Log
import androidx.media3.common.MimeTypes
import com.anfhly.streaming.utils.JsoupConverterFactory
import com.anfhly.streaming.utils.DeviceCapabilityDetector
import com.anfhly.streaming.data.model.Video
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.pow

class OkruExtractor : Extractor() {

    override val name = "Okru"
    override val mainUrl = "https://ok.ru"

    private val service = Service.build(mainUrl)

    // User-Agent compartido para todas las peticiones
    private val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    companion object {
        // Interceptor de reintentos con backoff exponencial
        val retryInterceptor = okhttp3.Interceptor { chain ->
            val request = chain.request()
            val retryCount = AtomicInteger(0)
            val maxRetries = 3

            var lastException: Exception? = null
            while (retryCount.get() < maxRetries) {
                try {
                    val response = chain.proceed(request)
                    if (response.isSuccessful) {
                        return@Interceptor response
                    }
                    response.close()
                    // Si el error es 5xx o 429 (too many requests), reintentar
                    if (response.code in 500..599 || response.code == 429) {
                        val waitTime = (2.0.pow(retryCount.get().toDouble()) * 1000).toLong()
                        Log.w("OkruExtractor", "Request failed with ${response.code}, retrying in ${waitTime}ms (attempt ${retryCount.get() + 1}/$maxRetries)")
                        Thread.sleep(waitTime)
                        retryCount.incrementAndGet()
                        lastException = Exception("HTTP ${response.code}")
                        continue
                    }
                    return@Interceptor response
                } catch (e: Exception) {
                    lastException = e
                    val shouldRetry = e is java.net.SocketTimeoutException ||
                                     e is java.net.ConnectException ||
                                     e is java.net.UnknownHostException

                    if (shouldRetry && retryCount.get() < maxRetries - 1) {
                        val waitTime = (2.0.pow(retryCount.get().toDouble()) * 1000).toLong()
                        Log.w("OkruExtractor", "Connection error: ${e.message}, retrying in ${waitTime}ms (attempt ${retryCount.get() + 1}/$maxRetries)")
                        Thread.sleep(waitTime)
                        retryCount.incrementAndGet()
                    } else {
                        throw e
                    }
                }
            }
            throw lastException ?: Exception("Max retries exceeded")
        }
    }

    override suspend fun extract(link: String): Video {
        val startTime = System.currentTimeMillis()
        Log.d("OkruExtractor", "Starting extraction for: $link")

        // Detectar capacidades del dispositivo
        val deviceCaps = context?.let { DeviceCapabilityDetector.detectCapabilities(it) }
        if (deviceCaps != null) {
            Log.d("OkruExtractor", "Device capabilities: max ${deviceCaps.maxRecommendedHeight}p, ${deviceCaps.totalRamMB}MB RAM")
            Log.d("OkruExtractor", "Reason: ${deviceCaps.reason}")
        } else {
            Log.w("OkruExtractor", "Context not available, cannot detect device capabilities")
        }

        // Extraer ID numérico del video desde la URL
        val videoId = Regex("(?:video|videoembed|movie)/(\\d+)").find(link)?.groupValues?.get(1)
            ?: Regex("(\\d{10,})").find(link)?.groupValues?.get(1)

        var rawJson: JSONObject? = null

        // ── Paso 1: API directa de ok.ru (videoPlayerMetadata) ──────────────────
        if (videoId != null) {
            rawJson = fetchMetadataApi(videoId)
        }

        // ── Paso 2: Fallback — scraping de HTML ──────────────────────────────────
        if (rawJson == null) {
            rawJson = fetchMetadataHtml(link)
        }

        checkJsonForErrors(rawJson)

        val elapsed1 = System.currentTimeMillis() - startTime
        Log.d("OkruExtractor", "Metadata obtained in ${elapsed1}ms")

        // ── Extraer HLS y calidades MP4 del JSON ─────────────────────────────────
        val uniqueVideos = mutableListOf<Pair<String, String>>() // (label, url)

        // URLs de calidades que provienen del manifiesto HLS (son playlists HLS,
        // no archivos MP4 progresivos aunque no contengan ".m3u8" en la URL)
        val hlsQualityUrls = mutableSetOf<String>()

        // Buscar manifiesto HLS (ondemandHls o hlsManifestUrl)
        val hlsUrl = rawJson.optString("ondemandHls").ifBlank { null }
            ?: rawJson.optString("hlsManifestUrl").ifBlank { null }

        // 1) Calidades MP4 progresivas PRIMERO: son URLs directas verificadas y deben
        //    ganar el dedupe por etiqueta. Si el manifiesto HLS se procesa antes, sus
        //    pistas (mismas etiquetas: 4K, 1080p, 720p...) descartan el MP4 y la app
        //    intenta reproducir una playlist HLS como MP4 progresivo -> HTTP 400.
        val videosArray: JSONArray? = rawJson.optJSONArray("videos")
        if (videosArray != null) {
            for (i in 0 until videosArray.length()) {
                val item = videosArray.optJSONObject(i) ?: continue
                val rawName = item.optString("name")
                val url = item.optString("url")
                if (url.isBlank() || !url.startsWith("http")) continue
                val label = fixQuality(rawName)
                if (uniqueVideos.none { it.first == label }) {
                    uniqueVideos.add(Pair(label, url))
                    Log.d("OkruExtractor", "MP4 quality: $label -> ${url.take(50)}...")
                }
            }
        }

        // 2) Manifiesto HLS: calidad "Auto" (adaptativa) y pistas individuales
        if (!hlsUrl.isNullOrBlank()) {
            Log.d("OkruExtractor", "Found HLS manifest: ${hlsUrl.take(60)}...")
            if (uniqueVideos.none { it.first == "Auto" }) {
                uniqueVideos.add(Pair("Auto", hlsUrl))
            }
            // Si hay manifiesto HLS, descargarlo y extraer pistas individuales
            // (solo se añaden las etiquetas que no cubre el array MP4)
            parseHlsManifest(hlsUrl, uniqueVideos, hlsQualityUrls)
        }

        if (uniqueVideos.isEmpty()) {
            throw Exception("No se encontraron videos válidos en Ok.ru")
        }

        // Filtrar calidades según las capacidades del dispositivo
        val filteredVideos = if (deviceCaps != null) {
            uniqueVideos.filter { (label, _) ->
                val height = DeviceCapabilityDetector.qualityLabelToHeight(label)
                // Auto siempre permitido (HLS adaptativo)
                // Filtrar calidades que excedan las capacidades del dispositivo
                if (height == 0) {
                    true // Auto
                } else if (height > deviceCaps.maxRecommendedHeight) {
                    Log.d("OkruExtractor", "Filtering out $label (${height}p) - exceeds device max ${deviceCaps.maxRecommendedHeight}p")
                    false
                } else {
                    true
                }
            }
        } else {
            uniqueVideos
        }

        val finalVideos = if (filteredVideos.isEmpty()) {
            Log.w("OkruExtractor", "All qualities filtered out, using original list")
            uniqueVideos
        } else {
            filteredVideos
        }

        // Ordenar calidades de mejor a peor (Auto primero para HLS adaptativo)
        val qualityOrder = listOf("Auto", "4K", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p")
        val sortedVideos = finalVideos.distinctBy { it.first }
            .sortedBy { qualityOrder.indexOf(it.first).let { idx -> if (idx >= 0) idx else Int.MAX_VALUE } }

        Log.d("OkruExtractor", "Available qualities: ${sortedVideos.map { it.first }}")

        // Seleccionar calidad por defecto basada en las capacidades del dispositivo
        val default = if (deviceCaps != null) {
            selectBestQualityForDevice(sortedVideos, deviceCaps, hlsQualityUrls)
        } else {
            // Sin información del dispositivo, usar lógica anterior
            sortedVideos.find { it.first == "720p" && !it.second.contains(".m3u8", ignoreCase = true) && !hlsQualityUrls.contains(it.second) }
                ?: sortedVideos.find { it.first == "480p" && !it.second.contains(".m3u8", ignoreCase = true) && !hlsQualityUrls.contains(it.second) }
                ?: sortedVideos.find { it.first == "Auto" }
                ?: sortedVideos.find { it.first == "720p" }
                ?: sortedVideos.find { it.first == "480p" }
                ?: sortedVideos.find { it.first == "360p" }
                ?: sortedVideos.find { it.first == "1080p" }
                ?: sortedVideos.first()
        }
        
        Log.d("OkruExtractor", "Default quality selected: ${default.first}")

        // SIEMPRE devolver calidades manuales para Ok.ru
        // Esto permite al usuario seleccionar cualquier calidad
        val qualities = sortedVideos.map { (label, url) ->
            Video.Quality(
                label = label,
                url = url,
                selected = label == default.first,
                // Tipo MIME real de cada URL: el manifiesto "Auto" y las pistas
                // extraídas de él son HLS aunque su URL no termine en ".m3u8"
                mimeType = if (url == hlsUrl || hlsQualityUrls.contains(url)) {
                    MimeTypes.APPLICATION_M3U8
                } else {
                    MimeTypes.VIDEO_MP4
                }
            )
        }

        // Extraer subtítulos
        val subtitles = extractSubtitles(rawJson)
        Log.d("OkruExtractor", "Found ${subtitles.size} subtitles")

        // Determinar MIME type de la URL por defecto
        val mimeType = when {
            default.first == "Auto" ||
            default.second == hlsUrl ||
            hlsQualityUrls.contains(default.second) ||
            default.second.contains(".m3u8", ignoreCase = true) ||
            default.second.contains("hls", ignoreCase = true) ||
            default.second.contains("ondemandhls", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
            else -> MimeTypes.VIDEO_MP4
        }

        val totalMs = System.currentTimeMillis() - startTime
        Log.d("OkruExtractor", "Extraction completed in ${totalMs}ms. mimeType=$mimeType")

        return Video(
            source = default.second,
            subtitles = subtitles,
            headers = mapOf(
                "Referer"    to "https://ok.ru/",
                "User-Agent" to userAgent,
                "Origin"     to "https://ok.ru"
            ),
            type = mimeType,
            extraBuffering = false, // Desactivar buffering extra para OK.ru - causaba lentitud excesiva
            qualities = qualities
        )
    }

    // ────────────────────────────────────────────────────────────────────────────
    // Métodos privados de extracción
    // ────────────────────────────────────────────────────────────────────────────

    /**
     * Intenta obtener los metadatos del video mediante la API JSON de ok.ru.
     * Retorna un JSONObject si tiene éxito, null si la API no responde o no devuelve
     * datos de video utilizables.
     */
    private suspend fun fetchMetadataApi(videoId: String): JSONObject? {
        return withContext(Dispatchers.IO) {
            try {
                Log.d("OkruExtractor", "Trying API for videoId=$videoId")
                val client = OkHttpClient.Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .connectTimeout(45, TimeUnit.SECONDS)
                    .readTimeout(90, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .addInterceptor(retryInterceptor)
                    .addInterceptor { chain ->
                        chain.proceed(
                            chain.request().newBuilder()
                                .header("User-Agent", userAgent)
                                .header("Accept", "application/json, text/plain, */*")
                                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                                // No fijar Accept-Encoding: si lo anunciamos nosotros,
                                // OkHttp NO descomprime la respuesta (y el CDN de ok.ru
                                // responde brotli, que OkHttp no soporta) -> cuerpo binario
                                .header("Connection", "keep-alive")
                                .header("Referer", "https://ok.ru/")
                                .header("Origin", "https://ok.ru")
                                .header("X-Requested-With", "XMLHttpRequest")
                                .header("Cache-Control", "no-cache")
                                .header("Pragma", "no-cache")
                                .build()
                        )
                    }
                    .build()
                val body = okhttp3.FormBody.Builder()
                    .add("mid", videoId)
                    .build()
                val request = okhttp3.Request.Builder()
                    .url("https://ok.ru/dk?cmd=videoPlayerMetadata")
                    .post(body)
                    .build()

                val responseText = client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }

                if (responseText.isNullOrBlank()) return@withContext null

                val json = JSONObject(responseText)

                // Si el JSON tiene error, lanzar excepción descriptiva ahora mismo
                val error = json.optString("error")
                if (error.isNotBlank()) {
                    val msg = when (error) {
                        "copyrightsRestricted" -> "El video de Ok.ru ha sido bloqueado por derechos de autor"
                        "notFound"             -> "El video de Ok.ru no fue encontrado o ha sido eliminado"
                        "userNotFound"         -> "El canal de Ok.ru no existe"
                        else                   -> "Error de Ok.ru: $error"
                    }
                    throw Exception(msg)
                }

                // Solo considerar útil si tiene videos o manifest HLS
                if (json.has("videos") || json.has("ondemandHls") || json.has("hlsManifestUrl")) {
                    Log.d("OkruExtractor", "API returned valid metadata")
                    json
                } else {
                    Log.w("OkruExtractor", "API returned JSON but no video data, falling back to HTML")
                    null
                }
            } catch (e: Exception) {
                if (e.message?.startsWith("El video") == true ||
                    e.message?.startsWith("El canal") == true ||
                    e.message?.startsWith("Error de Ok.ru") == true) throw e
                Log.w("OkruExtractor", "API fetch failed: ${e.message}")
                // Si es un error de conexión, lanzar excepción más descriptiva
                if (e is java.net.SocketTimeoutException) {
                    Log.e("OkruExtractor", "Connection timeout during API fetch")
                    throw Exception("Error de conexión con el servidor de Ok.ru: tiempo de espera agotado. Intenta de nuevo o verifica tu conexión a internet.")
                }
                if (e is java.net.UnknownHostException) {
                    Log.e("OkruExtractor", "Unknown host during API fetch")
                    throw Exception("Error de conexión con el servidor de Ok.ru: no se puede resolver el nombre del servidor. Verifica tu conexión a internet.")
                }
                if (e is java.net.ConnectException) {
                    Log.e("OkruExtractor", "Connection refused during API fetch")
                    throw Exception("Error de conexión con el servidor de Ok.ru: no se pudo establecer la conexión. El servidor podría estar temporalmente indisponible o bloqueando el acceso.")
                }
                Log.w("OkruExtractor", "API error fallback to HTML: ${e.javaClass.simpleName} - ${e.message}")
                null
            }
        }
    }

    /**
     * Fallback: descarga el HTML de la página de ok.ru y extrae el JSON de metadatos
     * del atributo data-options del elemento de video.
     */
    private suspend fun fetchMetadataHtml(link: String): JSONObject {
        try {
            val desktopLink = link.replace("m.ok.ru", "ok.ru")
            Log.d("OkruExtractor", "Fetching HTML from: $desktopLink")
            val document = service.get(desktopLink)
            val html = document.html()

        if (html.contains("vp_video_stub_txt") || html.contains("copyrightsRestricted")) {
            throw Exception("El video de Ok.ru está bloqueado por derechos de autor")
        }

        // data-options contiene el JSON de configuración del reproductor, URL-encoded
        val rawOptions = document.selectFirst("div[data-options]")?.attr("data-options")
            ?: document.selectFirst("div[data-module='OKVideo']")?.attr("data-options")
            ?: Regex("""data-options=["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: throw Exception("No se encontró información del video en Ok.ru")

        // Jsoup decodifica automáticamente entidades HTML en atributos, pero el valor
        // a su vez contiene JSON escapado dentro de un campo "flashvars" o similar.
        // Intentar parsear directamente como JSON y si falla, buscar el sub-objeto de video.
        return try {
            val outerJson = JSONObject(rawOptions)
            // En data-options el JSON de video suele estar bajo "flashvars.metadata" o directamente
            val flashvars = outerJson.optJSONObject("flashvars")
            val metadataStr = flashvars?.optString("metadata")
            if (!metadataStr.isNullOrBlank()) {
                JSONObject(metadataStr)
            } else {
                outerJson
            }
        } catch (e: Exception) {
            // Si el raw contiene el JSON de video directamente (escapado con backslash)
            val unescaped = rawOptions
                .replace("\\\"", "\"")
                .replace("\\/", "/")
                .replace("\\u0026", "&")
            try {
                JSONObject(unescaped)
            } catch (e2: Exception) {
                // Última opción: extraer el sub-JSON que empieza en "videos"
                val startIndex = unescaped.indexOf("{\"videos\"")
                    .takeIf { it >= 0 }
                    ?: unescaped.indexOf("{\\\"videos\\\"")
                        .takeIf { it >= 0 }
                    ?: throw Exception("No se pudo parsear el JSON de Ok.ru: ${e2.message}")
                JSONObject(unescaped.substring(startIndex))
            }
        }
        } catch (e: Exception) {
            // Manejar errores de conexión específicos
            if (e is java.net.SocketTimeoutException) {
                Log.e("OkruExtractor", "Connection timeout during HTML fetch")
                throw Exception("Error de conexión con el servidor de Ok.ru: tiempo de espera agotado al intentar descargar la página. El servidor podría estar saturado. Intenta de nuevo en unos minutos.")
            }
            if (e is java.net.UnknownHostException) {
                Log.e("OkruExtractor", "Unknown host during HTML fetch")
                throw Exception("Error de conexión con el servidor de Ok.ru: no se puede resolver el nombre del servidor. Verifica tu conexión a internet o si el dominio ok.ru está accesible.")
            }
            if (e is java.net.ConnectException) {
                Log.e("OkruExtractor", "Connection refused during HTML fetch")
                throw Exception("Error de conexión con el servidor de Ok.ru: no se pudo establecer la conexión. El servidor podría estar temporalmente indisponible, bloqueando el acceso, o tu conexión podría estar restringida.")
            }
            Log.e("OkruExtractor", "HTML fetch error: ${e.javaClass.simpleName} - ${e.message}")
            throw Exception("Error al conectar con Ok.ru: ${e.message}")
        }
    }

    /**
     * Lanza una excepción descriptiva si el JSON contiene un campo "error" de ok.ru.
     */
    private fun checkJsonForErrors(json: JSONObject?) {
        val error = json?.optString("error") ?: return
        if (error.isBlank()) return
        throw when (error) {
            "copyrightsRestricted" -> Exception("El video de Ok.ru ha sido bloqueado por derechos de autor")
            "notFound"             -> Exception("El video de Ok.ru no fue encontrado o ha sido eliminado")
            "userNotFound"         -> Exception("El canal de Ok.ru no existe")
            else                   -> Exception("Error de Ok.ru: $error")
        }
    }

    /**
     * Descarga un manifiesto HLS maestro y extrae las pistas de calidad individuales,
     * añadiéndolas a [uniqueVideos] si no existen ya. Las URLs añadidas se registran
     * en [hlsQualityUrls] para que el resto del extractor sepa que son HLS.
     */
    private suspend fun parseHlsManifest(
        manifestUrl: String,
        uniqueVideos: MutableList<Pair<String, String>>,
        hlsQualityUrls: MutableSet<String>
    ) = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(45, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .addInterceptor(retryInterceptor)
                .addInterceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("User-Agent", userAgent)
                            .header("Accept", "*/*")
                            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                            .header("Connection", "keep-alive")
                            .header("Referer", "https://ok.ru/")
                            .header("Origin", "https://ok.ru")
                            .build()
                    )
                }
                .build()
            val request = okhttp3.Request.Builder()
                .url(manifestUrl)
                .build()

            val body = client.newCall(request).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            } ?: return@withContext

            val lines = body.lines()

            for (i in lines.indices) {
                val line = lines[i].trim()
                if (!line.startsWith("#EXT-X-STREAM-INF:")) continue

                // Determinar calidad desde RESOLUTION (más preciso) o BANDWIDTH
                val label = run {
                    val resPart = Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)
                    if (resPart != null) {
                        val h = resPart.groupValues[2].toIntOrNull() ?: 0
                        heightToLabel(h)
                    } else {
                        // Fallback: BANDWIDTH en bps → calidad aproximada
                        val bps = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                        bitrateToLabel(bps)
                    }
                }

                val trackPath = lines.getOrNull(i + 1)?.trim()
                if (label.isNotBlank() && !trackPath.isNullOrBlank() && !trackPath.startsWith("#")) {
                    val fullUrl = resolveTrackUrl(manifestUrl, trackPath)
                    if (uniqueVideos.none { it.first == label }) {
                        uniqueVideos.add(Pair(label, fullUrl))
                        hlsQualityUrls.add(fullUrl)
                        Log.d("OkruExtractor", "HLS track: $label -> ${fullUrl.take(50)}...")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("OkruExtractor", "Error parsing HLS manifest: ${e.message}")
            // No lanzar excepción, es solo un warning - continuar con las calidades MP4
        }
    }

    /**
     * Resuelve la ruta de una pista del manifiesto HLS contra la URL del manifiesto.
     *
     * Las pistas de ok.ru son rutas absolutas ("/expires/.../video/"); concatenarlas
     * con la base produce una doble barra ("https://host//expires/...") que el CDN de
     * Ok.ru rechaza con HTTP 400. Hay que reconstruirlas sobre el origen del manifiesto.
     */
    private fun resolveTrackUrl(manifestUrl: String, trackPath: String): String {
        if (trackPath.startsWith("http")) return trackPath
        if (trackPath.startsWith("/")) {
            val scheme = manifestUrl.substringBefore("://", "https")
            val host = manifestUrl.substringAfter("://").substringBefore("/")
            return "$scheme://$host$trackPath"
        }
        val pathPart = manifestUrl.substringBefore("?")
        val basePath = pathPart.substring(0, pathPart.lastIndexOf('/') + 1)
        return basePath + trackPath
    }

    /**
     * Extrae los subtítulos del JSONObject de metadatos.
     */
    private fun extractSubtitles(json: JSONObject): List<Video.Subtitle> {
        val result = mutableListOf<Video.Subtitle>()
        val tracks = json.optJSONArray("subtitleTracks") ?: return result
        for (i in 0 until tracks.length()) {
            val track = tracks.optJSONObject(i) ?: continue
            val rawUrl = track.optString("url")
            if (rawUrl.isBlank()) continue
            var url = rawUrl
            if (url.startsWith("//")) url = "https:$url"
            url = url.replace("\\u0026", "&").replace("&amp;", "&")

            val language = track.optString("language").ifBlank { "es" }
            val title = track.optString("title").ifBlank {
                track.optString("name").ifBlank { language }
            }
            val isDefault = track.optBoolean("isDefault", false)

            Log.d("OkruExtractor", "Subtitle: title=$title lang=$language default=$isDefault")
            result.add(
                Video.Subtitle(
                    label = title,
                    file = url,
                    default = isDefault,
                    initialDefault = isDefault
                )
            )
        }
        return result
    }

    // ────────────────────────────────────────────────────────────────────────────
    // Utilidades de calidad
    // ────────────────────────────────────────────────────────────────────────────

    /** Convierte etiquetas de calidad de ok.ru a etiquetas legibles. */
    private fun fixQuality(quality: String): String {
        val clean = quality.lowercase(java.util.Locale.ROOT).trim()
        val num = clean.toIntOrNull()
        if (num != null) {
            return when (num) {
                0, 100         -> "144p"
                1, 101         -> "240p"
                2, 102         -> "360p"
                3, 103         -> "480p"
                4, 104         -> "720p"
                5, 105         -> "1080p"
                6, 106         -> "1440p"
                7, 107         -> "4K"
                144            -> "144p"
                240            -> "240p"
                360            -> "360p"
                480            -> "480p"
                720            -> "720p"
                1080           -> "1080p"
                1440           -> "1440p"
                2160           -> "4K"
                in 100..143    -> "144p"
                in 145..239    -> "240p"
                in 241..359    -> "360p"
                in 361..479    -> "480p"
                in 481..719    -> "720p"
                in 721..1079   -> "1080p"
                in 1081..1439  -> "1440p"
                in 1440..9999  -> "4K"
                else           -> "${num}p"
            }
        }
        return when (clean) {
            "ultra", "ultrahd", "2160p", "2160", "4k" -> "4K"
            "quad",  "quadhd",  "1440p", "1440"        -> "1440p"
            "full",  "fullhd",  "1080p", "1080"        -> "1080p"
            "high",  "hd",      "720p",  "720"         -> "720p"
            "medium","sd",      "480p",  "480"         -> "480p"
            "low",              "360p",  "360"         -> "360p"
            "lowest",           "240p",  "240"         -> "240p"
            "mobile",           "144p",  "144"         -> "144p"
            else                                        -> quality
        }
    }

    /** Convierte altura de píxeles a etiqueta de calidad legible. */
    private fun heightToLabel(height: Int): String = when {
        height <= 0    -> ""
        height <= 180  -> "144p"
        height <= 270  -> "240p"
        height <= 400  -> "360p"
        height <= 540  -> "480p"
        height <= 810  -> "720p"
        height <= 1200 -> "1080p"
        height <= 1600 -> "1440p"
        else           -> "4K"
    }

    /** Convierte bitrate (bps) a etiqueta de calidad aproximada. */
    private fun bitrateToLabel(bps: Long): String = when {
        bps <= 0           -> ""
        bps <= 300_000     -> "144p"
        bps <= 600_000     -> "240p"
        bps <= 1_000_000   -> "360p"
        bps <= 2_000_000   -> "480p"
        bps <= 4_000_000   -> "720p"
        bps <= 8_000_000   -> "1080p"
        bps <= 15_000_000  -> "1440p"
        else               -> "4K"
    }

    /**
     * Selecciona la mejor calidad de video para el dispositivo actual.
     * 
     * Prioriza calidades que el dispositivo puede reproducir fluidamente,
     * evitando reproducción frame-por-frame en dispositivos limitados.
     */
    private fun selectBestQualityForDevice(
        qualities: List<Pair<String, String>>,
        deviceCaps: DeviceCapabilityDetector.DeviceCapabilities,
        hlsQualityUrls: Set<String>
    ): Pair<String, String> {
        Log.d("OkruExtractor", "Selecting best quality for device with max ${deviceCaps.maxRecommendedHeight}p")
        
        // Estrategia: Preferir MP4 progresivo en la mejor calidad soportada por el dispositivo
        // 1. Buscar MP4 directo en la resolución máxima recomendada
        // 2. Buscar MP4 directo en la resolución inmediatamente inferior
        // 3. Buscar HLS "Auto" adaptativo si está disponible
        // 4. Buscar cualquier calidad en el rango soportado
        
        val maxHeight = deviceCaps.maxRecommendedHeight
        
        // Orden de preferencia de calidades según máximo del dispositivo
        val preferredOrder = when {
            maxHeight >= 2160 -> listOf("4K", "1440p", "1080p", "Auto", "720p", "480p")
            maxHeight >= 1440 -> listOf("1440p", "1080p", "Auto", "720p", "480p", "360p")
            maxHeight >= 1080 -> listOf("1080p", "720p", "Auto", "480p", "360p")
            maxHeight >= 720  -> listOf("720p", "480p", "Auto", "360p", "240p")
            maxHeight >= 480  -> listOf("480p", "360p", "Auto", "240p")
            else              -> listOf("360p", "240p", "Auto", "144p")
        }
        
        Log.d("OkruExtractor", "Preferred quality order: $preferredOrder")
        
        // Intentar encontrar calidades en orden de preferencia, priorizando MP4 directo
        for (qualityLabel in preferredOrder) {
            // Primero buscar MP4 directo (no HLS)
            val mp4Quality = qualities.find { (label, url) ->
                label == qualityLabel && 
                !url.contains(".m3u8", ignoreCase = true) && 
                !hlsQualityUrls.contains(url)
            }
            if (mp4Quality != null) {
                Log.d("OkruExtractor", "Selected MP4 quality: ${mp4Quality.first}")
                return mp4Quality
            }
            
            // Si es "Auto" o no hay MP4, buscar HLS
            val hlsQuality = qualities.find { it.first == qualityLabel }
            if (hlsQuality != null) {
                Log.d("OkruExtractor", "Selected HLS quality: ${hlsQuality.first}")
                return hlsQuality
            }
        }
        
        // Fallback: primera calidad disponible
        Log.w("OkruExtractor", "No quality matched preferences, using first available")
        return qualities.first()
    }

    // ────────────────────────────────────────────────────────────────────────────
    // Retrofit service (solo para HTML scraping fallback)
    // ────────────────────────────────────────────────────────────────────────────

    private interface Service {
        companion object {
            fun build(baseUrl: String): Service {
                val client = OkHttpClient.Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .connectTimeout(45, TimeUnit.SECONDS)
                    .readTimeout(90, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .addInterceptor(retryInterceptor)
                    .addInterceptor { chain ->
                        chain.proceed(
                            chain.request().newBuilder()
                                .header(
                                    "User-Agent",
                                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                                )
                                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
                                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                                .header("Connection", "keep-alive")
                                .header("Upgrade-Insecure-Requests", "1")
                                .header("Cache-Control", "max-age=0")
                                .build()
                        )
                    }
                    .build()

                return Retrofit.Builder()
                    .baseUrl(baseUrl)
                    .addConverterFactory(JsoupConverterFactory.create())
                    .client(client)
                    .build()
                    .create(Service::class.java)
            }
        }

        @GET
        suspend fun get(@Url url: String): Document
    }
}