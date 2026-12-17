const fs = require("fs");
const path = require("path");

const rawName = (process.env.SITE_ADI || "YeniSite").trim();
const siteUrl = (process.env.SITE_URL || "https://example.com").trim();
const kartSecici = (process.env.KART_SECICI || "div.movie-card, article.item").trim();
const baslikSecici = (process.env.BASLIK_SECICI || "h3.title, .entry-title").trim();
const videoSecici = (process.env.VIDEO_SECICI || "video source, iframe").trim();

const folderName = rawName
  .replace(/[^a-zA-Z0-9]/g, "") || "YeniSite";
const pkgSlug = folderName.toLowerCase();
const pkgName = `com.zerailem.${pkgSlug}`;
const moduleDir = path.join(".", folderName);

fs.mkdirSync(path.join(moduleDir, "src", "main", "kotlin", "com", "zerailem", pkgSlug), {
  recursive: true
});

const moduleGradlePath = path.join(moduleDir, "build.gradle.kts");
let nextVersion = 1;

if (fs.existsSync(moduleGradlePath)) {
  const existingGradle = fs.readFileSync(moduleGradlePath, "utf8");
  const versionMatch = existingGradle.match(/\bversion\s*=\s*(\d+)/);
  if (versionMatch) {
    nextVersion = parseInt(versionMatch[1], 10) + 1;
  }
}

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
      `    namespace = "${pkgName}"`,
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

const cloudstreamBlock = [
  "",
  `version = ${nextVersion}`,
  "",
  "cloudstream {",
  `    description = "${rawName} sağlayıcı eklentisi"`,
  "    status = 1 // 1: Ok",
  '    language = "tr"',
  '    tvTypes = listOf("Movie", "TvSeries")',
  "}",
  ""
].join("\n");

if (/version\s*=\s*\d+/.test(moduleGradleContent)) {
  moduleGradleContent = moduleGradleContent.replace(/version\s*=\s*\d+/, `version = ${nextVersion}`);
}

if (/cloudstream\s*\{[\s\S]*?\n\}/.test(moduleGradleContent)) {
  moduleGradleContent = moduleGradleContent.replace(
    /cloudstream\s*\{[\s\S]*?\n\}/,
    cloudstreamBlock.trim()
  );
} else {
  moduleGradleContent = moduleGradleContent.trimEnd() + "\n" + cloudstreamBlock;
}

fs.writeFileSync(moduleGradlePath, moduleGradleContent, "utf8");

const settingsPath = "settings.gradle.kts";
if (fs.existsSync(settingsPath)) {
  let settingsContent = fs.readFileSync(settingsPath, "utf8");
  const includeLine = `include(":${folderName}")`;
  if (!settingsContent.includes(includeLine)) {
    settingsContent = settingsContent.trimEnd() + `\n${includeLine}\n`;
    fs.writeFileSync(settingsPath, settingsContent, "utf8");
  }
}

const providerPath = path.join(
  moduleDir,
  "src",
  "main",
  "kotlin",
  "com",
  "zerailem",
  pkgSlug,
  "Provider.kt"
);

if (!fs.existsSync(providerPath)) {
  const providerCode = `package ${pkgName}

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

class ${folderName}Provider : MainAPI() {
    override var mainUrl = "${siteUrl.replace(/\/+$/, "")}"
    override var name = "${rawName}"
    override var lang = "tr"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val doc = app.get(mainUrl).document
        val items = doc.select("${kartSecici.replace(/"/g, '\\"')}").mapNotNull { el ->
            val link = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = fixUrlNull(link.attr("href")) ?: return@mapNotNull null
            val title = el.selectFirst("${baslikSecici.replace(/"/g, '\\"')}")?.text()?.trim()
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
        for (el in doc.select("${videoSecici.replace(/"/g, '\\"')}")) {
            val src = el.attr("src").ifBlank { el.attr("data-src") }
            val fixed = fixUrlNull(src) ?: continue
            loadExtractor(fixed, data, subtitleCallback, callback)
            found = true
        }
        return found
    }
}
`;
  fs.writeFileSync(providerPath, providerCode, "utf8");
}
