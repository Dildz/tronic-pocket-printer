plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "home.pocketprinter"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "home.pocketprinter"
        minSdk = 33 // ponytail: Android 13+ only, avoids the old Bluetooth APIs and location permission
        targetSdk = 36
        testInstrumentationRunner = "home.pocketprinter.PinchCheck"
        versionCode = 10
        versionName = "4.0"
    }
    // ponytail: same key as the debug build, so either one can update the other
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // the real one, Android only has stubs in tests
}
