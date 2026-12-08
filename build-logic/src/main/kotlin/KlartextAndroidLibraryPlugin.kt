import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * What every Android library module of Klartext shares: SDK levels, Java 17 bytecode,
 * consumer R8 rules and JUnit 5 for unit tests. Modules only add their namespace and extras.
 */
class KlartextAndroidLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        extensions.configure<LibraryExtension> {
            compileSdk {
                version = release(Klartext.COMPILE_SDK) { minorApiLevel = Klartext.COMPILE_SDK_MINOR }
            }
            defaultConfig {
                minSdk = Klartext.MIN_SDK
                consumerProguardFiles("consumer-rules.pro")
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            testOptions {
                unitTests.all { it.useJUnitPlatform() }
            }
        }
    }
}

/** SDK levels in one place; the app module reads them too. */
object Klartext {
    const val COMPILE_SDK = 37
    const val COMPILE_SDK_MINOR = 2
    const val TARGET_SDK = 37
    const val MIN_SDK = 26
}
