import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Backend URL for debug builds. Default: http://127.0.0.1:8001/, which reaches
// the FastAPI server on this PC through `adb reverse tcp:8001 tcp:8001`
// (USB cable or emulator; nothing is exposed on Wi-Fi).
// To use Wi-Fi instead, put this line in local.properties (not committed):
//   ytds.devBaseUrl=http://<your-PC-IP>:8001/
val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { stream -> localProperties.load(stream) }
}
val devBaseUrl: String = localProperties.getProperty("ytds.devBaseUrl") ?: "http://127.0.0.1:8001/"

android {
    namespace = "com.ytdsedutech.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ytdsedutech.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Release builds must talk to the backend over HTTPS. Replace with your real domain.
        buildConfigField("String", "BASE_URL", "\"https://api.example.com/\"")
        manifestPlaceholders["usesCleartextTraffic"] = "false"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
        debug {
            // Local FastAPI server on your PC; see devBaseUrl at the top of this file.
            buildConfigField("String", "BASE_URL", "\"$devBaseUrl\"")
            // Plain HTTP is allowed only in debug builds.
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Networking - FastAPI connection
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // ViewModel and Compose Integration
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}