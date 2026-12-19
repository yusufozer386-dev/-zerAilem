package com.zerailem.filmciabi

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class FilmciabiProvider : MainAPI() {
    override var mainUrl = "https://www.hdfilmcehennemi.ws"
    override var name = "FilmciAbi"
    override val hasMainPage = true
    override var lang = "tr"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Android 14; Mobile; rv:128.0) Gecko/128.0 Firefox/128.0",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Ana Sayfa",
        "$mainUrl/yeni-filmler/" to "Yeni Filmler",
        "$mainUrl/diziler/" to "Diziler"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val targetUrl = if (page <= 1) request.data else "${request.data.trimEnd('/')}/page/$page/"
        val doc = runCatching {
            app.get(targetUrl, headers = defaultHeaders, referer = "$mainUrl/").document
        }.getOrNull() ?: return newHomePageResponse(request.name, emptyList(), hasNext = false)

        val cards = doc.select("TODO_KART_SECICISI")
        val items = cards.mapNotNull { it.toSearchResponse() }

        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val linkEl = selectFirst("a[href]") ?: return null
        val href = fixUrl(linkEl.attr("href"))
        val imgEl = selectFirst("img")
        val title = (imgEl?.attr("alt")?.takeIf { it.isNotBlank() }
            ?: linkEl.attr("title").takeIf { it.isNotBlank() }
            ?: text()).trim()
        if (title.isBlank() || href.isBlank()) return null

        val posterUrl = resolvePosterUrl(imgEl)
        val isSeries = href.contains("/dizi", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.posterHeaders = defaultHeaders
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.posterHeaders = defaultHeaders
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = defaultHeaders, referer = "$mainUrl/").document
        val title = doc.selectFirst("TODO_BASLIK_SECICISI")?.text()?.trim()
            ?.ifBlank { null }
            ?: doc.title().substringBefore(" izle").trim()
        val posterUrl = resolvePosterUrl(doc.selectFirst("TODO_DETAY_AFIS_SECICISI"))
        val plot = doc.selectFirst("TODO_OZET_SECICISI")?.text()?.trim()

        val episodes = doc.select("TODO_BOLUM_SECICISI").mapNotNull { ep ->
            val epHref = ep.attr("href").takeIf { it.isNotBlank() }?.let { fixUrl(it) } ?: return@mapNotNull null
            newEpisode(epHref) {
                name = ep.text().trim().ifBlank { "Bölüm" }
            }
        }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = posterUrl
                this.posterHeaders = defaultHeaders
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = posterUrl
                this.posterHeaders = defaultHeaders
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
        val doc = runCatching {
            app.get(data, headers = defaultHeaders, referer = "$mainUrl/").document
        }.getOrNull() ?: return false

        var foundAny = false
        val embedUrls = mutableSetOf<String>()

        doc.select("iframe[src], iframe[data-src], [data-embed], [data-src]").forEach { el ->
            val raw = el.attr("data-src")
                .ifBlank { el.attr("data-embed") }
                .ifBlank { el.attr("src") }
                .trim()
            if (raw.isNotBlank() && !raw.startsWith("about:blank", ignoreCase = true)) {
                embedUrls += fixUrl(raw)
            }
        }

        embedUrls.forEach { embedUrl ->
            loadExtractor(embedUrl, data, subtitleCallback) { link ->
                foundAny = true
                callback(link)
            }
        }

        return foundAny
    }

    private fun resolvePosterUrl(imgEl: Element?): String? {
        if (imgEl == null) return null
        val candidates = listOf(
            imgEl.attr("data-src"),
            imgEl.attr("data-lazy-src"),
            imgEl.attr("data-original"),
            imgEl.attr("srcset").substringBefore(",").substringBefore(" "),
            imgEl.attr("src")
        )
        val chosen = candidates.firstOrNull {
            it.isNotBlank() && !it.startsWith("data:image") && !it.contains("blank.", ignoreCase = true)
        } ?: return null
        return fixUrl(chosen)
    }
}
