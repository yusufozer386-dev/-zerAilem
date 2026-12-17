package com.zerailem.filmciabi

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

class FilmciAbiProvider : MainAPI() {
    override var mainUrl = "https://infilmizle.com"
    override var name = "FilmciAbi"
    override var lang = "tr"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val doc = app.get(mainUrl).document
        val items = doc.select("div.movie-card, article.item").mapNotNull { el ->
            val link = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = fixUrlNull(link.attr("href")) ?: return@mapNotNull null
            val title = el.selectFirst("h3.title, .entry-title")?.text()?.trim()
                ?: link.text().trim()
            if (title.isEmpty()) return@mapNotNull null
            val poster = fixUrlNull(el.selectFirst("img")?.attr("src"))
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
            }
        }
        return newHomePageResponse(name, items)
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
        val title = doc.selectFirst("h1")?.text()?.trim() ?: name
        val poster = fixUrlNull(doc.selectFirst("img")?.attr("src"))
        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data).document
        var found = false
        for (el in doc.select("video source, iframe")) {
            val src = el.attr("src").ifBlank { el.attr("data-src") }
            val fixed = fixUrlNull(src) ?: continue
            loadExtractor(fixed, data, subtitleCallback, callback)
            found = true
        }
        return found
    }
}
