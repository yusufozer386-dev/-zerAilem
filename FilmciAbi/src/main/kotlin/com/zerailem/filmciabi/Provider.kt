package com.zerailem.filmciabi

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLEncoder

class FilmciabiProvider : MainAPI() {
    override var mainUrl = "https://infilmizle.com"
    override var name = "FilmciAbi"
    override var lang = "tr"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Ana Sayfa",
        "$mainUrl/filmler/" to "Filmler",
        "$mainUrl/diziler/" to "Diziler"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val base = request.data.trimEnd('/')
        val targetUrl = if (page <= 1) {
            if (base == mainUrl) "$mainUrl/" else "$base/"
        } else {
            "$base/page/$page/"
        }

        val document = app.get(targetUrl, referer = "$mainUrl/", headers = defaultHeaders).document
        val items = document.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = this.selectFirst("div.bolum-alt div.film-ismi a[href]")
            ?: this.selectFirst("div.img a[href]")
            ?: this.selectFirst("a[href]")
            ?: return null

        val href = fixUrlNull(linkEl.attr("href")) ?: return null
        val imgEl = this.selectFirst("div.img img") ?: this.selectFirst("img")

        val title = linkEl.text().trim().ifEmpty { null }
            ?: imgEl?.attr("alt")?.trim()?.ifEmpty { null }
            ?: return null

        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        val isSeries = href.contains("dizi", ignoreCase = true) ||
            href.contains("-sezon", ignoreCase = true) ||
            href.contains("-bolum", ignoreCase = true) ||
            this.selectFirst(".bolum-ust") != null

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val document = app.get("$mainUrl/?s=$encoded", referer = "$mainUrl/", headers = defaultHeaders).document

