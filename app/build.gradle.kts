plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing key. CI decodes the RELEASE_KEYSTORE_BASE64 secret into a temporary
// file and passes these environment variables; the key itself is never committed.
// The same key signs the Svpn releases, so both apps share one signer identity.
val releaseStorePath = System.getenv("MOSI_KEYSTORE").orEmpty()
val releaseStorePassword: String? = System.getenv("MOSI_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("MOSI_KEY_ALIAS") ?: "svpn"
val releaseKeyPassword: String? = System.getenv("MOSI_KEY_PASSWORD") ?: releaseStorePassword
val hasReleaseKey = releaseStorePath.isNotEmpty()

android {
    namespace = "com.mosi.vpn"
    compileSdk = 34
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.mosi.vpn"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.3.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/cpp/Android.mk")
        }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("releaseKey") {
                storeFile = file(releaseStorePath)
                storeType = "PKCS12"
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("releaseKey")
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
}
