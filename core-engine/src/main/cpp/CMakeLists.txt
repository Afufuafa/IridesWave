cmake_minimum_required(VERSION 3.22.1)
project(irides-android-engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)
find_package(androidaudioplugin REQUIRED CONFIG)

# Reuse platform-independent C++17 DAW core, Wavetable plugin, and native CLAP plugin pack
set(IRIDES_NATIVE_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../native")
add_subdirectory("${IRIDES_NATIVE_ROOT}/engine-core" "${CMAKE_CURRENT_BINARY_DIR}/engine-core")
add_subdirectory("${IRIDES_NATIVE_ROOT}/plugin-wavetable" "${CMAKE_CURRENT_BINARY_DIR}/plugin-wavetable")
add_subdirectory("${IRIDES_NATIVE_ROOT}/plugin-clap-pack" "${CMAKE_CURRENT_BINARY_DIR}/plugin-clap-pack")

# On Android, route AapPluginAbi.h to official aap-core v0.12.2 Prefab headers
target_compile_definitions(irides-plugin-wavetable PUBLIC IRIDES_USE_SYSTEM_AAP_HEADERS=1)
target_link_libraries(irides-plugin-wavetable PUBLIC androidaudioplugin::androidaudioplugin)

add_library(irides_android_engine SHARED
    OboeAudioDriver.cpp
    AapRemoteProcessor.cpp
    RemoteBridgeNode.cpp
    IridesEngineJni.cpp
)

target_include_directories(irides_android_engine
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_options(irides_android_engine
    PRIVATE
        -Wall
        -Wextra
        -Wno-unused-parameter
        -ffast-math
        -fno-finite-math-only
)

target_link_libraries(irides_android_engine
    PRIVATE
        irides-engine-core
        irides-plugin-wavetable
        oboe::oboe
        androidaudioplugin::androidaudioplugin
        dl
        log
        android
)
