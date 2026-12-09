plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.rpa.panel"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.rpa.panel"
        minSdk = 26
        targetSdk = 34
        // every GitHub run gets a higher number, so a new build always installs over the old one
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toIntOrNull() ?: 1
        versionName = "1.1"
    }
    // One fixed key kept in the repo (personal sideload app), so updates install over the old APK.
    signingConfigs {
        create("rpa") {
            storeFile = file("rpa-sign.jks")
            storePassword = "rpapanel"
            keyAlias = "rpa"
            keyPassword = "rpapanel"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("rpa") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.core:core-ktx:1.13.1") }
