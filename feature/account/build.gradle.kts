plugins {
    alias(libs.plugins.berylux.android.feature)
    alias(libs.plugins.roborazzi)
}

// "Two files, one detective" at 200% text, as screenshots: committed next to the tests, compared in CI.
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    implementation(projects.core.google)
    // Android's permission prompt, and its check, for the local network on Android 17.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // Compose testing brings Espresso 3.5, which crashes on Android 16 and newer.
    testImplementation(libs.androidx.test.espresso.core)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
