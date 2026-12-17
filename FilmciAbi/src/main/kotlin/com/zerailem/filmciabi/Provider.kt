package com.zerailem.filmciabi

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

        val response = app.get(targetUrl, referer = "$mainUrl/")
        val document = response.document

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
        val document = app.get("$mainUrl/?s=$encoded", referer = "$mainUrl/").document

        return document.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, referer = "$mainUrl/").document

        val title = document.selectFirst("h1, .film-ismi, .movie-title, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = document.selectFirst(".ozet, .film-ozet, .description, .entry-content p, p")
            ?.text()?.trim()

        val imgEl = document.selectFirst("div.img img, .poster img, .film-afis img, img.lazy, img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        val episodes = document.select("a[href]").mapNotNull { a ->
            val epHref = fixUrlNull(a.attr("href")) ?: return@mapNotNull null
            val epText = a.text().trim()
            val isEpisodeLink = epHref != url && (
                epHref.contains("bolum", ignoreCase = true) ||
                    epHref.contains("sezon", ignoreCase = true) ||
                    epText.contains("bölüm", ignoreCase = true) ||
                    epText.contains("bolum", ignoreCase = true) ||
                    epText.contains("sezon", ignoreCase = true)
                )
            if (!isEpisodeLink) return@mapNotNull null

            val epNum = Regex("""(\d+)\.\s*Bölüm|Bölüm\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(epText)?.groupValues?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
            val seasonNum = Regex("""(\d+)\.\s*Sezon|Sezon\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(epText)?.groupValues?.firstOrNull { it.isNotEmpty() }?.toIntOrNull() ?: 1

            newEpisode(epHref) {
                this.name = epText.ifEmpty { "Bölüm" }
                this.season = seasonNum
                this.episode = epNum
            }
        }.distinctBy { it.data }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val response = app.get(data, referer = "$mainUrl/")
        val document = response.document
        val htmlText = response.text
        var found = false

        val candidateUrls = linkedSetOf<String>()

        // 1. iframe ve oynatıcı data-* öznitelikleri
        document.select("iframe, [data-src], [data-url], [data-embed], [data-player]").forEach { el ->
            val raw = listOf("data-src", "data-url", "data-embed", "data-player", "src")
                .mapNotNull { attr -> el.attr(attr).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { candidateUrls.add(it) }
        }

        // 2. Doğrudan video / source etiketleri
        document.select("video source, source[src], video[src]").forEach { el ->
            val raw = el.attr("src").trim().ifEmpty { el.attr("data-src").trim() }
            fixUrlNull(raw)?.let { fixed ->
                if (fixed.contains(".m3u8", ignoreCase = true) || fixed.contains(".mp4", ignoreCase = true)) {
                    callback(
                        newExtractorLink(
                            this.name,
                            "${this.name} Kaynak",
                            fixed,
                            INFER_TYPE
                        ) {
                            this.referer = data
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    found = true
                } else {
                    candidateUrls.add(fixed)
                }
            }
        }

        // 3. Ham HTML / script içindeki gömülü player ve stream adresleri
        Regex("""https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|embed|player|stream|vid|video)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
            .findAll(htmlText)
            .forEach { match ->
                val cleaned = match.value.replace("\\/", "/")
                fixUrlNull(cleaned)?.let { candidateUrls.add(it) }
            }

        for (url in candidateUrls) {
            if (url.contains("youtube.com", ignoreCase = true) ||
                url.contains("youtu.be", ignoreCase = true) ||
                url.contains("facebook.com", ignoreCase = true) ||
                url.contains("google-analytics", ignoreCase = true) ||
                url.contains("googletagmanager", ignoreCase = true) ||
                url.contains("doubleclick", ignoreCase = true)
            ) continue

            if (url.contains(".m3u8", ignoreCase = true) || url.contains(".mp4", ignoreCase = true)) {
                callback(
                    newExtractorLink(
                        this.name,
                        "${this.name} Stream",
                        url,
                        INFER_TYPE
                    ) {
                        this.referer = data
                        this.quality = Qualities.Unknown.value
                    }
                )
                found = true
            } else {
                val extracted = loadExtractor(url, data, subtitleCallback, callback)
                if (extracted) found = true
            }
        }

        return found
    }
}
