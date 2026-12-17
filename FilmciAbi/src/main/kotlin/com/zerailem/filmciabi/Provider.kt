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

        val title = document.selectFirst("h1.title-border, h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = document.selectFirst("div#film-aciklama, .ozet, .film-ozet, .description, .entry-content p")
            ?.text()?.trim()

        val imgEl = document.selectFirst("div.film-afis img, div.img img, .poster img, img.lazy, img")
        val posterRaw = imgEl?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: imgEl?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private suspend fun extractFromUrl(
        targetUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        depth: Int = 0
    ): Boolean {
        if (depth > 2) return false
        var found = false

        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        )

        if (targetUrl.contains(".m3u8", ignoreCase = true) || targetUrl.contains(".mp4", ignoreCase = true)) {
            callback(
                newExtractorLink(
                    this.name,
                    "${this.name} Kaynak",
                    targetUrl,
                    INFER_TYPE
                ) {
                    this.referer = refererUrl
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        if (loadExtractor(targetUrl, refererUrl, subtitleCallback, callback)) {
            found = true
        }

        val res = runCatching { app.get(targetUrl, referer = refererUrl, headers = headers) }.getOrNull() ?: return found
        val body = res.text

        // Doğrudan .m3u8 veya .mp4 bağlantıları
        Regex("""https?://[^\s"'<>\\)]+\.(?:m3u8|mp4)[^\s"'<>\\)]*""", RegexOption.IGNORE_CASE)
            .findAll(body)
            .forEach { m ->
                val streamUrl = m.value.replace("\\/", "/").trimEnd(',', ';')
                callback(
                    newExtractorLink(
                        this.name,
                        "${this.name} Video",
                        streamUrl,
                        INFER_TYPE
                    ) {
                        this.referer = targetUrl
                        this.quality = Qualities.Unknown.value
                    }
                )
                found = true
            }

        // İç içe iframe veya player adresleri
        if (!found) {
            val nestedUrls = linkedSetOf<String>()
            res.document.select("iframe[src], iframe[data-src]").forEach { f ->
                val raw = f.attr("data-src").trim().ifEmpty { f.attr("src").trim() }
                fixUrlNull(raw)?.let { nestedUrls.add(it) }
            }
            Regex("""https?://[^\s"'<>\\)]+(?:embed|player|stream)[^\s"'<>\\)]*""", RegexOption.IGNORE_CASE)
                .findAll(body)
                .forEach { m ->
                    val u = m.value.replace("\\/", "/").trimEnd(',', ';')
                    fixUrlNull(u)?.let { nestedUrls.add(it) }
                }

            for (nextUrl in nestedUrls) {
                if (nextUrl.contains("facebook.com", ignoreCase = true) ||
                    nextUrl.contains("twitter.com", ignoreCase = true) ||
                    nextUrl.contains("youtube.com", ignoreCase = true)
                ) continue

                if (extractFromUrl(nextUrl, targetUrl, subtitleCallback, callback, depth + 1)) {
                    found = true
                }
            }
        }

        return found
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        )
        val response = app.get(data, referer = "$mainUrl/", headers = headers)
        val document = response.document
        var found = false

        // Oynatıcı kutusu (div.filmalani / div.video-container) ve sayfadaki iframe'ler
        val iframeUrls = linkedSetOf<String>()
        document.select("div.filmalani iframe, div.video-container iframe, iframe").forEach { frame ->
            val rawSrc = frame.attr("data-src").trim().ifEmpty { frame.attr("src").trim() }
            val fixedUrl = fixUrlNull(rawSrc) ?: return@forEach
            if (fixedUrl.contains("facebook.com", ignoreCase = true) ||
                fixedUrl.contains("twitter.com", ignoreCase = true) ||
                fixedUrl.contains("youtube.com", ignoreCase = true)
            ) return@forEach
            iframeUrls.add(fixedUrl)
        }

        for (embedUrl in iframeUrls) {
            if (extractFromUrl(embedUrl, data, subtitleCallback, callback, depth = 0)) {
                found = true
            }
        }

        // Eğer doğrudan akış bulunamadıysa, iframe embed URL'sini referer ile oynatıcıya ilet
        if (!found && iframeUrls.isNotEmpty()) {
            for (embedUrl in iframeUrls) {
                callback(
                    newExtractorLink(
                        this.name,
                        "${this.name} Player",
                        embedUrl,
                        INFER_TYPE
                    ) {
                        this.referer = data
                        this.quality = Qualities.Unknown.value
                    }
                )
                found = true
            }
        }

        return found
    }
}
