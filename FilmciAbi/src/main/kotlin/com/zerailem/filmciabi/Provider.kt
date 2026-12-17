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

        val document = app.get(targetUrl, referer = "$mainUrl/").document
        val items = document.select("div.movie-box")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleLink = this.selectFirst("div.bolum-alt div.film-ismi a[href]")
            ?: this.selectFirst("div.img a[href]")
            ?: this.selectFirst("a[href]")
            ?: return null

        val href = fixUrlNull(titleLink.attr("href")) ?: return null
        val imgEl = this.selectFirst("div.img img") ?: this.selectFirst("img")

        val title = titleLink.text().trim().ifEmpty { null }
            ?: imgEl?.attr("alt")?.trim()?.ifEmpty { null }
            ?: return null

        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        val isSeries = href.contains("dizi", ignoreCase = true) ||
            href.contains("-sezon", ignoreCase = true) ||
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
        return document.select("div.movie-box")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, referer = "$mainUrl/").document

        val title = document.selectFirst("h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = document.selectFirst(".ozet, .film-ozet, .description, .entry-content p")
            ?.text()?.trim()

        val imgEl = document.selectFirst("div.img img, .poster img, img.lazy, img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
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
