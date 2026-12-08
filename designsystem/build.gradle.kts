plugins {
    id("klartext.android.library")
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "de.dsadm.klartext.designsystem"
    buildFeatures { compose = true }
}

dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.compose.material3)
    api(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
