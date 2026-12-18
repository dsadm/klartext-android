plugins {
    id("klartext.android.library")
}

android {
    namespace = "de.dsadm.klartext.text"
}

dependencies {
    // DictationSettings, ProviderConfig, ChatClient and Mode appear in Klartext's interface.
    api(project(":data"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
