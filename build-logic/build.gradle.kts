plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "klartext.android.library"
            implementationClass = "KlartextAndroidLibraryPlugin"
        }
    }
}
