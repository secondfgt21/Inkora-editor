import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Memudahkan penambahan ABI (mis. -PabiFilters=arm64-v8a,armeabi-v7a) tanpa mengubah skrip build.
val configuredAbis: List<String> = (project.findProperty("abiFilters") as? String)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?.takeIf { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

val releaseKeystorePath: String? = System.getenv("INKORA_KEYSTORE_PATH")
val releaseKeystorePassword: String? = System.getenv("INKORA_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = System.getenv("INKORA_KEY_ALIAS")
val releaseKeyPassword: String? = System.getenv("INKORA_KEY_PASSWORD")

val hasReleaseKeystore: Boolean = !releaseKeystorePath.isNullOrBlank() &&
    File(releaseKeystorePath).isFile &&
    !releaseKeystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val configuredVersionCode: Int = (
    (project.findProperty("INKORA_VERSION_CODE") as? String)
        ?: System.getenv("INKORA_VERSION_CODE")
    )?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 1

val configuredVersionName: String = (
    (project.findProperty("INKORA_VERSION_NAME") as? String)
        ?: System.getenv("INKORA_VERSION_NAME")
    )?.trim()?.takeIf { it.isNotEmpty() } ?: "1.0.0"

android {
    namespace = "id.impura.inkora"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "id.impura.inkora"
        minSdk = 26
        targetSdk = 35
        versionCode = configuredVersionCode
        versionName = configuredVersionName

        ndk {
            abiFilters += configuredAbis
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Gunakan keystore dari GitHub Secrets jika tersedia; fallback ke debug keystore
            // agar CI Fase 1 tetap menghasilkan Release APK yang siap diinstal di HP.
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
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

    packaging {
        // Wajib false agar libinkora_core.so disimpan tidak terkompresi & sejajar batas 16 KB (Android 15+).
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.ui.tooling)
}
