import com.android.build.api.dsl.TestExtension
import com.anadcurukovic.berylux.buildlogic.BeryluxBuild
import com.anadcurukovic.berylux.buildlogic.configureDetekt
import com.anadcurukovic.berylux.buildlogic.configureKotlin
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/** A module that tests the whole app from outside, on a device. */
class AndroidTestConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.test")
        extensions.configure<TestExtension> {
            compileSdk = BeryluxBuild.COMPILE_SDK
            defaultConfig {
                // Recording a profile without root needs Android 13. The app's own lowest version is in BeryluxBuild.
                minSdk = PROFILE_MIN_SDK
                targetSdk = BeryluxBuild.TARGET_SDK
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = BeryluxBuild.JAVA_VERSION
                targetCompatibility = BeryluxBuild.JAVA_VERSION
            }
        }
        configureKotlin()
        configureDetekt()
    }

    private companion object {
        const val PROFILE_MIN_SDK = 33
    }
}
