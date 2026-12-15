plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Robolectric's own downloader gets HTTP 429 from the Maven mirror; Gradle fetches the framework jar instead
// and the tests run offline against it (functional UI/state-machine tests, no device needed).
val robolectricSdk: Configuration by configurations.creating

android {
    namespace = "com.fpvdroid.app"   // fork UI code + manifest .MainActivity live here
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "ai.aerorush.fpv"
        minSdk = 29
        targetSdk = 35
        versionCode = 13
        versionName = "0.1.8-peaking"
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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                // -Pshots=<dir>: MenuScreenshotTest renders the menu UI to PNGs there (UI preview).
                (findProperty("shots") as String?)?.let {
                    test.systemProperty("fpvdroid.shots", it)
                    test.outputs.upToDateWhen { false }
                }
                test.inputs.files(robolectricSdk)
                test.doFirst {
                    test.systemProperty("robolectric.offline", "true")
                    test.systemProperty("robolectric.dependency.dir", robolectricSdk.singleFile.parent)
                }
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    robolectricSdk("org.robolectric:android-all-instrumented:15-robolectric-13954326-i7") { isTransitive = false }
}
