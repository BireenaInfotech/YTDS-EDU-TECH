plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val materialsApiUrl = providers.gradleProperty("materialsApiUrl").orNull.orEmpty().trimEnd('/')
require(materialsApiUrl.isEmpty() || Regex("""https://[a-zA-Z0-9.-]+(:[0-9]+)?""").matches(materialsApiUrl)) {
    "materialsApiUrl must be an HTTPS origin with an optional port."
}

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
        buildConfigField("String", "MATERIALS_API_URL", "\"$materialsApiUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            val debugUrl = materialsApiUrl.ifBlank { "http://127.0.0.1:8000" }
            buildConfigField("String", "MATERIALS_API_URL", "\"$debugUrl\"")
        }
        release {
            optimization {
                enable = false
            }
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
    implementation(libs.androidx.appcompat)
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
}
