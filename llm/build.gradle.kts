import java.net.URI
import java.security.MessageDigest

plugins {
    id("klartext.android.library")
}

// llama.cpp is built from source. The release tarball is fetched once into third_party/ (gitignored),
// checked against a pinned SHA-256 and unpacked; CMake then compiles the parts Klartext needs.
val llamaTag = "b13071"
val llamaSha256 = "61df4327bb710e645a5586fe5e6723d8b9ad55caa3941ff387c98d567ad2228b"
val llamaDir = rootProject.file("third_party/llama.cpp")
val llamaSource = File(llamaDir, "llama.cpp-$llamaTag")
run {
    val marker = File(llamaSource, ".klartext-verified")
    if (!marker.isFile || marker.readText().trim() != llamaSha256) {
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").let { digest ->
            f.inputStream().buffered().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        llamaDir.mkdirs()
        val tarball = File(llamaDir, "llama.cpp-$llamaTag.tar.gz")
        if (!tarball.isFile || sha256(tarball) != llamaSha256) {
            logger.lifecycle("Lade llama.cpp $llamaTag …")
            val tmp = File(llamaDir, "download.tmp")
            val url = "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$llamaTag.tar.gz"
            URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            check(sha256(tmp) == llamaSha256) { "llama.cpp: Prüfsumme stimmt nicht, Download verworfen." }
            tarball.delete()
            tmp.renameTo(tarball)
        }
        llamaSource.deleteRecursively()
        // Only what the library build needs; models, docs, tools and tests stay packed.
        val wanted = listOf("CMakeLists.txt", "LICENSE", "cmake/", "ggml/", "src/", "include/", "vendor/", "licenses/")
        copy {
            from(tarTree(resources.gzip(tarball)))
            into(llamaDir)
            include { element ->
                val inside = element.relativePath.pathString.substringAfter('/', "")
                element.isDirectory || wanted.any { inside == it || inside.startsWith(it) }
            }
            includeEmptyDirs = false
        }
        marker.writeText(llamaSha256)
    }
}

android {
    namespace = "de.dsadm.klartext.llm"
    ndkVersion = "30.0.16248370"

    defaultConfig {
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DLLAMA_SOURCE_DIR=${llamaSource.absolutePath}",
                    "-DANDROID_STL=c++_shared",
                )
            }
        }
    }

    buildTypes {
        // Debug builds of the app use the debug variant of this library; llama.cpp is unusably slow
        // without optimisation, so both variants compile it as Release.
        debug {
            externalNativeBuild { cmake { arguments += "-DCMAKE_BUILD_TYPE=Release" } }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ai"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
