plugins {
    id("klartext.android.library")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "de.dsadm.klartext.data"
}

dependencies {
    api(project(":core"))
    api(project(":ai"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
}
