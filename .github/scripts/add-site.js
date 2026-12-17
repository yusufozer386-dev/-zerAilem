const fs = require("fs");
const path = require("path");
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

const cloudstreamBlock = [
  "",
  "version = " + nextVersion,
  "",
  "cloudstream {",
  '    description = "' + rawName + ' sağlayıcı eklentisi"',
  "    status = 1 // 1: Ok",
  '    language = "tr"',
  '    tvTypes = listOf("Movie", "TvSeries")',
  "}",
  ""
].join("\n");

if (/version\s*=\s*\d+/.test(moduleGradleContent)) {
  moduleGradleContent = moduleGradleContent.replace(/version\s*=\s*\d+/, "version = " + nextVersion);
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
