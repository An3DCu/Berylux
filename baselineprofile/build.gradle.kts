plugins {
    alias(libs.plugins.berylux.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.anadcurukovic.berylux.baselineprofile"
    targetProjectPath = ":app"
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
}
