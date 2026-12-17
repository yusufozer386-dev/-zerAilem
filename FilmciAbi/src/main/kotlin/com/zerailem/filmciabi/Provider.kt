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

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8"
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
        val url = if (page <= 1) {
            if (base == mainUrl) "$mainUrl/" else "$base/"
        } else {
            "$base/page/$page/"
        }

        val doc = app.get(url, referer = "$mainUrl/", headers = headers).document
        val items = doc.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val link = this.selectFirst("div.bolum-alt div.film-ismi a[href]")
            ?: this.selectFirst("div.img a[href]")
            ?: this.selectFirst("a[href]")
            ?: return null

        val href = fixUrlNull(link.attr("href")) ?: return null
        val img = this.selectFirst("div.img img") ?: this.selectFirst("img")

        val title = link.text().trim().ifEmpty { null }
            ?: img?.attr("alt")?.trim()?.ifEmpty { null }
            ?: return null

        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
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
        val doc = app.get("$mainUrl/?s=$encoded", referer = "$mainUrl/", headers = headers).document

        return doc.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/", headers = headers).document

        val title = doc.selectFirst("h1.title-border, h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = doc.selectFirst("div#film-aciklama, .ozet, .film-ozet, .description, .entry-content p")
            ?.text()?.trim()

        val img = doc.selectFirst("div.film-afis img, div.img img, .poster img, img.lazy, img")
        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private fun isDirectMedia(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false
        }
        if (
            lower.contains("/embed/") ||
            lower.contains("/player/") ||
            lower.contains("embed.php") ||
            lower.contains("player.php") ||
            lower.contains(".js") ||
            lower.contains(".css") ||
            lower.contains(".jpg") ||
            lower.contains(".jpeg") ||
            lower.contains(".png") ||
            lower.contains(".webp") ||
            lower.contains(".gif")
        ) {
            return false
        }
        return lower.contains(".m3u8") ||
            lower.contains(".mp4") ||
            lower.contains(".mkv") ||
            lower.contains(".webm") ||
            lower.contains(".mpd")
    }

    private fun decodeBase64Text(input: String): String {
        val sb = StringBuilder()
        val b64Regex = Regex("[A-Za-z0-9+/=]{24,}")
        for (m in b64Regex.findAll(input)) {
            runCatching {
                val decoded = String(Base64.decode(m.value, Base64.DEFAULT), Charsets.UTF_8)
                if (decoded.contains("http") || decoded.contains(".m3u8") || decoded.contains(".mp4")) {
                    sb.append('\n').append(decoded)
                }
            }
        }
        return sb.toString()
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pageRes = app.get(data, referer = "$mainUrl/", headers = headers)
        val pageDoc = pageRes.document
        var found = false

        val embeds = linkedSetOf<String>()
        for (frame in pageDoc.select("div.filmalani iframe, div.video-container iframe, iframe")) {
            val raw = listOf("data-src", "data-url", "data-embed", "src")
                .mapNotNull { attr -> frame.attr(attr).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { embeds.add(it) }
        }

        val frameRegex = Regex(
            """https?://[^\s"'<>\\)\]]+(?:hotstream|embed|player)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (m in frameRegex.findAll(pageRes.text)) {
            fixUrlNull(m.value.replace("\\/", "/"))?.let { embeds.add(it) }
        }

        val mediaRegex = Regex(
            """https?://[^\s"'<>\\)\]]+\.(?:m3u8|mp4|mkv|webm|mpd)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        val emitted = mutableSetOf<String>()

        for (embedUrl in embeds) {
            if (
                embedUrl.contains("facebook.com", ignoreCase = true) ||
                embedUrl.contains("twitter.com", ignoreCase = true) ||
                embedUrl.contains("youtube.com", ignoreCase = true)
            ) {
                continue
            }

            if (runCatching { loadExtractor(embedUrl, data, subtitleCallback, callback) }.getOrDefault(false)) {
                found = true
            }

            val embedBody = runCatching {
                app.get(embedUrl, referer = data, headers = headers).text
            }.getOrNull().orEmpty()

            if (embedBody.isBlank()) {
                continue
            }

            val unpacked = runCatching { getAndUnpack(embedBody) }.getOrNull().orEmpty()
            val decoded = decodeBase64Text("$embedBody\n$unpacked")
            val combined = "$embedBody\n$unpacked\n$decoded"

            for (match in mediaRegex.findAll(combined)) {
                val cleanUrl = match.value
                    .replace("\\/", "/")
                    .replace("&amp;", "&")
                    .trim()
                    .trimEnd(',', ';', '"', '\'', ')', ']')

                if (isDirectMedia(cleanUrl) && emitted.add(cleanUrl)) {
                    callback(
                        newExtractorLink(
                            source = this.name,
                            name = "${this.name} Kaynak",
                            url = cleanUrl,
                            type = if (cleanUrl.contains(".m3u8", ignoreCase = true)) {
                                ExtractorLinkType.M3U8
                            } else {
                                INFER_TYPE
                            }
                        ) {
                            this.referer = embedUrl
                            this.headers = mapOf(
                                "Referer" to embedUrl,
                                "User-Agent" to headers["User-Agent"].orEmpty()
                            )
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    found = true
                }
            }
        }

        return found
    }
}
