plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fpvdroid.app"   // fork UI code + manifest .MainActivity live here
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
                // -Psdr builds on fpvDROID's full engine: libfpvdroid.so (radio + GLES screen). Needs mipsel
                // binutils + xxd and c++_static (the fork's STL). Only the `fpvdroid` target + its deps build.
                if (findProperty("sdr") != null) {
                    arguments += "-DAERORUSH_SDR=ON"
                    arguments += "-DANDROID_STL=c++_static"
                    targets += "fpvdroid"
                } else {
                    targets += "aerorush"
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
