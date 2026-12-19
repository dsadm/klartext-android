plugins {
    id("klartext.android.library")
}

android {
    namespace = "de.dsadm.klartext.meeting"
}

dependencies {
    // Meeting, MeetingTranscript, MeetingTranscription and Klartext appear in Meetings' interface.
    api(project(":stt"))
    api(project(":text"))
    // Mode, for the Wörtlich clean-up of each turn.
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
