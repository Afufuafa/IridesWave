plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.irideswave.plugin.wavetable"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.build.tools.get()
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_shared")
                cppFlags("-std=c++17", "-O3", "-DIRIDES_USE_SYSTEM_AAP_HEADERS=1")
            }
        }
    }

    buildFeatures {
        prefab = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // Let :app supply the single NDK 29 libc++_shared.so from dev.atsushieno:libcxx-provider
            excludes += "**/libc++_shared.so"
        }
    }
}

dependencies {
    implementation(libs.aap.core)
    implementation(libs.libcxx.provider)
}
