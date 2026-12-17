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
        "$mainUrl/filmler?sayfa=" to "Filmler",
        "$mainUrl/diziler?sayfa=" to "Diziler"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val document = app.get("${request.data}$page").document
        val items = document.select("div.movie-card, article.item").mapNotNull { el ->
            el.toSearchResult()
        }
        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val title = this.selectFirst("h3.title, .entry-title")?.text()?.trim()
        if (title.isNullOrEmpty()) return null
        val hrefRaw = this.selectFirst("a")?.attr("href")?.trim()
        if (hrefRaw.isNullOrEmpty()) return null
        val href = fixUrl(hrefRaw)
        val posterRaw = this.selectFirst("img")?.attr("src")?.trim()
        val poster = if (!posterRaw.isNullOrEmpty()) fixUrl(posterRaw) else null

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/ara?q=$query").document
        return document.select("div.movie-card, article.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url).document
        val title = document.selectFirst("h1")?.text()?.trim()?.ifEmpty { null } ?: name
        val plot = document.selectFirst("p.plot, .description, .ozet")?.text()?.trim()
        val posterRaw = document.selectFirst("img.poster, .poster img, img")?.attr("src")?.trim()
        val poster = if (!posterRaw.isNullOrEmpty()) fixUrl(posterRaw) else null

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
        val document = app.get(data).document
        val rawStream = document.selectFirst("video source, iframe")?.attr("src")?.trim()
        if (rawStream.isNullOrEmpty()) return false
        val streamUrl = fixUrl(rawStream)

        callback(
            newExtractorLink(
                source = this.name,
                name = this.name,
                url = streamUrl
            ) {
                this.referer = "$mainUrl/"
                this.quality = Qualities.Unknown.value
            }
        )
        return true
    }
}
