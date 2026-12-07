package com.example.network

import android.webkit.MimeTypeMap
import com.example.data.local.MediaCategory
import com.example.download.DownloadWorker
import com.example.download.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.Locale

data class DetectedMediaOption(
    val url: String,
    val finalUrl: String = url,
    val fileName: String,
    val mimeType: String,
    val formatLabel: String,
    val qualityLabel: String,
    val category: MediaCategory,
    val totalBytes: Long,
    val supportsRange: Boolean,
    val thumbnailUrl: String? = null,
    val sourceName: String = "Direct Server",
    val isDownloadable: Boolean = true,
    val restrictionReason: String? = null
)

sealed interface UrlInspectionResult {
    data class Ready(
        val primaryUrl: String,
        val sourceName: String,
        val pageTitle: String?,
        val options: List<DetectedMediaOption>
    ) : UrlInspectionResult

    data class WebPageOnly(
        val url: String,
        val sourceName: String,
        val message: String
    ) : UrlInspectionResult

    data class Restricted(
        val url: String,
        val sourceName: String,
        val reason: String
    ) : UrlInspectionResult

    data class Error(
        val url: String,
        val message: String
    ) : UrlInspectionResult
}

class UrlAnalyzer(private val client: OkHttpClient) {

    suspend fun inspect(rawInput: String): UrlInspectionResult = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(rawInput)
            ?: return@withContext UrlInspectionResult.Error(rawInput, "Please enter a valid http:// or https:// URL.")

        val httpUrl = normalized.toHttpUrlOrNull()
            ?: return@withContext UrlInspectionResult.Error(rawInput, "Malformed URL syntax.")

        val host = httpUrl.host.lowercase(Locale.US)
        val sourceName = identifySource(host)

        if (isRestrictedHost(host)) {
            return@withContext UrlInspectionResult.Restricted(
                url = normalized,
                sourceName = sourceName,
                reason = "$sourceName uses encrypted DRM streaming. Osama Downloader only downloads publicly accessible, creator-authorized, and unencrypted media. You can still open the link in the Smart Browser."
            )
        }

