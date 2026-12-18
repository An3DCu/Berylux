import java.util.Properties

plugins {
    alias(libs.plugins.berylux.android.library)
    alias(libs.plugins.berylux.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// The API on this computer: from the emulator, 10.0.2.2 is the computer it runs on. A line
// `berylux.apiUrl=http://10.0.2.2:8081/` in local.properties moves debug builds to another port.
// Plain HTTP is allowed to 10.0.2.2 alone (the app's debug network security config).
val debugApiUrl: String = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText
    .map { text -> Properties().apply { load(text.reader()) }.getProperty("berylux.apiUrl").orEmpty() }
    .orNull
    ?.takeIf { it.isNotBlank() }
    ?: "http://10.0.2.2:8080/"

android {
    buildFeatures {
        buildConfig = true
    }
    buildTypes {
        debug { buildConfigField("String", "API_URL", "\"$debugApiUrl\"") }
        // No server until the API is hosted. The account card stays hidden in release builds.
        release { buildConfigField("String", "API_URL", "\"\"") }
    }
}

dependencies {
    api(projects.core.model)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.truth)
}
