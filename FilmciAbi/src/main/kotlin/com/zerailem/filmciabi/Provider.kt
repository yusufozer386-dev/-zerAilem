package com.example.hdfilmcehennemi

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class HDFilmCehennemiProvider : MainAPI() {
    override var mainUrl = "https://www.hdfilmcehennemi.ws" // HTML'deki güncel domain ile eşleyin
    override var name = "HDFilmCehennemi"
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
        val doc = app.get(targetUrl, headers = defaultHeaders, referer = "$mainUrl/").document

        // HTML'deki gerçek film/dizi kart seçicisini girin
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
                posterUrl?.let { addPoster(it, defaultHeaders) }
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                posterUrl?.let { addPoster(it, defaultHeaders) }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = defaultHeaders, referer = "$mainUrl/").document
        val title = doc.selectFirst("TODO_BASLIK_SECICISI")?.text()?.trim()
            ?: doc.title().substringBefore(" izle").trim()
        val posterUrl = resolvePosterUrl(doc.selectFirst("TODO_DETAY_AFIS_SECICISI"))
        val plot = doc.selectFirst("TODO_OZET_SECICISI")?.text()?.trim()

        // Dizi ise bölüm/sezon bağlantıları, film ise sayfanın kendisi
        val episodes = doc.select("TODO_BOLUM_SECICISI").mapNotNull { ep ->
            val epHref = ep.attr("href").takeIf { it.isNotBlank() }?.let { fixUrl(it) } ?: return@mapNotNull null
            newEpisode(epHref) {
                name = ep.text().trim().ifBlank { "Bölüm" }
            }
        }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                posterUrl?.let { addPoster(it, defaultHeaders) }
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                posterUrl?.let { addPoster(it, defaultHeaders) }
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
        val doc = app.get(data, headers = defaultHeaders, referer = "$mainUrl/").document
        var foundAny = false

        // 1) Doğrudan iframe / embed kaynakları
        val embedUrls = mutableSetOf<String>()
        doc.select("iframe[src], iframe[data-src], [data-embed], [data-src]").forEach { el ->
            val raw = el.attr("data-src").ifBlank {
                el.attr("data-embed").ifBlank { el.attr("src") }
            }
            if (raw.isNotBlank() && !raw.startsWith("about:blank")) {
                embedUrls += fixUrl(raw)
            }
        }

        // 2) Sayfa içi JSON / AJAX kaynak uçları varsa HTML'deki desene göre ekleyin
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
