plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.rose.os"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rose.os"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "10.0.0-genesis1"

        val otaCertPin = System.getenv("ROSE_EXPECTED_CERT_SHA256")?.trim().orEmpty()
        buildConfigField("String", "OTA_EXPECTED_CERT_SHA256", "\"$otaCertPin\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val stableKeystorePath = System.getenv("ROSE_KEYSTORE_PATH")?.trim().orEmpty()
    val stableKeystoreFile = if (stableKeystorePath.isNotBlank()) file(stableKeystorePath) else null
    val hasStableSigning = stableKeystoreFile != null && stableKeystoreFile.exists() &&
        !System.getenv("ROSE_KEYSTORE_PASSWORD").isNullOrBlank() &&
        !System.getenv("ROSE_KEY_ALIAS").isNullOrBlank() &&
        !System.getenv("ROSE_KEY_PASSWORD").isNullOrBlank()

    signingConfigs {
        if (hasStableSigning) {
            create("roseStable") {
                storeFile = stableKeystoreFile
                storePassword = System.getenv("ROSE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ROSE_KEY_ALIAS")
                keyPassword = System.getenv("ROSE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("roseStable")
            }
        }
        release {
            isMinifyEnabled = false
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("roseStable")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.biometric:biometric:1.1.0")

    val cameraxVersion = "1.4.0"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
