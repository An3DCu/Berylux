plugins {
    alias(libs.plugins.berylux.android.feature)
}

dependencies {
    // Android's permission prompt, and its check, for the local network on Android 17.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
