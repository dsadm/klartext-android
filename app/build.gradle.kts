import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "de.dsadm.klartext"
    // Same NDK as :llm; AGP needs it here to strip debug symbols from the native libraries.
    ndkVersion = "30.0.16248370"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "de.dsadm.klartext"
        minSdk = 26
        targetSdk = 37
        // CI passes the tag (v1.2.3 → -Pklartext.version=1.2.3); versionCode 1.2.3 → 10203.
        val version = providers.gradleProperty("klartext.version").getOrElse("0.1.0")
        val (major, minor, patch) = version.split(".").map(String::toInt)
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = version

        ndk {
            // Parakeet needs 64-bit; x86_64 only for the emulator.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // Release signing lives outside the repo: KLARTEXT_SIGNING points to a keystore.properties
    // (storeFile, storePassword, keyAlias, keyPassword). Without it, release builds stay unsigned.
    val signingProps = System.getenv("KLARTEXT_SIGNING")?.let(::file)?.takeIf { it.isFile }?.let { f ->
        Properties().apply { f.inputStream().use(::load) }
    }
    signingConfigs {
        if (signingProps != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    androidResources {
        localeFilters += listOf("de", "en")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    testOptions {
        unitTests.all { it.useJUnitPlatform() }
        // ViewModel tests run on the JVM; stray framework calls (e.g. Log) return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":ime"))
    implementation(project(":designsystem"))
    implementation(project(":stt"))
    implementation(project(":llm"))
    implementation(project(":text"))
    implementation(project(":meeting"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt 2.61 kennt Kotlin-2.5-Metadaten noch nicht; neuere Metadaten-Bibliothek nachreichen.
    ksp(libs.kotlin.metadata.jvm)

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.datastore.preferences)
    testRuntimeOnly(libs.junit.platform.launcher)
}