        try {
            val probe = probeHeaders(httpUrl, referer = normalized)
            val contentType = probe.mimeType.lowercase(Locale.US)

            if (probe.httpCode == 401 || probe.httpCode == 403) {
                return@withContext UrlInspectionResult.Restricted(
                    url = probe.finalUrl,
                    sourceName = sourceName,
                    reason = "This page returned HTTP ${probe.httpCode} for direct header inspection. Try opening it in the Smart Browser to load publicly accessible embedded media."
                )
            }
            if (probe.httpCode >= 400 && probe.httpCode != 405) {
                return@withContext UrlInspectionResult.Error(
                    url = probe.finalUrl,
                    message = "Server returned HTTP ${probe.httpCode}. You can open this URL in the Smart Browser as an alternative method."
                )
            }

            if (contentType.contains("text/html") || contentType.contains("application/xhtml")) {
                return@withContext inspectHtmlPage(probe.finalUrl.toHttpUrlOrNull() ?: httpUrl, sourceName)
            }

            val fileName = deriveFileName(probe.finalUrl, probe.contentDisposition, contentType)
            val format = inferFormatLabel(fileName, contentType)
            val category = categorize(format, contentType)
            val quality = inferQualityFromText(fileName, probe.finalUrl) ?: "Original"

            val option = DetectedMediaOption(
                url = normalized,
                finalUrl = probe.finalUrl,
                fileName = fileName,
                mimeType = contentType.ifBlank { mimeFromFormat(format) },
                formatLabel = format,
                qualityLabel = quality,
                category = category,
                totalBytes = probe.contentLength,
                supportsRange = probe.supportsRange,
                thumbnailUrl = if (category == MediaCategory.IMAGE) probe.finalUrl else null,
                sourceName = sourceName
            )

            UrlInspectionResult.Ready(
                primaryUrl = probe.finalUrl,
                sourceName = sourceName,
                pageTitle = fileName,
                options = listOf(option)
            )
        } catch (e: Exception) {
            UrlInspectionResult.Error(
                normalized,
                (e.message ?: "Failed to inspect URL.") + " Try opening the link in the Smart Browser."
            )
        }
    }

    suspend fun probeMediaOption(
        candidateUrl: String,
        hintTitle: String? = null,
        hintQuality: String? = null,
        thumbnailUrl: String? = null,
        sourceNameOverride: String? = null,
        refererUrl: String? = null
    ): DetectedMediaOption? = withContext(Dispatchers.IO) {
        val parsed = candidateUrl.toHttpUrlOrNull() ?: return@withContext null
        val host = parsed.host.lowercase(Locale.US)
        val source = sourceNameOverride ?: identifySource(host)
        if (isRestrictedHost(host)) return@withContext null

        return@withContext runCatching {
            val probe = probeHeaders(parsed, referer = refererUrl)
            if (probe.httpCode >= 400 && probe.httpCode != 405) return@withContext null
            val mime = probe.mimeType.lowercase(Locale.US)
            if (mime.contains("text/html")) return@withContext null

            val fileName = deriveFileName(probe.finalUrl, probe.contentDisposition, mime, hintTitle)
            val format = inferFormatLabel(fileName, mime)
            val category = categorize(format, mime)
            val quality = hintQuality?.takeIf { it.isNotBlank() }
                ?: inferQualityFromText(fileName, probe.finalUrl)
                ?: "Original"

            DetectedMediaOption(
                url = candidateUrl,
                finalUrl = probe.finalUrl,
                fileName = fileName,
                mimeType = mime.ifBlank { mimeFromFormat(format) },
                formatLabel = format,
                qualityLabel = quality,
                category = category,
                totalBytes = probe.contentLength,
                supportsRange = probe.supportsRange,
                thumbnailUrl = thumbnailUrl ?: if (category == MediaCategory.IMAGE) probe.finalUrl else null,
                sourceName = source
            )
        }.getOrNull()
    }

    private suspend fun inspectHtmlPage(baseUrl: HttpUrl, sourceName: String): UrlInspectionResult {
        val req = Request.Builder()
            .url(baseUrl)
            .get()
            .header("User-Agent", DownloadWorker.BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9,ar;q=0.8")
            .build()

        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                return UrlInspectionResult.Error(
                    baseUrl.toString(),
                    "Page returned HTTP ${resp.code}. Open it in the Smart Browser to load interactive content."
                )
            }
            val body = resp.body ?: return UrlInspectionResult.WebPageOnly(
                baseUrl.toString(),
                sourceName,
                "Empty webpage response."
            )
            // Cap read at 768 KB for memory efficiency
            val bytes = body.source().let { source ->
                source.request(768 * 1024L)
                source.buffer.clone().readByteArray()
            }
            bytes.toString(Charsets.UTF_8)
        }

        val pageTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim()

        val posterThumb = Regex(
            """<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.let { baseUrl.resolve(it)?.toString() }

        val candidates = linkedMapOf<String, String?>() // resolvedUrl -> optional quality hint

        // 1. <video> / <audio> / <source> tags
        val mediaTagRegex = Regex(
            """<(?:video|audio|source)[^>]+src=["']([^"']+)["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        mediaTagRegex.findAll(html).forEach { match ->
            val tag = match.value
            val src = match.groupValues[1]
            val resolved = baseUrl.resolve(src)?.toString() ?: return@forEach
            val labelHint = Regex("""(?:label|data-quality|size|res)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.getOrNull(1)
            if (!resolved.startsWith("blob:") && !resolved.startsWith("data:")) {
                candidates.putIfAbsent(resolved, labelHint)
            }
        }

        // 2. OpenGraph & Twitter player stream tags
        val ogMediaRegex = Regex(
            """<meta[^>]+(?:property|name)=["'](?:og:(?:video|audio)(?::url|:secure_url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        ogMediaRegex.findAll(html).forEach { match ->
            baseUrl.resolve(match.groupValues[1])?.toString()?.let { candidates.putIfAbsent(it, null) }
        }

        // 3. JSON-LD / inline JSON contentUrl or escaped media URLs
        val unescapedHtml = html.replace("\\/", "/").replace("\\u0026", "&")
        val contentUrlRegex = Regex(
            """"(?:contentUrl|videoUrl|audioUrl|media_url|mp4_url)"\s*:\s*"(https?://[^"]+)"""",
            RegexOption.IGNORE_CASE
        )
        contentUrlRegex.findAll(unescapedHtml).take(12).forEach { match ->
            candidates.putIfAbsent(match.groupValues[1], inferQualityFromText(match.groupValues[1], match.groupValues[1]))
        }

        // 4. Direct downloadable file links in HTML / scripts
        val directExtRegex = Regex(
            """https?://[^\s"'<>\\]+\.(?:mp4|m4v|webm|mov|mp3|m4a|aac|ogg|wav|pdf|zip|jpg|jpeg|png)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
        directExtRegex.findAll(unescapedHtml).take(16).forEach { match ->
            candidates.putIfAbsent(match.value, inferQualityFromText(match.value, match.value))
        }

        if (candidates.isEmpty()) {
            return UrlInspectionResult.WebPageOnly(
                url = baseUrl.toString(),
                sourceName = sourceName,
                message = "No static media links were exposed in the initial HTML. Open this page in the Smart Browser to detect dynamically loaded video and audio players."
            )
        }

        val resolvedOptions = coroutineScope {
            candidates.entries.take(10).map { (candidateUrl, hintQuality) ->
                async {
                    probeMediaOption(
                        candidateUrl = candidateUrl,
                        hintTitle = pageTitle,
                        hintQuality = hintQuality,
                        thumbnailUrl = posterThumb,
                        sourceNameOverride = sourceName,
                        refererUrl = baseUrl.toString()
                    )
                }
            }.awaitAll().filterNotNull()
        }

        if (resolvedOptions.isEmpty()) {
            return UrlInspectionResult.WebPageOnly(
                url = baseUrl.toString(),
                sourceName = sourceName,
                message = "The media player loads streams dynamically or requires browser session cookies. Open it in the Smart Browser to detect and download available media."
            )
        }

        return UrlInspectionResult.Ready(
            primaryUrl = baseUrl.toString(),
            sourceName = sourceName,
            pageTitle = pageTitle,
            options = resolvedOptions.distinctBy { it.finalUrl }
        )
    }

    private data class HeadProbe(
        val httpCode: Int,
        val finalUrl: String,
        val mimeType: String,
        val contentLength: Long,
        val contentDisposition: String?,
        val supportsRange: Boolean
    )

    private fun probeHeaders(url: HttpUrl, referer: String? = null): HeadProbe {
        val headReqBuilder = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", DownloadWorker.BROWSER_USER_AGENT)
            .header("Accept", "*/*")
        if (!referer.isNullOrBlank()) {
            headReqBuilder.header("Referer", referer)
        }

        client.newCall(headReqBuilder.build()).execute().use { resp ->
            if (resp.code != 405 && resp.code != 501 && resp.code != 403) {
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                return HeadProbe(
                    httpCode = resp.code,
                    finalUrl = resp.request.url.toString(),
                    mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty(),
                    contentLength = len,
                    contentDisposition = resp.header("Content-Disposition"),
                    supportsRange = acceptRanges
                )
            }
        }

        // Fallback to 1-byte Range GET when HEAD is unsupported or blocked
        val rangeReqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", DownloadWorker.BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-0")
        if (!referer.isNullOrBlank()) {
            rangeReqBuilder.header("Referer", referer)
        }

        client.newCall(rangeReqBuilder.build()).execute().use { resp ->
            val contentRange = resp.header("Content-Range")
            val totalFromRange = contentRange?.substringAfter('/')?.toLongOrNull() ?: -1L
            val len = if (totalFromRange > 0L) totalFromRange else (resp.header("Content-Length")?.toLongOrNull() ?: -1L)
            val supportsRange = resp.code == 206 || resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            return HeadProbe(
                httpCode = resp.code,
                finalUrl = resp.request.url.toString(),
                mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty(),
                contentLength = len,
                contentDisposition = resp.header("Content-Disposition"),
                supportsRange = supportsRange
            )
        }
    }

    companion object {
        fun normalizeUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else if (trimmed.contains('.') && !trimmed.contains(' ')) {
                "https://$trimmed"
            } else {
                return null
            }
            return candidate.toHttpUrlOrNull()?.toString()
        }

        fun extractFirstUrl(text: String): String? {
            val match = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(text)
            return match?.value
        }

        fun identifySource(host: String): String = when {
            host.contains("github.com") || host.contains("githubusercontent.com") -> "GitHub"
            host.contains("wikimedia.org") || host.contains("wikipedia.org") -> "Wikimedia Commons"
            host.contains("archive.org") -> "Internet Archive"
            host.contains("pixabay.com") -> "Pixabay"
            host.contains("pexels.com") -> "Pexels"
            host.contains("unsplash.com") -> "Unsplash"
            host.contains("dropbox.com") -> "Dropbox"
            host.contains("drive.google.com") -> "Google Drive"
            host.contains("x.com") || host.contains("twitter.com") || host.contains("twimg.com") -> "X / Twitter"
            host.contains("instagram.com") || host.contains("cdninstagram.com") -> "Instagram"
            host.contains("facebook.com") || host.contains("fbcdn.net") -> "Facebook"
            host.contains("tiktok.com") || host.contains("tiktokcdn.com") -> "TikTok"
            host.contains("reddit.com") || host.contains("redd.it") -> "Reddit"
            host.contains("vimeo.com") -> "Vimeo"
            host.contains("dailymotion.com") -> "Dailymotion"
            host.contains("soundcloud.com") -> "SoundCloud"
            host.contains("youtube.com") || host.contains("youtu.be") -> "YouTube"
            host.contains("netflix.com") -> "Netflix"
            host.contains("spotify.com") -> "Spotify"
            host.contains("primevideo.com") -> "Prime Video"
            host.contains("disneyplus.com") -> "Disney+"
            else -> host.removePrefix("www.")
        }

        fun isRestrictedHost(host: String): Boolean {
            val drmOnlyServices = listOf(
                "netflix.com", "spotify.com", "primevideo.com",
                "disneyplus.com", "hulu.com", "hbomax.com", "max.com"
            )
            return drmOnlyServices.any { host == it || host.endsWith(".$it") }
        }

        fun deriveFileName(
            url: String,
            contentDisposition: String?,
            mimeType: String,
            fallbackTitle: String? = null
        ): String {
            // 1. Try RFC 5987 filename*=
            if (!contentDisposition.isNullOrBlank()) {
                val utf8Match = Regex("""filename\*=(?:UTF-8''|utf-8'')([^;\r\n]+)""").find(contentDisposition)
                if (utf8Match != null) {
                    val decoded = runCatching { URLDecoder.decode(utf8Match.groupValues[1], "UTF-8") }.getOrNull()
                    if (!decoded.isNullOrBlank()) return StorageManager.sanitizeFileName(decoded)
                }
                val stdMatch = Regex("""filename=["']?([^"';\r\n]+)["']?""").find(contentDisposition)
                if (stdMatch != null && stdMatch.groupValues[1].isNotBlank()) {
                    return StorageManager.sanitizeFileName(stdMatch.groupValues[1])
                }
            }

            // 2. Try URL path segment
            val pathSegment = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotBlank() }
            if (!pathSegment.isNullOrBlank() && pathSegment.contains('.')) {
                val decoded = runCatching { URLDecoder.decode(pathSegment, "UTF-8") }.getOrDefault(pathSegment)
                return StorageManager.sanitizeFileName(decoded)
            }

            // 3. Fallback with MIME extension
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                ?: when {
                    mimeType.contains("mp4") -> "mp4"
                    mimeType.contains("webm") -> "webm"
                    mimeType.contains("mpeg") -> "mp3"
                    mimeType.contains("audio/mp4") -> "m4a"
                    mimeType.contains("jpeg") -> "jpg"
                    mimeType.contains("png") -> "png"
                    mimeType.contains("pdf") -> "pdf"
                    mimeType.contains("zip") -> "zip"
                    else -> "bin"
                }
            val base = fallbackTitle?.takeIf { it.isNotBlank() } ?: "media_${System.currentTimeMillis() / 1000}"
            val safeBase = StorageManager.sanitizeFileName(base).take(64)
            return if (safeBase.endsWith(".$ext", true)) safeBase else "$safeBase.$ext"
        }

        fun inferFormatLabel(fileName: String, mimeType: String): String {
            val ext = fileName.substringAfterLast('.', "").uppercase(Locale.US)
            return when (ext) {
                "MP4", "M4V" -> "MP4"
                "WEBM" -> "WEBM"
                "MP3" -> "MP3"
                "M4A", "AAC" -> "M4A"
                "JPG", "JPEG" -> "JPG"
                "PNG" -> "PNG"
                "PDF" -> "PDF"
                "ZIP" -> "ZIP"
                else -> when {
                    mimeType.contains("mp4") -> "MP4"
                    mimeType.contains("webm") -> "WEBM"
                    mimeType.contains("mpeg") -> "MP3"
                    mimeType.contains("audio/mp4") -> "M4A"
                    mimeType.contains("jpeg") -> "JPG"
                    mimeType.contains("png") -> "PNG"
                    mimeType.contains("pdf") -> "PDF"
                    mimeType.contains("zip") -> "ZIP"
                    ext.isNotBlank() && ext.length <= 5 -> ext
                    else -> "FILE"
                }
            }
        }

        fun categorize(format: String, mimeType: String): MediaCategory = when {
            format in listOf("MP4", "WEBM", "MKV", "MOV") || mimeType.startsWith("video/") -> MediaCategory.VIDEO
            format in listOf("MP3", "M4A", "WAV", "OGG", "FLAC") || mimeType.startsWith("audio/") -> MediaCategory.AUDIO
            format in listOf("JPG", "PNG", "WEBP", "GIF") || mimeType.startsWith("image/") -> MediaCategory.IMAGE
            format in listOf("PDF", "DOC", "DOCX", "TXT") || mimeType.contains("pdf") -> MediaCategory.DOCUMENT
            format in listOf("ZIP", "RAR", "7Z", "TAR", "GZ") || mimeType.contains("zip") -> MediaCategory.ARCHIVE
            else -> MediaCategory.OTHER
        }

        fun inferQualityFromText(fileName: String, url: String): String? {
            val combined = "$fileName $url".lowercase(Locale.US)
            return when {
                combined.contains("2160") || combined.contains("4k") -> "2160p"
                combined.contains("1080") -> "1080p"
                combined.contains("720") -> "720p"
                combined.contains("480") -> "480p"
                combined.contains("360") -> "360p"
                else -> null
            }
        }

        fun mimeFromFormat(format: String): String = when (format) {
            "MP4" -> "video/mp4"
            "WEBM" -> "video/webm"
            "MP3" -> "audio/mpeg"
            "M4A" -> "audio/mp4"
            "JPG" -> "image/jpeg"
            "PNG" -> "image/png"
            "PDF" -> "application/pdf"
            "ZIP" -> "application/zip"
            else -> "application/octet-stream"
        }
    }
}
