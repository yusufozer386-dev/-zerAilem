package com.zerailem.filmciabi

import android.util.Base64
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
        val items = doc.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val link = this.selectFirst("div.bolum-alt div.film-ismi a[href]")
            ?: this.selectFirst("div.img a[href]")
            ?: this.selectFirst("a[href]")
            ?: return null

        val href = fixUrlNull(link.attr("href")) ?: return null
        val img = this.selectFirst("div.img img") ?: this.selectFirst("img")

        val title = link.text().trim().ifEmpty { null }
            ?: img?.attr("alt")?.trim()?.ifEmpty { null }
            ?: return null

        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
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
        val doc = app.get("$mainUrl/?s=$encoded", referer = "$mainUrl/", headers = headers).document

        return doc.select("div.movie-box, div.film-box, div.movie-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/", headers = headers).document

        val title = doc.selectFirst("h1.title-border, h1, .film-ismi, .entry-title")
            ?.text()?.trim()?.ifEmpty { null } ?: name

        val plot = doc.selectFirst("div#film-aciklama, .ozet, .film-ozet, .description, .entry-content p")
            ?.text()?.trim()

        val img = doc.selectFirst("div.film-afis img, div.img img, .poster img, img.lazy, img")
        val posterRaw = img?.attr("data-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("data-lazy-src")?.trim()?.ifEmpty { null }
            ?: img?.attr("src")?.trim()?.ifEmpty { null }
        val poster = fixUrlNull(posterRaw)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private fun isValidStream(url: String): Boolean {
        val u = url.lowercase()
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            return false
        }
        if (
            u.contains("/embed/") ||
            u.contains("/player/") ||
            u.contains("embed.php") ||
            u.contains("player.php") ||
            u.contains(".html") ||
            u.contains(".php") ||
            u.contains(".js") ||
            u.contains(".css") ||
            u.contains(".jpg") ||
            u.contains(".jpeg") ||
            u.contains(".png") ||
            u.contains(".webp") ||
            u.contains(".gif") ||
            u.contains(".svg")
        ) {
            return false
        }

        return u.contains(".m3u8") ||
            u.contains(".mp4") ||
            u.contains(".mkv") ||
            u.contains(".webm") ||
            u.contains(".mpd")
    }

    private suspend fun sendStream(
        rawUrl: String,
        referer: String,
        title: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val clean = rawUrl
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
            .trim()
            .trimStart('"', '\'', '[', '(')
            .trimEnd(',', ';', '"', '\'', ']', ')')

        if (!isValidStream(clean)) {
            return false
        }

        val isHls = clean.contains(".m3u8", ignoreCase = true)
        callback(
            newExtractorLink(
                source = this.name,
                name = title,
                url = clean,
                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.headers = mapOf(
                    "Referer" to referer,
                    "Origin" to referer.substringBefore("/", referer),
                    "User-Agent" to headers["User-Agent"].orEmpty()
                )
                this.quality = Qualities.Unknown.value
            }
        )
        return true
    }

    private fun extractDecodedStrings(text: String): String {
        val out = StringBuilder()

        val b64Regex = Regex("[A-Za-z0-9+/=]{20,}")
        for (m in b64Regex.findAll(text)) {
            runCatching {
                val decoded = String(Base64.decode(m.value, Base64.DEFAULT), Charsets.UTF_8)
                if (decoded.contains("http") || decoded.contains(".m3u8") || decoded.contains(".mp4")) {
                    out.append('\n').append(decoded)
                }
            }
        }

        val urlQuoteRegex = Regex("[\"'](https?://[^\"'\\r\\n]+)[\"']")
        for (m in urlQuoteRegex.findAll(text)) {
            out.append('\n').append(m.groupValues[1].replace("\\/", "/"))
        }

        return out.toString()
    }

    private suspend fun resolveEmbed(
        embedUrl: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        seen: MutableSet<String>
    ): Boolean {
        if (!seen.add(embedUrl) || seen.size > 10) {
            return false
        }
        var ok = false

        val res = runCatching {
            app.get(
                embedUrl,
                referer = referer,
                headers = headers + mapOf("Referer" to referer)
            )
        }.getOrNull() ?: return false

        val body = res.text
        val unpacked = runCatching { getAndUnpack(body) }.getOrNull().orEmpty()
        val extra = extractDecodedStrings("$body\n$unpacked")
        val fullScan = "$body\n$unpacked\n$extra"

        val streamRegex = Regex(
            """https?://[^\s"'<>\\)\]]+\.(?:m3u8|mp4|mkv|webm|mpd)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (match in streamRegex.findAll(fullScan)) {
            if (sendStream(match.value, embedUrl, "${this.name} HD", callback)) {
                ok = true
            }
        }

        if (runCatching { loadExtractor(embedUrl, referer, subtitleCallback, callback) }.getOrDefault(false)) {
            ok = true
        }

        val children = linkedSetOf<String>()
        for (el in res.document.select("iframe[src], iframe[data-src], source[src], video[src]")) {
            val raw = listOf("data-src", "src")
                .mapNotNull { a -> el.attr(a).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { children.add(it) }
        }

        val subEmbedRegex = Regex(
            """https?://[^\s"'<>\\)\]]+(?:/embed/|/player/|/e/|/v/|player\.php|embed\.php)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (m in subEmbedRegex.findAll(fullScan)) {
            fixUrlNull(m.value.replace("\\/", "/"))?.let { children.add(it) }
        }

        val embedId = embedUrl.substringAfterLast("/").substringBefore("?").trim()
        if (embedId.isNotEmpty() && embedUrl.contains("hotstream", ignoreCase = true)) {
            val baseOrigin = embedUrl.substringBefore("/embed/")
            val endpoints = listOf(
                "$baseOrigin/ajax/embed",
                "$baseOrigin/api/source/$embedId",
                "$baseOrigin/player/index.php?data=$embedId"
            )
            for (endpoint in endpoints) {
                val postText = runCatching {
                    app.post(
                        endpoint,
                        data = mapOf("id" to embedId, "hash" to embedId, "r" to referer),
                        referer = embedUrl,
                        headers = headers + mapOf("X-Requested-With" to "XMLHttpRequest")
                    ).text
                }.getOrNull().orEmpty()

                for (m in streamRegex.findAll(postText)) {
                    if (sendStream(m.value, embedUrl, "${this.name} Sunucu", callback)) {
                        ok = true
                    }
                }
            }
        }

        for (child in children) {
            if (
                child.contains("facebook.com", ignoreCase = true) ||
                child.contains("twitter.com", ignoreCase = true) ||
                child.contains("youtube.com", ignoreCase = true) ||
                child.contains("google-analytics", ignoreCase = true)
            ) {
                continue
            }

            if (resolveEmbed(child, embedUrl, subtitleCallback, callback, seen)) {
                ok = true
            }
        }

        return ok
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val res = app.get(data, referer = "$mainUrl/", headers = headers)
        val seen = mutableSetOf<String>()
        var found = false

        val embeds = linkedSetOf<String>()

        for (frame in res.document.select("div.filmalani iframe, div.video-container iframe, iframe")) {
            val raw = listOf("data-src", "data-url", "data-embed", "src")
                .mapNotNull { a -> frame.attr(a).trim().ifEmpty { null } }
                .firstOrNull()
            fixUrlNull(raw)?.let { embeds.add(it) }
        }

        val frameRegex = Regex(
            """https?://[^\s"'<>\\)\]]+(?:hotstream|embed|player)[^\s"'<>\\)\]]*""",
            RegexOption.IGNORE_CASE
        )
        for (m in frameRegex.findAll(res.text)) {
            fixUrlNull(m.value.replace("\\/", "/"))?.let { embeds.add(it) }
        }

        for (embed in embeds) {
            if (
                embed.contains("facebook.com", ignoreCase = true) ||
                embed.contains("twitter.com", ignoreCase = true) ||
                embed.contains("youtube.com", ignoreCase = true)
            ) {
                continue
            }

            if (resolveEmbed(embed, data, subtitleCallback, callback, seen)) {
                found = true
            }
        }

        return found
    }
}
