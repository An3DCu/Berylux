import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.anadcurukovic.berylux.buildlogic.WriteNoticesTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

/** Packs one file into the release APK with the notices of every library and font in it. */
class NoticesConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants(selector().withBuildType("release")) { variant ->
                val libraries = variant.runtimeConfiguration.incoming
                    .artifactView { componentFilter { it is ModuleComponentIdentifier } }
                    .artifacts
                // A library's POM names its license. Gradle doesn't download the POM by itself.
                val poms = configurations.detachedConfiguration().apply {
                    isTransitive = false
                    dependencies.addAllLater(
                        libraries.resolvedArtifacts.map { artifacts ->
                            artifacts.map { it.id.componentIdentifier as ModuleComponentIdentifier }
                                .distinct()
                                .map { target.dependencies.create("${it.group}:${it.module}:${it.version}@pom") }
                        },
                    )
                }
                val writeNotices = tasks.register<WriteNoticesTask>("writeReleaseNotices") {
                    libraryFiles.from(libraries.artifactFiles)
                    pomFiles.from(poms)
                    apacheLicense.set(rootProject.layout.projectDirectory.file("LICENSE"))
                    appNotice.set(rootProject.layout.projectDirectory.file("NOTICE"))
                    fontLicenses.from(rootProject.fileTree("licenses/fonts"))
                }
                variant.sources.assets?.addGeneratedSourceDirectory(writeNotices, WriteNoticesTask::outputDirectory)
            }
        }
    }
}
