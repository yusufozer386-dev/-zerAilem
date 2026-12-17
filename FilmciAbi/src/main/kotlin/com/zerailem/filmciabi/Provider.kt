package com.zerailem.filmciabi

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class FilmciabiProvider : MainAPI() {
    override var mainUrl = "https://infilmizle.com"
    override var name = "FilmciAbi"
    override var lang = "tr"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "$mainUrl" to "Ana Sayfa",
        "$mainUrl/filmler" to "Filmler",
        "$mainUrl/diziler" to "Diziler"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val targetUrl = if (page <= 1) {
            request.data
        } else {
            val base = request.data.trimEnd('/')
            if (base == mainUrl) "$mainUrl/sayfa/$page" else "$base/sayfa/$page"
        }

        val document = app.get(targetUrl, referer = "$mainUrl/").document
        val cardElements = document.select(
            "div.movie-card, div.film-box, div.poster, article.item, article.post, .movies .item, .film-list .item"
        )

        val items = cardElements.mapNotNull { el ->
            el.toSearchResult()
        }.distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = this.selectFirst("a[href]") ?: return null
        val href = fixUrlNull(linkEl.attr("href")) ?: return null

        val title = this.selectFirst(
            "h2, h3, h4, .title, .film-title, .movie-title, .entry-title"
        )?.text()?.trim()?.ifEmpty { null }
            ?: linkEl.attr("title").trim().ifEmpty { null }
            ?: linkEl.text().trim().ifEmpty { null }
            ?: return null

        val imgEl = this.selectFirst("img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        val isSeries = href.contains("dizi", ignoreCase = true) ||
            this.text().contains("dizi", ignoreCase = true)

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
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val document = app.get("$mainUrl/?s=$encoded", referer = "$mainUrl/").document
        return document.select(
            "div.movie-card, div.film-box, div.poster, article.item, article.post, .movies .item, .film-list .item"
        ).mapNotNull { it.toSearchResult() }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, referer = "$mainUrl/").document

        val title = document.selectFirst(
            "h1, .film-title, .movie-title, .entry-title"
        )?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = document.selectFirst(
            ".plot, .description, .ozet, .film-ozet, .entry-content p"
        )?.text()?.trim()

        val imgEl = document.selectFirst("img.poster, .poster img, .film-afis img, img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data, referer = "$mainUrl/").document
        var found = false

        val iframes = document.select("iframe")
        for (frame in iframes) {
            val rawSrc = frame.attr("data-src").trim().ifEmpty { frame.attr("src").trim() }
            val fixedUrl = fixUrlNull(rawSrc) ?: continue
            if (fixedUrl.contains("youtube.com") || fixedUrl.contains("facebook.com")) continue

            loadExtractor(fixedUrl, data, subtitleCallback, callback)
            found = true
        }

        val sources = document.select("video source, source[src]")
        for (srcEl in sources) {
            val rawSrc = srcEl.attr("src").trim()
            val fixedUrl = fixUrlNull(rawSrc) ?: continue

            callback(
                newExtractorLink(
                    this.name,
                    "${this.name} Kaynak",
                    fixedUrl,
                    INFER_TYPE
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.Unknown.value
                }
            )
            found = true
        }

        return found
    }
}
