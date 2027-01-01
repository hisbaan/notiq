plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.hisbaan.notiq"
    // Keep in sync with flake.nix (platformVersions, buildToolsVersion).
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.hisbaan.notiq"
        // 33: POST_NOTIFICATIONS is a runtime permission, ClipDescription.EXTRA_IS_SENSITIVE exists.
        minSdk = 33
        targetSdk = 37
        versionCode = providers.environmentVariable("NOTIQ_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("NOTIQ_VERSION").orNull ?: "0.1.0"
    }

    val releaseKey = providers.environmentVariable("NOTIQ_KEYSTORE").orNull
    if (releaseKey != null) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(releaseKey)
            storePassword = providers.environmentVariable("NOTIQ_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("NOTIQ_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("NOTIQ_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // IShellService, the interface to the Shizuku user service.
        aidl = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation("com.google.zxing:core:3.5.3")

    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