        return document.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, referer = "$mainUrl/", headers = defaultHeaders).document

        val title = document.selectFirst("h1.title-border, h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = document.selectFirst("div#film-aciklama, .ozet, .film-ozet, .description, .entry-content p")
            ?.text()?.trim()

        val imgEl = document.selectFirst("div.film-afis img, div.img img, .poster img, img.lazy, img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private fun isPlayableMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (
            lower.contains("/embed/") ||
            lower.contains("/player/") ||
            lower.contains("embed.php") ||
            lower.contains("player.php") ||
            lower.contains(".js") ||
            lower.contains(".css") ||
            lower.contains(".png") ||
            lower.contains(".jpg") ||
            lower.contains(".jpeg") ||
            lower.contains(".webp") ||
            lower.contains(".gif")
        ) return false

        return lower.contains(".m3u8") ||
            lower.contains(".mp4") ||
            lower.contains(".mkv") ||
            lower.contains(".webm") ||
            lower.contains(".mpd")
    }

    private suspend fun emitStream(
        rawUrl: String,
        refererUrl: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val cleaned = rawUrl
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()
            .trimStart('"', '\'', '(', '[')
            .trimEnd(',', ';', '"', '\'', ')', ']')

        if (!cleaned.startsWith("http") || !isPlayableMediaUrl(cleaned)) return false

        val isM3u8 = cleaned.contains(".m3u8", ignoreCase = true)
        callback(
            newExtractorLink(
                source = this.name,
                name = label,
                url = cleaned,
                type = if (isM3u8) ExtractorLinkType.M3U8 else INFER_TYPE
            ) {
                this.referer = refererUrl
                this.headers = mapOf(
                    "Referer" to refererUrl,
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty()
                )
                this.quality = Qualities.Unknown.value
            }
        )
        return true
    }

    private fun decodeBase64Segments(text: String): String {
        val sb = StringBuilder()
        Regex("""[A-Za-z0-9+/=]{24,}""").findAll(text).forEach { match ->
            runCatching {
                val decoded = String(Base64.decode(match.value, Base64.DEFAULT), Charsets.UTF_8)
                if (decoded.contains("http") || decoded.contains(".m3u8") || decoded.contains(".mp4")) {
                    sb.append('\n').append(decoded)
                }
            }
        }
        return sb.toString()
    }

    private suspend fun inspectEmbed(
        embedUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        visited: MutableSet<String>
    ): Boolean {
        if (!visited.add(embedUrl) || visited.size > 10) return false
        var found = false

        val response = runCatching {
            app.get(
                embedUrl,
                referer = refererUrl,
                headers = defaultHeaders + mapOf("Referer" to refererUrl)
            )
        }.getOrNull() ?: return false

        val rawBody = response.text
        val unpacked = runCatching { getAndUnpack(rawBody) }.getOrNull().orEmpty()
        val decodedB64 = decodeBase64Segments(rawBody)
        val haystack = "$rawBody\n$unpacked\n$decodedB64"

        // 1. Doğrudan medya bağlantıları
        val mediaRegex = Regex(
            """https?://[^\s"'<>\\)\]]+\.(?:m3u8|mp4|mkv|webm|mpd)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (m in mediaRegex.findAll(haystack)) {
            if (emitStream(m.value, embedUrl, "${this.name} Kaynak", callback)) {
                found = true
            }
        }

        // 2. JSON/JS içinde file / src / url / hls / stream anahtarları
        val keyUrlRegex = Regex(
            """(?:file|src|url|hls|stream|source|playlist|master)\s*[:=]\s*["']([^"'\s<>\\]+)["']""",
            RegexOption.IGNORE_CASE
        )
        for (m in keyUrlRegex.findAll(haystack)) {
            val candidate = m.groupValues.getOrNull(1)?.replace("\\/", "/") ?: continue
            val resolved = fixUrlNull(candidate) ?: candidate
            if (emitStream(resolved, embedUrl, "${this.name} Akış", callback)) {
                found = true
            }
        }

        // 3. Yerleşik extractor
        if (runCatching { loadExtractor(embedUrl, refererUrl, subtitleCallback, callback) }.getOrDefault(false)) {
            found = true
        }

        // 4. Alt iframe veya embed/player uç noktaları
        val nextTargets = linkedSetOf<String>()
        response.document.select("iframe[src], iframe[data-src], source[src], video[src]").forEach { el ->
            val raw = listOf("data-src", "src")
                .mapNotNull { attr -> el.attr(attr).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { nextTargets.add(it) }
        }

        val subEmbedRegex = Regex(
            """https?://[^\s"'<>\\)\]]+(?:/embed/|/player/|/e/|/v/|/video/|player\.php|embed\.php|api/source|source\.php)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (m in subEmbedRegex.findAll(haystack)) {
            val fixed = fixUrlNull(m.value.replace("\\/", "/"))
            if (fixed != null) nextTargets.add(fixed)
        }

        for (next in nextTargets) {
            if (
                next.contains("facebook.com", ignoreCase = true) ||
                next.contains("twitter.com", ignoreCase = true) ||
                next.contains("youtube.com", ignoreCase = true) ||
                next.contains("google-analytics", ignoreCase = true) ||
                next.contains("googletagmanager", ignoreCase = true)
            ) continue

            if (inspectEmbed(next, embedUrl, subtitleCallback, callback, visited)) {
                found = true
            }
        }

        return found
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val response = app.get(data, referer = "$mainUrl/", headers = defaultHeaders)
        val document = response.document
        val htmlText = response.text
        val visited = mutableSetOf<String>()
        var found = false

        val embeds = linkedSetOf<String>()

        document.select("div.filmalani iframe, div.video-container iframe, iframe").forEach { frame ->
            val raw = listOf("data-src", "data-url", "data-embed", "src")
                .mapNotNull { attr -> frame.attr(attr).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { embeds.add(it) }
        }

        Regex("""https?://[^\s"'<>\\)\]]+(?:hotstream|embed|player)[^\s"'<>\\)\]]*""", RegexOption.IGNORE_CASE)
            .findAll(htmlText)
            .forEach { match ->
                fixUrlNull(match.value.replace("\\/", "/"))?.let { embeds.add(it) }
            }

        for (embedUrl in embeds) {
            if (
                embedUrl.contains("facebook.com", ignoreCase = true) ||
                embedUrl.contains("twitter.com", ignoreCase = true) ||
                embedUrl.contains("youtube.com", ignoreCase = true)
            ) continue

            if (inspectEmbed(embedUrl, data, subtitleCallback, callback, visited)) {
                found = true
            }
        }

        return found
    }
}
