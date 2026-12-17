const fs = require("fs");
const path = require("path");

const rawName = (process.env.SITE_ADI || "").trim();
const cleanUrl = (process.env.SITE_URL || "").trim().replace(/\/+$/, "");
const cardSel = (process.env.KART_SECICI || "div.movie-card, article.item").trim();
const titleSel = (process.env.BASLIK_SECICI || "h3.title, .entry-title").trim();
const streamSel = (process.env.VIDEO_SECICI || "video source, iframe").trim();

const words = rawName.replace(/[^a-zA-Z0-9]+/g, " ").trim().split(/\s+/).filter(Boolean);
const pascalBase = words.map(w => w.charAt(0).toUpperCase() + w.slice(1).toLowerCase()).join("") || "YeniSite";
const moduleDir = pascalBase;
const className = pascalBase.endsWith("Provider") ? pascalBase : pascalBase + "Provider";
const pkgName = "com.zerailem." + pascalBase.toLowerCase();
const pkgPath = path.join(moduleDir, "src", "main", "kotlin", ...pkgName.split("."));

fs.mkdirSync(pkgPath, { recursive: true });

const refGradlePath = path.join("OrnekSaglayici", "build.gradle.kts");
let moduleGradleContent = fs.existsSync(refGradlePath)
  ? fs.readFileSync(refGradlePath, "utf8")
  : [
      "plugins {",
      '    id("com.android.library")',
      '    id("org.jetbrains.kotlin.android")',
      "}",
      "",
      "android {",
      '    namespace = "' + pkgName + '"',
      "    compileSdk = 34",
      "    defaultConfig {",
      "        minSdk = 21",
      "    }",
      "    compileOptions {",
      "        sourceCompatibility = JavaVersion.VERSION_17",
      "        targetCompatibility = JavaVersion.VERSION_17",
      "    }",
      "    kotlinOptions {",
      '        jvmTarget = "17"',
      "    }",
      "}",
      "",
      "dependencies {",
      '    implementation("com.lagradost:cloudstream3:pre-release")',
      "}",
      ""
    ].join("\n");

fs.writeFileSync(path.join(moduleDir, "build.gradle.kts"), moduleGradleContent, "utf8");

const pluginLines = [
  "package " + pkgName,
  "",
  "import android.content.Context",
  "import com.lagradost.cloudstream3.plugins.CloudstreamPlugin",
  "import com.lagradost.cloudstream3.plugins.Plugin",
  "",
  "@CloudstreamPlugin",
  "class " + pascalBase + "Plugin : Plugin() {",
  "    override fun load(context: Context) {",
  "        registerMainAPI(" + className + "())",
  "    }",
  "}",
  ""
];
fs.writeFileSync(path.join(pkgPath, "Plugin.kt"), pluginLines.join("\n"), "utf8");

const providerLines = [
  "package " + pkgName,
  "",
  "import com.lagradost.cloudstream3.*",
  "import com.lagradost.cloudstream3.utils.*",
  "import org.jsoup.nodes.Element",
  "",
  "class " + className + " : MainAPI() {",
  '    override var mainUrl = "' + cleanUrl + '"',
  '    override var name = "' + rawName + '"',
  '    override var lang = "tr"',
  "    override val hasMainPage = true",
  "    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)",
  "",
  "    override val mainPage = mainPageOf(",
  '        "$mainUrl/filmler?sayfa=" to "Filmler",',
  '        "$mainUrl/diziler?sayfa=" to "Diziler"',
  "    )",
  "",
  "    override suspend fun getMainPage(",
  "        page: Int,",
  "        request: MainPageRequest",
  "    ): HomePageResponse {",
  '        val document = app.get("${request.data}$page").document',
  '        val items = document.select("' + cardSel + '").mapNotNull { el ->',
  "            el.toSearchResult()",
  "        }",
  "        return newHomePageResponse(",
  "            list = listOf(HomePageList(request.name, items)),",
  "            hasNext = items.isNotEmpty()",
  "        )",
  "    }",
  "",
  "    private fun Element.toSearchResult(): SearchResponse? {",
  '        val title = this.selectFirst("' + titleSel + '")?.text()?.trim()',
  "        if (title.isNullOrEmpty()) return null",
  '        val hrefRaw = this.selectFirst("a")?.attr("href")?.trim()',
  "        if (hrefRaw.isNullOrEmpty()) return null",
  "        val href = fixUrl(hrefRaw)",
  '        val posterRaw = this.selectFirst("img")?.attr("src")?.trim()',
  "        val poster = if (!posterRaw.isNullOrEmpty()) fixUrl(posterRaw) else null",
  "",
  "        return newMovieSearchResponse(title, href, TvType.Movie) {",
  "            this.posterUrl = poster",
  "        }",
  "    }",
  "",
  "    override suspend fun search(query: String): List<SearchResponse> {",
  '        val document = app.get("$mainUrl/ara?q=$query").document',
  '        return document.select("' + cardSel + '").mapNotNull { it.toSearchResult() }',
  "    }",
  "",
  "    override suspend fun load(url: String): LoadResponse {",
  "        val document = app.get(url).document",
  '        val title = document.selectFirst("h1")?.text()?.trim()?.ifEmpty { null } ?: name',
  '        val plot = document.selectFirst("p.plot, .description, .ozet")?.text()?.trim()',
  '        val posterRaw = document.selectFirst("img.poster, .poster img, img")?.attr("src")?.trim()',
  "        val poster = if (!posterRaw.isNullOrEmpty()) fixUrl(posterRaw) else null",
  "",
  "        return newMovieLoadResponse(title, url, TvType.Movie, url) {",
  "            this.posterUrl = poster",
  "            this.plot = plot",
  "        }",
  "    }",
  "",
  "    override suspend fun loadLinks(",
  "        data: String,",
  "        isCasting: Boolean,",
  "        subtitleCallback: (SubtitleFile) -> Unit,",
  "        callback: (ExtractorLink) -> Unit",
  "    ): Boolean {",
  "        val document = app.get(data).document",
  '        val rawStream = document.selectFirst("' + streamSel + '")?.attr("src")?.trim()',
  "        if (rawStream.isNullOrEmpty()) return false",
  "        val streamUrl = fixUrl(rawStream)",
  "",
  "        callback(",
  "            newExtractorLink(",
  "                source = this.name,",
  "                name = this.name,",
  "                url = streamUrl",
  "            ) {",
  '                this.referer = "$mainUrl/"',
  "                this.quality = Qualities.Unknown.value",
  "            }",
  "        )",
  "        return true",
  "    }",
  "}",
  ""
];
fs.writeFileSync(path.join(pkgPath, "Provider.kt"), providerLines.join("\n"), "utf8");

const settingsPath = "settings.gradle.kts";
if (fs.existsSync(settingsPath)) {
  let settingsCode = fs.readFileSync(settingsPath, "utf8");
  const includeLine = 'include(":' + moduleDir + '")';
  if (!settingsCode.includes(includeLine)) {
    settingsCode = settingsCode.trimEnd() + "\n" + includeLine + "\n";
    fs.writeFileSync(settingsPath, settingsCode, "utf8");
  }
}
