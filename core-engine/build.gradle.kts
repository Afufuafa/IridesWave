plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.irideswave.engine"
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
                arguments(
                    "-DANDROID_STL=c++_shared",
                    "-DIRIDES_BUILD_TESTS=OFF"
                )
                cppFlags("-std=c++17", "-O3")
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
    api(project(":core-model"))
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)

    // Verified Maven Central Prefab AARs for Android low-latency audio & AAP v0.12.2
    api(libs.aap.core)
    implementation(libs.oboe)
    implementation(libs.libcxx.provider)
    implementation(libs.jump3r)
    implementation(libs.onnxruntime.android)
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
}
