pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// sherpa-onnx is published as an AAR on GitHub Releases only. It is fetched once into a local
// Maven layout (gitignored) and checked against a pinned SHA-256 before Gradle may use it.
val sherpaVersion = "2.0.3"
val sherpaSha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
val localMaven = file("third_party/maven")
run {
    val dir = File(localMaven, "com/k2fsa/sherpa-onnx/$sherpaVersion")
    val aar = File(dir, "sherpa-onnx-$sherpaVersion.aar")
    fun sha256(f: File) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    if (!aar.isFile || sha256(aar) != sherpaSha256) {
        dir.mkdirs()
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
        logger.lifecycle("Lade sherpa-onnx $sherpaVersion …")
        val tmp = File(dir, "download.tmp")
        java.net.URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        check(sha256(tmp) == sherpaSha256) { "sherpa-onnx: Prüfsumme stimmt nicht, Download verworfen." }
        tmp.renameTo(aar)
    }
    File(dir, "sherpa-onnx-$sherpaVersion.pom").writeText(
        """<?xml version="1.0" encoding="UTF-8"?>
        |<project xmlns="http://maven.apache.org/POM/4.0.0">
        |  <modelVersion>4.0.0</modelVersion>
        |  <groupId>com.k2fsa</groupId>
        |  <artifactId>sherpa-onnx</artifactId>
        |  <version>$sherpaVersion</version>
        |  <packaging>aar</packaging>
        |</project>
        |""".trimMargin(),
    )
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri(localMaven)
            content { includeGroup("com.k2fsa") }
        }
    }
}

rootProject.name = "klartext"

include(":app", ":ime", ":core", ":stt", ":ai", ":designsystem", ":data", ":llm", ":text", ":meeting")
