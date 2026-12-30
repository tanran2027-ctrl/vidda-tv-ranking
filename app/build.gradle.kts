plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 固定签名：keystore 由 CI 从 GitHub Secrets 还原（TANRAN_KEYSTORE_B64），
// 本地构建时读 local.properties 或环境变量；两处都没有就走 debug 签名（仅自测用）。
val ksPath = System.getenv("TANRAN_KEYSTORE_PATH") ?: ""
val ksPass = System.getenv("TANRAN_KEYSTORE_PASS") ?: ""
val ksAlias = System.getenv("TANRAN_KEY_ALIAS") ?: "tanran"
val ksKeyPass = System.getenv("TANRAN_KEY_PASS") ?: ksPass
val hasFixedSigning = ksPath.isNotBlank() && File(ksPath).exists() && ksPass.isNotBlank()

android {
    namespace = "com.viddatv.ranking"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.viddatv.ranking"
        minSdk = 26
        targetSdk = 34
        versionCode = 13
        versionName = "1.4.8"
    }

    signingConfigs {
        if (hasFixedSigning) {
            create("fixed") {
                storeFile = File(ksPath)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        debug {
            // 有固定签名就用它，保证每次 CI 出的包签名一致、可以直接覆盖安装
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("fixed")
            isMinifyEnabled = false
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
