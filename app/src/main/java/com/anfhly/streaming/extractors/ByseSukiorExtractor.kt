package com.anfhly.streaming.extractors

import android.util.Base64
import android.util.Log
import com.anfhly.streaming.data.model.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ByseSukiorExtractor : Extractor() {

    override val name = "ByseSukior"
    override val mainUrl = "https://bysesukior.com"
    override val aliasUrls = listOf(
        "https://bysesukior.com",
        "https://bysejikuar.com",
        "https://bysezoxexe.com",
        "https://bysebuho.com",
        "https://bysekoze.com",
        "https://bysesayeveum.com",
        "https://byseqekaho.com",
        "https://bf0skv.org",
        "https://moflix-stream.link",
        "https://moflix-stream.xyz"
    )

    companion object {
        private const val TAG = "ByseSukiorExtractor"
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()

        private fun getVersionMapping(): Map<String, Pair<Int, Int>> {
            val map = HashMap<String, Pair<Int, Int>>()
            for (n in 1..20) {
                val o = n
                val a = 31 - n
                map[n.toString()] = Pair(o, a)
            }
            return map
        }

        private val versionMapping = getVersionMapping()

        private fun getKeyPartIndices(version: String?, count: Int): List<Int> {
            if (version.isNullOrEmpty() || count <= 0) return emptyList()
            val pair = versionMapping[version] ?: return emptyList()
            val result = ArrayList<Int>()
            if (pair.first >= 1 && pair.first <= count) result.add(pair.first)
            if (pair.second >= 1 && pair.second <= count) result.add(pair.second)
            return if (result.isEmpty()) (1..count).toList() else result.distinct().sorted()
        }

        private fun base64UrlDecode(input: String): ByteArray {
            val sanitized = input.replace('-', '+').replace('_', '/')
            val padding = when (sanitized.length % 4) {
                0 -> ""
                2 -> "=="
                3 -> "="
                else -> "=="
            }
            return Base64.decode(sanitized + padding, Base64.DEFAULT)
        }
    }

    override suspend fun extract(link: String): Video {
        return extract(link, null)
    }

    override suspend fun extract(link: String, server: Video.Server?): Video {
        val videoCode = extractVideoCode(link) ?: throw Exception("Could not extract video code")

        val client = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        // Details
        val detailsUrl = "https://bysesukior.com/api/videos/$videoCode/"
        val detailsRequest = Request.Builder()
            .url(detailsUrl)
            .get()
            .addHeader("Referer", "https://bysesukior.com/d/$videoCode")
            .addHeader("Origin", "https://bysesukior.com")
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .addHeader("Accept", "application/json")
            .addHeader("X-Requested-With", "XMLHttpRequest")
            .build()

        val detailsResponse = withContext(Dispatchers.IO) { client.newCall(detailsRequest).execute() }
        val detailsBody = detailsResponse.body?.string() ?: ""
        detailsResponse.close()
        val detailsJson = JSONObject(detailsBody)

        // Playback
        val playbackUrl = "https://bysesukior.com/api/videos/$videoCode/playback"
        val emptyBody = "{}".toRequestBody(MEDIA_TYPE_JSON)
        val playbackRequest = Request.Builder()
            .url(playbackUrl)
            .post(emptyBody)
            .addHeader("Referer", "https://bysesukior.com/d/$videoCode")
            .addHeader("Origin", "https://bysesukior.com")
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .addHeader("Accept", "application/json")
            .addHeader("Content-Type", "application/json")
            .addHeader("X-Requested-With", "XMLHttpRequest")
            .build()

        val playbackResponse = withContext(Dispatchers.IO) { client.newCall(playbackRequest).execute() }
        val playbackBody = playbackResponse.body?.string() ?: ""
        playbackResponse.close()
        val playbackJson = if (playbackBody.isNotEmpty()) JSONObject(playbackBody) else JSONObject()

        // Encrypted playback
        var encryptedPlayback: JSONObject? = null
        if (playbackJson.has("playback")) {
            val pb = playbackJson.getJSONObject("playback")
            if (pb.has("payload") && pb.has("iv")) encryptedPlayback = pb
        }
        if (encryptedPlayback == null && detailsJson.has("playback")) {
            val pb = detailsJson.getJSONObject("playback")
            if (pb.has("payload") && pb.has("iv")) encryptedPlayback = pb
        }
        if (encryptedPlayback == null) throw Exception("No encrypted playback")

        val decryptedStr = decryptPlayback(encryptedPlayback) ?: throw Exception("Decryption failed")
        val decryptedJson = JSONObject(decryptedStr)

        val videoUrls = ArrayList<Video.Quality>()
        if (decryptedJson.has("sources")) {
            val sources = decryptedJson.getJSONArray("sources")
            for (i in 0 until sources.length()) {
                val s = sources.getJSONObject(i)
                val urlStream = s.optString("url", "")
                if (urlStream.isEmpty()) continue
                val label = s.optString("label", "auto")
                val mimeType = s.optString("mime_type", "")
                videoUrls.add(
                    Video.Quality(
                        label = label,
                        url = urlStream,
                        selected = i == 0,
                        mimeType = if (mimeType.isNotEmpty()) mimeType else null
                    )
                )
            }
        }

        val subtitles = ArrayList<Video.Subtitle>()
        if (decryptedJson.has("tracks")) {
            val tracks = decryptedJson.getJSONArray("tracks")
            for (i in 0 until tracks.length()) {
                val t = tracks.getJSONObject(i)
                val urlTrack = t.optString("url", "")
                if (urlTrack.isEmpty()) continue
                subtitles.add(
                    Video.Subtitle(
                        label = t.optString("language", "Unknown"),
                        file = urlTrack,
                        default = t.optBoolean("default", false),
                        initialDefault = t.optBoolean("default", false)
                    )
                )
            }
        }

        val sourceUrl = if (videoUrls.isNotEmpty()) videoUrls[0].url else ""

        return Video(
            source = sourceUrl,
            subtitles = subtitles,
            headers = mapOf(
                "Referer" to "https://bysesukior.com/",
                "Origin" to "https://bysesukior.com",
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            ),
            qualities = videoUrls
        )
    }

    private fun decryptPlayback(encrypted: JSONObject): String? {
        return try {
            val ivStr = encrypted.getString("iv")
            val payloadStr = encrypted.getString("payload")
            val keyPartsArray = encrypted.getJSONArray("key_parts")
            val version = encrypted.optString("version", "")

            val keyPartsList = ArrayList<String>()
            for (i in 0 until keyPartsArray.length()) {
                keyPartsList.add(keyPartsArray.getString(i))
            }

            val selected = if (version.isNotEmpty()) {
                val idxs = getKeyPartIndices(version, keyPartsList.size)
                idxs.mapNotNull { k ->
                    val r = k - 1
                    if (r >= 0 && r < keyPartsList.size) keyPartsList[r] else null
                }
            } else keyPartsList

            val finalParts = if (selected.isEmpty()) keyPartsList else selected

            var total = 0
            val listBytes = ArrayList<ByteArray>()
            for (p in finalParts) {
                val d = base64UrlDecode(p)
                if (d.isNotEmpty()) {
                    listBytes.add(d)
                    total += d.size
                }
            }

            val rawKey = ByteArray(total)
            var off = 0
            for (b in listBytes) {
                System.arraycopy(b, 0, rawKey, off, b.size)
                off += b.size
            }

            val ivBytes = base64UrlDecode(ivStr)
            val payloadBytes = base64UrlDecode(payloadStr)

            val secretKey = SecretKeySpec(rawKey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, ivBytes))
            String(cipher.doFinal(payloadBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decrypt error: ${e.message}", e)
            null
        }
    }

    private fun extractVideoCode(url: String): String? {
        return try {
            val clean = url.split('#')[0].split('?')[0]
            when {
                clean.contains("/d/") -> clean.substringAfter("/d/").substringBefore('/').ifEmpty { null }
                clean.contains("/download/") -> clean.substringAfter("/download/").substringBefore('/').ifEmpty { null }
                clean.contains("/dwn/") -> clean.substringAfter("/dwn/").substringBefore('/').ifEmpty { null }
                clean.contains("/e/") -> clean.substringAfter("/e/").substringBefore('/').ifEmpty { null }
                else -> {
                    val p = URL(clean).path
                    p.split('/').lastOrNull { it.isNotEmpty() && it.length >= 6 }
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}
