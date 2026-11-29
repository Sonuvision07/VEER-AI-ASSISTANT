plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A fixed signing key (kept in GitHub Actions secrets, never in the repository)
// lets a new APK install over the old one without erasing app data.
val veerKeystore = System.getenv("VEER_KEYSTORE_FILE")
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }

android {
    namespace = "com.veer.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.veer.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    if (veerKeystore != null) {
        signingConfigs {
            getByName("debug") {
                storeFile = veerKeystore
                storePassword = System.getenv("VEER_KEYSTORE_PASSWORD")
                keyAlias = "veer"
                keyPassword = System.getenv("VEER_KEYSTORE_PASSWORD")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    // On-device language model runtime; inference runs locally without API credentials.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
