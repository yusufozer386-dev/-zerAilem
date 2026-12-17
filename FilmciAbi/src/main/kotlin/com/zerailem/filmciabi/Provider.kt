package com.zerailem.filmciabi

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLEncoder

class FilmciabiProvider : MainAPI() {
    override var mainUrl = "https://www.hdfilmcehennemi.nl"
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
        val items = doc.select("div.movie-box, div.film-box, div.movie-card, div.poster-item, article")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val link = this.selectFirst("a[href]") ?: return null
        val href = fixUrlNull(link.attr("href")) ?: return null
        if (href == "$mainUrl/" || href == mainUrl) return null

        val img = this.selectFirst("img")
        val title = this.selectFirst(".film-ismi, .movie-title, .title, h2, h3")
            ?.text()?.trim()?.ifEmpty { null }
            ?: img?.attr("alt")?.trim()?.ifEmpty { null }
            ?: link.attr("title")?.trim()?.ifEmpty { null }
            ?: return null

        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        val isSeries = href.contains("/dizi", ignoreCase = true) ||
            href.contains("-sezon", ignoreCase = true) ||
            href.contains("-bolum", ignoreCase = true)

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

        return doc.select("div.movie-box, div.film-box, div.movie-card, div.poster-item, article")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/", headers = headers).document

        val title = doc.selectFirst("h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = doc.selectFirst("div#film-aciklama, .ozet, .film-ozet, .description, .entry-content p, p")
            ?.text()?.trim()

        val img = doc.selectFirst("div.film-afis img, .poster img, img.lazy, img")
        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private fun isDirectPlayable(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return lower.contains(".m3u8") ||
            lower.contains(".mp4") ||
            lower.contains(".mkv") ||
            lower.contains(".webm") ||
            lower.contains(".mpd")
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val res = app.get(data, referer = "$mainUrl/", headers = headers)
        val doc = res.document
        var found = false

        val candidates = linkedSetOf<String>()

        doc.select("iframe[src], iframe[data-src], iframe[data-url], source[src], video[src]").forEach { el ->
            val raw = listOf("data-src", "data-url", "src")
                .mapNotNull { attr -> el.attr(attr).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { candidates.add(it) }
        }

        Regex("""https?://[^\s"'<>\\)\]]+""", RegexOption.IGNORE_CASE)
            .findAll(res.text)
            .forEach { m ->
                val cleaned = m.value
                    .replace("\\/", "/")
                    .replace("&amp;", "&")
                    .trimEnd(',', ';', '"', '\'', ')', ']')
                if (isDirectPlayable(cleaned) || cleaned.contains("/embed/", ignoreCase = true) || cleaned.contains("/player/", ignoreCase = true)) {
                    fixUrlNull(cleaned)?.let { candidates.add(it) }
                }
            }

        for (target in candidates) {
            if (
                target.contains("facebook.com", ignoreCase = true) ||
                target.contains("twitter.com", ignoreCase = true) ||
                target.contains("youtube.com", ignoreCase = true)
            ) continue

            if (isDirectPlayable(target)) {
                callback(
                    newExtractorLink(
                        source = this.name,
                        name = "${this.name} Kaynak",
                        url = target,
                        type = if (target.contains(".m3u8", ignoreCase = true)) {
                            ExtractorLinkType.M3U8
                        } else {
                            INFER_TYPE
                        }
                    ) {
                        this.referer = data
                        this.headers = mapOf(
                            "Referer" to data,
                            "User-Agent" to headers["User-Agent"].orEmpty()
                        )
                        this.quality = Qualities.Unknown.value
                    }
                )
                found = true
            } else if (runCatching { loadExtractor(target, data, subtitleCallback, callback) }.getOrDefault(false)) {
                found = true
            }
        }

        return found
    }
}
