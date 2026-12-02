plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// GitHub Actions'ta her derlemenin numarası, yerelde 1
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
// İmza anahtarı (workflow, secret varsa bu yolu ayarlar)
val keystorePath: String? = System.getenv("BYCTECH_KEYSTORE")

android {
    namespace = "org.byctech.namaz"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.byctech.namaz"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "0.10.$runNumber"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("byctech") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("BYCTECH_KEYSTORE_PASSWORD")
                keyAlias = "byctech"
                keyPassword = System.getenv("BYCTECH_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null) {
                signingConfigs.getByName("byctech")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}
