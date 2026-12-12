plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.aerorush.fpv"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "ai.aerorush.fpv"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // phones are arm64; -Pabi=x86_64 builds for an emulator on a PC
        ndk { abiFilters += ((findProperty("abi") as String?) ?: "arm64-v8a") }
        externalNativeBuild {
            cmake {
                // -Psdr builds the real RTL8812BU SDR backend (wifi-sdr/devourer; needs mipsel binutils + xxd).
                if (findProperty("sdr") != null) {
                    arguments += "-DAERORUSH_SDR=ON"
                    targets += "aerorush"   // only our lib + its deps — not wifi-sdr/devourer's examples
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
