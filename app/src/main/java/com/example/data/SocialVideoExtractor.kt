package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.model.SourcePlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "SocialVideoExtractor"
private const val MAX_INLINE_VIDEO_BYTES = 18L * 1024L * 1024L // Stay comfortably below 20MB inline limit
private const val MAX_HTML_BYTES = 1_500_000
private const val MAX_KEYFRAMES = 6
private const val MAX_FRAME_DIM = 768

private val URL_REGEX = Regex("""https?://[^\s<>"'\]\)]+""", RegexOption.IGNORE_CASE)
private val META_PROPERTY_REGEX = Regex(
    """<meta\s+[^>]*?(?:property|name)=["']([^"']+)["'][^>]*?content=["']([^"']*)["'][^>]*?>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val META_CONTENT_FIRST_REGEX = Regex(
    """<meta\s+[^>]*?content=["']([^"']*)["'][^>]*?(?:property|name)=["']([^"']+)["'][^>]*?>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val JSON_LD_REGEX = Regex(
    """<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val TITLE_TAG_REGEX = Regex(
    """<title[^>]*>(.*?)</title>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

data class ExtractedMediaBundle(
    val sourcePlatform: SourcePlatform,
    val sourceUrl: String = "",
    val authorHandle: String = "",
    val thumbnailUrl: String = "",
    val previewBitmap: Bitmap? = null,
    val videoBytes: ByteArray? = null,
    val videoMimeType: String = "video/mp4",
    val keyframes: List<Bitmap> = emptyList(),
    val captionText: String = "",
    val structuredHints: String = "",
    val analysisMode: String = "",
    val warningMessage: String? = null,
)

class SocialVideoExtractor(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun extractFirstUrl(rawText: String): String? =
        URL_REGEX.find(rawText)?.value?.trimEnd('.', ',', ';', ')', '!')

    suspend fun prepareFromUrl(
        rawInput: String,
        extraCaption: String,
        onStatus: (String) -> Unit
    ): ExtractedMediaBundle = withContext(Dispatchers.IO) {
        val cleanUrl = extractFirstUrl(rawInput) ?: rawInput.trim()
        val platform = SourcePlatform.detectFromUrl(cleanUrl)
        var resolvedUrl = cleanUrl
        var title = ""
        var description = ""
        var author = ""
        var thumbnailUrl = ""
        var videoStreamUrl = ""
        var structuredHints = ""
        var warning: String? = null

        val looksLikeDirectVideo = cleanUrl.lowercase(Locale.ROOT).let {
            it.endsWith(".mp4") || it.endsWith(".webm") || it.endsWith(".mov") ||
                it.contains(".mp4?") || it.contains(".webm?")
        }

        var downloadedVideoBytes: ByteArray? = null
        var downloadedMime = "video/mp4"
        var keyframes: List<Bitmap> = emptyList()
        var previewBitmap: Bitmap? = null

        if (looksLikeDirectVideo) {
            onStatus("Descargando video directo…")
            val dl = downloadVideoIfSmallEnough(cleanUrl)
            if (dl != null) {
                downloadedVideoBytes = dl.first
                downloadedMime = dl.second
                previewBitmap = extractFirstFrameFromBytes(dl.first)
            } else {
                warning = "No se pudo descargar el archivo de video o supera los 18 MB."
            }
        } else {
            // 1. Official public TikTok oEmbed API gives reliable caption, author & thumbnail
            if (platform == SourcePlatform.TIKTOK) {
                onStatus("Consultando metadatos de TikTok…")
                fetchTikTokOEmbed(cleanUrl)?.let { oembed ->
                    title = oembed.optString("title")
                    author = oembed.optString("author_unique_id").ifBlank {
                        oembed.optString("author_name")
                    }.let { if (it.isNotBlank() && !it.startsWith("@")) "@$it" else it }
                    thumbnailUrl = oembed.optString("thumbnail_url")
                }
            }

            // 2. Fetch public HTML to inspect OpenGraph video/image/caption and JSON-LD
            onStatus("Buscando video y descripción en ${platform.label}…")
            val pageResult = fetchPageMetadata(cleanUrl)
            if (pageResult != null) {
                resolvedUrl = pageResult.finalUrl.ifBlank { cleanUrl }
                if (title.isBlank()) title = pageResult.title
                if (description.isBlank()) description = pageResult.description
                if (author.isBlank()) author = pageResult.author
                if (thumbnailUrl.isBlank()) thumbnailUrl = pageResult.thumbnailUrl
                videoStreamUrl = pageResult.videoUrl
                structuredHints = pageResult.structuredRecipeText
            }

            // 3. If a direct downloadable video stream URL was exposed, download it (<= 18 MB)
            if (videoStreamUrl.isNotBlank()) {
                onStatus("Descargando stream de video…")
                val dl = downloadVideoIfSmallEnough(videoStreamUrl)
                if (dl != null) {
                    downloadedVideoBytes = dl.first
                    downloadedMime = dl.second
                    previewBitmap = extractFirstFrameFromBytes(dl.first)
                } else {
                    // Try downloading stream to cache only for keyframe sampling if oversized
                    val sampled = downloadOversizedVideoForKeyframes(videoStreamUrl)
                    if (sampled.isNotEmpty()) {
                        keyframes = sampled
                        previewBitmap = sampled.first()
                        warning = "El video era muy pesado para enviarlo completo; se analizaron fotogramas clave."
                    }
                }
            }

            // 4. Download thumbnail preview bitmap if available
            if (previewBitmap == null && thumbnailUrl.isNotBlank()) {
                previewBitmap = downloadBitmap(thumbnailUrl)
            }
        }

        val combinedCaption = buildString {
            if (title.isNotBlank()) appendLine(title.trim())
            if (description.isNotBlank() && description.trim() != title.trim()) {
                appendLine(description.trim())
            }
            if (extraCaption.isNotBlank()) {
                appendLine(extraCaption.trim())
            }
        }.trim()

        val modeLabel = when {
            downloadedVideoBytes != null -> "Video y audio descargados"
            keyframes.isNotEmpty() -> "Fotogramas clave del video"
            combinedCaption.isNotBlank() && previewBitmap != null -> "Descripción y portada del enlace"
            combinedCaption.isNotBlank() -> "Descripción pública del enlace"
            previewBitmap != null -> "Portada pública del enlace"
            else -> ""
        }

        if (downloadedVideoBytes == null && keyframes.isEmpty() && combinedCaption.isBlank() && structuredHints.isBlank()) {
            warning = "${platform.label} restringió la descarga directa de este enlace (suele requerir sesión en su app). " +
                "Puedes pegar la descripción del video abajo o elegir el video descargado desde tu galería."
        } else if (downloadedVideoBytes == null && keyframes.isEmpty() && platform != SourcePlatform.MANUAL) {
            warning = "${platform.label} no expuso el archivo MP4 directo; se extraerá la receta usando los metadatos públicos y el texto disponible."
        }

        ExtractedMediaBundle(
            sourcePlatform = platform,
            sourceUrl = resolvedUrl,
            authorHandle = author.take(100),
            thumbnailUrl = thumbnailUrl.take(1500),
            previewBitmap = previewBitmap,
            videoBytes = downloadedVideoBytes,
            videoMimeType = downloadedMime,
            keyframes = keyframes,
            captionText = combinedCaption,
            structuredHints = structuredHints,
            analysisMode = modeLabel,
            warningMessage = warning,
        )
    }

    suspend fun prepareFromLocalVideo(
        uri: Uri,
        extraCaption: String,
        sourceUrlHint: String = "",
        onStatus: (String) -> Unit
    ): ExtractedMediaBundle = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri)?.lowercase(Locale.ROOT) ?: "video/mp4"
        val supportedMime = when {
            rawMime.contains("webm") -> "video/webm"
            rawMime.contains("quicktime") || rawMime.contains("mov") -> "video/quicktime"
            else -> "video/mp4"
        }

        val sizeBytes = try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (_: Exception) {
            -1L
        }

        var videoBytes: ByteArray? = null
        var keyframes: List<Bitmap> = emptyList()
        var preview: Bitmap? = null
        var warning: String? = null
        val analysisMode: String

        if (sizeBytes in 1..MAX_INLINE_VIDEO_BYTES) {
            onStatus("Leyendo video y pista de audio…")
            videoBytes = resolver.openInputStream(uri)?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_INLINE_VIDEO_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }

        if (videoBytes != null && videoBytes.isNotEmpty()) {
            preview = extractFirstFrameFromUri(uri)
            analysisMode = "Video y audio local"
        } else {
            onStatus("Extrayendo fotogramas clave del video…")
            keyframes = extractKeyframesFromUri(uri)
            preview = keyframes.firstOrNull()
            analysisMode = "Fotogramas clave del video"
            warning = "El video supera los 18 MB, así que se analizarán hasta $MAX_KEYFRAMES fotogramas clave. Añade la descripción si deseas más precisión en las cantidades."
        }

        val detectedPlatform = if (sourceUrlHint.isNotBlank()) {
            SourcePlatform.detectFromUrl(sourceUrlHint).takeUnless { it == SourcePlatform.MANUAL }
                ?: SourcePlatform.VIDEO_LOCAL
        } else {
            SourcePlatform.VIDEO_LOCAL
        }

        ExtractedMediaBundle(
            sourcePlatform = detectedPlatform,
            sourceUrl = sourceUrlHint.trim(),
            previewBitmap = preview,
            videoBytes = videoBytes,
            videoMimeType = supportedMime,
            keyframes = keyframes,
            captionText = extraCaption.trim(),
            analysisMode = analysisMode,
            warningMessage = warning,
        )
    }

    private fun fetchTikTokOEmbed(url: String): JSONObject? {
        return try {
            val encoded = URLEncoder.encode(url, "UTF-8")
            val req = Request.Builder()
                .url("https://www.tiktok.com/oembed?url=$encoded")
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else JSONObject(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TikTok oEmbed fetch failed", e)
            null
        }
    }

    private data class PageMetadata(
        val finalUrl: String = "",
        val title: String = "",
        val description: String = "",
        val author: String = "",
        val thumbnailUrl: String = "",
        val videoUrl: String = "",
        val structuredRecipeText: String = "",
    )

    private fun fetchPageMetadata(url: String): PageMetadata? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (contentType.startsWith("video/")) {
                    return PageMetadata(
                        finalUrl = resp.request.url.toString(),
                        videoUrl = resp.request.url.toString()
                    )
                }
                val stream = resp.body?.byteStream() ?: return null
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (total < MAX_HTML_BYTES) {
                    val read = stream.read(chunk)
                    if (read <= 0) break
                    val toWrite = minOf(read, MAX_HTML_BYTES - total)
                    buffer.write(chunk, 0, toWrite)
                    total += toWrite
                }
                val html = buffer.toString("UTF-8")
                val metaMap = mutableMapOf<String, String>()
                META_PROPERTY_REGEX.findAll(html).forEach { m ->
                    val key = m.groupValues[1].lowercase(Locale.ROOT).trim()
                    val value = decodeHtmlEntities(m.groupValues[2].trim())
                    if (key.isNotEmpty() && value.isNotEmpty() && key !in metaMap) {
                        metaMap[key] = value
                    }
                }
                META_CONTENT_FIRST_REGEX.findAll(html).forEach { m ->
                    val value = decodeHtmlEntities(m.groupValues[1].trim())
                    val key = m.groupValues[2].lowercase(Locale.ROOT).trim()
                    if (key.isNotEmpty() && value.isNotEmpty() && key !in metaMap) {
                        metaMap[key] = value
                    }
                }

                val htmlTitle = TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)
                    ?.let { decodeHtmlEntities(it.trim()) }
                    .orEmpty()

                val title = metaMap["og:title"]
                    ?: metaMap["twitter:title"]
                    ?: htmlTitle
                val description = metaMap["og:description"]
                    ?: metaMap["description"]
                    ?: metaMap["twitter:description"]
                    ?: ""
                val thumbnail = metaMap["og:image:secure_url"]
                    ?: metaMap["og:image"]
                    ?: metaMap["twitter:image"]
                    ?: ""
                val ogVideo = listOf(
                    metaMap["og:video:secure_url"],
                    metaMap["og:video:url"],
                    metaMap["og:video"],
                ).firstOrNull { !it.isNullOrBlank() && it.startsWith("http") }.orEmpty()

                val (jsonLdRecipe, jsonLdVideoUrl) = parseJsonLd(html)
                PageMetadata(
                    finalUrl = resp.request.url.toString(),
                    title = title,
                    description = description,
                    author = metaMap["author"].orEmpty(),
                    thumbnailUrl = thumbnail,
                    videoUrl = ogVideo.ifBlank { jsonLdVideoUrl },
                    structuredRecipeText = jsonLdRecipe,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Page metadata fetch failed for $url", e)
            null
        }
    }

    private fun parseJsonLd(html: String): Pair<String, String> {
        val hints = StringBuilder()
        var videoContentUrl = ""
        JSON_LD_REGEX.findAll(html).forEach { match ->
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isBlank()) return@forEach
            try {
                val objects = mutableListOf<JSONObject>()
                if (rawJson.startsWith("[")) {
                    val arr = JSONArray(rawJson)
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let(objects::add)
                    }
                } else {
                    objects.add(JSONObject(rawJson))
                }
                objects.forEach { obj ->
                    val type = obj.optString("@type")
                    if (type.contains("Recipe", ignoreCase = true)) {
                        obj.optString("name").takeIf { it.isNotBlank() }?.let {
                            hints.appendLine("Título JSON-LD: $it")
                        }
                        obj.optString("description").takeIf { it.isNotBlank() }?.let {
                            hints.appendLine("Descripción: $it")
                        }
                        obj.optJSONArray("recipeIngredient")?.let { ing ->
                            hints.appendLine("Ingredientes detectados:")
                            for (i in 0 until ing.length()) {
                                hints.appendLine("- ${ing.optString(i)}")
                            }
                        }
                        obj.optJSONArray("recipeInstructions")?.let { steps ->
                            hints.appendLine("Pasos detectados:")
                            for (i in 0 until steps.length()) {
                                val stepObj = steps.optJSONObject(i)
                                val text = stepObj?.optString("text") ?: steps.optString(i)
                                if (text.isNotBlank()) hints.appendLine("${i + 1}. $text")
                            }
                        }
                    }
                    if (videoContentUrl.isBlank()) {
                        val contentUrl = obj.optString("contentUrl")
                        if (contentUrl.startsWith("http") &&
                            (contentUrl.contains(".mp4", true) || contentUrl.contains("video", true))
                        ) {
                            videoContentUrl = contentUrl
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore malformed JSON-LD blocks
            }
        }
        return hints.toString().trim() to videoContentUrl
    }

    private fun downloadVideoIfSmallEnough(url: String): Pair<ByteArray, String>? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"
                )
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (!contentType.startsWith("video/") &&
                    !url.lowercase(Locale.ROOT).contains(".mp4") &&
                    !url.lowercase(Locale.ROOT).contains(".webm")
                ) {
                    return null
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > MAX_INLINE_VIDEO_BYTES) return null
                val stream = resp.body?.byteStream() ?: return null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_INLINE_VIDEO_BYTES) return null
                    out.write(buf, 0, read)
                }
                if (total < 1024) return null
                val mime = when {
                    contentType.contains("webm") -> "video/webm"
                    contentType.contains("quicktime") -> "video/quicktime"
                    else -> "video/mp4"
                }
                out.toByteArray() to mime
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Direct video download failed", e)
            null
        }
    }

    private fun downloadOversizedVideoForKeyframes(url: String): List<Bitmap> {
        val tempFile = File.createTempFile("sazon_preview_", ".mp4", context.cacheDir)
        return try {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (!contentType.startsWith("video/")) return emptyList()
                val maxSampleBytes = 40L * 1024L * 1024L
                resp.body?.byteStream()?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        while (total < maxSampleBytes) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            total += read
                        }
                    }
                }
            }
            extractKeyframesFromFile(tempFile)
        } catch (_: Exception) {
            emptyList()
        } finally {
            tempFile.delete()
        }
    }

    private fun downloadBitmap(url: String): Bitmap? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                downscaleBitmap(bmp, MAX_FRAME_DIM)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractFirstFrameFromBytes(bytes: ByteArray): Bitmap? {
        val tempFile = File.createTempFile("sazon_thumb_", ".mp4", context.cacheDir)
        return try {
            tempFile.writeBytes(bytes)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(tempFile.absolutePath)
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?.let { downscaleBitmap(it, MAX_FRAME_DIM) }
            } finally {
                retriever.release()
            }
        } catch (_: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    private fun extractFirstFrameFromUri(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?.let { downscaleBitmap(it, MAX_FRAME_DIM) }
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun extractKeyframesFromUri(uri: Uri): List<Bitmap> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            sampleFrames(retriever)
        } catch (e: Exception) {
            Log.w(TAG, "Keyframe extraction failed for URI", e)
            emptyList()
        } finally {
            retriever.release()
        }
    }

    private fun extractKeyframesFromFile(file: File): List<Bitmap> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            sampleFrames(retriever)
        } catch (e: Exception) {
            Log.w(TAG, "Keyframe extraction failed for file", e)
            emptyList()
        } finally {
            retriever.release()
        }
    }

    private fun sampleFrames(retriever: MediaMetadataRetriever): List<Bitmap> {
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 10_000L
        val safeDurationUs = (durationMs.coerceAtLeast(1_000L)) * 1000L
        val frames = mutableListOf<Bitmap>()
        for (i in 0 until MAX_KEYFRAMES) {
            val fraction = (i + 0.5) / MAX_KEYFRAMES.toDouble()
            val timeUs = (safeDurationUs * fraction).toLong()
            val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp != null) {
                frames.add(downscaleBitmap(bmp, MAX_FRAME_DIM))
            }
        }
        return frames
    }

    private fun downscaleBitmap(source: Bitmap, maxDim: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDim) return source
        val scale = maxDim.toFloat() / largest.toFloat()
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#x2019;", "’")
            .replace("&nbsp;", " ")
    }
}
