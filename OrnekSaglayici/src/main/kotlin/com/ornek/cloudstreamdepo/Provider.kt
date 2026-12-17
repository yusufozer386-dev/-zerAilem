package com.ornek.cloudstreamdepo

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

/**
 * Tüm sağlayıcılar için ortak ağ başlıkları ve metin/URL temizleme yardımcıları
 */
abstract class OrtakSaglayiciBase : MainAPI() {
    protected val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Android 14; Mobile; rv:124.0) Gecko/124.0 Firefox/124.0"
    )

    protected fun cleanText(raw: String?): String? =
        raw?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }

    protected fun resolveUrl(raw: String?): String? =
        cleanText(raw)?.let { fixUrlNull(it) }
}

/**
 * Sağlayıcı: Açık Sinema Arşivi
 * Kaynak URL: https://acik-arsiv-ornek.example
 */
class AcikSinemaArsiviProvider : OrtakSaglayiciBase() {
    override var mainUrl = "https://acik-arsiv-ornek.example"
    override var name = "Açık Sinema Arşivi"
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
        val document = app.get("${request.data}$page", headers = defaultHeaders).document
        val items = document.select("div.movie-card, article.item").mapNotNull { el ->
            el.toSearchResult()
        }
        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val title = cleanText(this.selectFirst("h3.title, .entry-title")?.text()) ?: return null
        val href = resolveUrl(this.selectFirst("a")?.attr("href")) ?: return null
        val poster = resolveUrl(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/ara?q=$query", headers = defaultHeaders).document
        return document.select("div.movie-card, article.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, headers = defaultHeaders).document
        val title = cleanText(document.selectFirst("h1")?.text()) ?: "İsimsiz İçerik"
        val plot = cleanText(document.selectFirst("p.plot, .description, .ozet")?.text())
        val poster = resolveUrl(document.selectFirst("img.poster, .poster img")?.attr("src"))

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
        val document = app.get(data, headers = defaultHeaders).document
        val rawStream = document.selectFirst("video source, iframe")?.attr("src") ?: return false
        val streamUrl = resolveUrl(rawStream) ?: return false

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

/**
 * Sağlayıcı: Yusuf Tv
 * Kaynak URL: https://www.hdfilmcehennemi.nl
 */
class YusufTvProvider : OrtakSaglayiciBase() {
    override var mainUrl = "https://www.hdfilmcehennemi.nl"
    override var name = "Yusuf Tv"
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
        val document = app.get("${request.data}$page", headers = defaultHeaders).document
        val items = document.select("div.movie-card, article.item").mapNotNull { el ->
            el.toSearchResult()
        }
        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val title = cleanText(this.selectFirst("h3.title, .entry-title")?.text()) ?: return null
        val href = resolveUrl(this.selectFirst("a")?.attr("href")) ?: return null
        val poster = resolveUrl(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/ara?q=$query", headers = defaultHeaders).document
        return document.select("div.movie-card, article.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, headers = defaultHeaders).document
        val title = cleanText(document.selectFirst("h1")?.text()) ?: "İsimsiz İçerik"
        val plot = cleanText(document.selectFirst("p.plot, .description, .ozet")?.text())
        val poster = resolveUrl(document.selectFirst("img.poster, .poster img")?.attr("src"))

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
        val document = app.get(data, headers = defaultHeaders).document
        val rawStream = document.selectFirst("video source, iframe")?.attr("src") ?: return false
        val streamUrl = resolveUrl(rawStream) ?: return false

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
/**
 * Sağlayıcı: Yousufe
 * Kaynak URL: https://www.google.com/url?sa=t&source=web&rct=j&opi=89978449&url=https://www.youtube.com/&ved=2ahUKEwjuyMHspNmYAxV00AIHHcbJBmQQFnoECDIQAQ&sqi=2&usg=AOvVaw0usXxGa_x5y1xoI_LaL0-1
 */
class YousufeProvider : OrtakSaglayiciBase() {
    override var mainUrl = "https://www.google.com/url?sa=t&source=web&rct=j&opi=89978449&url=https://www.youtube.com/&ved=2ahUKEwjuyMHspNmYAxV00AIHHcbJBmQQFnoECDIQAQ&sqi=2&usg=AOvVaw0usXxGa_x5y1xoI_LaL0-1"
    override var name = "Yousufe"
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
        val document = app.get("${request.data}$page", headers = defaultHeaders).document
        val items = document.select("div.movie-card, article.item").mapNotNull { el ->
            el.toSearchResult()
        }
        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val title = cleanText(this.selectFirst("h3.title, .entry-title")?.text()) ?: return null
        val href = resolveUrl(this.selectFirst("a")?.attr("href")) ?: return null
        val poster = resolveUrl(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/ara?q=$query", headers = defaultHeaders).document
        return document.select("div.movie-card, article.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, headers = defaultHeaders).document
        val title = cleanText(document.selectFirst("h1")?.text()) ?: "İsimsiz İçerik"
        val plot = cleanText(document.selectFirst("p.plot, .description, .ozet")?.text())
        val poster = resolveUrl(document.selectFirst("img.poster, .poster img")?.attr("src"))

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
        val document = app.get(data, headers = defaultHeaders).document
        val rawStream = document.selectFirst("video source, iframe")?.attr("src") ?: return false
        val streamUrl = resolveUrl(rawStream) ?: return false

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
/**
 * Sağlayıcı: FilmciAbi
 * Kaynak URL: https://infilmizle.com
 */
class FilmciabiProvider : OrtakSaglayiciBase() {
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
        val document = app.get("${request.data}$page", headers = defaultHeaders).document
        val items = document.select("div.movie-card, article.item").mapNotNull { el ->
            el.toSearchResult()
        }
        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val title = cleanText(this.selectFirst("h3.title, .entry-title")?.text()) ?: return null
        val href = resolveUrl(this.selectFirst("a")?.attr("href")) ?: return null
        val poster = resolveUrl(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/ara?q=$query", headers = defaultHeaders).document
        return document.select("div.movie-card, article.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, headers = defaultHeaders).document
        val title = cleanText(document.selectFirst("h1")?.text()) ?: "İsimsiz İçerik"
        val plot = cleanText(document.selectFirst("p.plot, .description, .ozet")?.text())
        val poster = resolveUrl(document.selectFirst("img.poster, .poster img")?.attr("src"))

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
        val document = app.get(data, headers = defaultHeaders).document
        val rawStream = document.selectFirst("video source, iframe")?.attr("src") ?: return false
        val streamUrl = resolveUrl(rawStream) ?: return false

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
