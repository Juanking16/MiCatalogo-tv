plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.juanking16.micatalogotv"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.juanking16.micatalogotv"
        // jlibtorrent Android requires API 26 or newer.
        minSdk = 26
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0-lab"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.frostwire:jlibtorrent-android:2.1.3.5@aar")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
