cmake_minimum_required(VERSION 3.22.1)
project(irides-wavetable-aap LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(androidaudioplugin REQUIRED CONFIG)

set(IRIDES_NATIVE_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../native")
add_subdirectory("${IRIDES_NATIVE_ROOT}/engine-core" "${CMAKE_CURRENT_BINARY_DIR}/engine-core")

add_library(irides_wavetable_aap SHARED
    "${IRIDES_NATIVE_ROOT}/plugin-wavetable/src/WavetableBank.cpp"
    "${IRIDES_NATIVE_ROOT}/plugin-wavetable/src/WavetableSynth.cpp"
    "${IRIDES_NATIVE_ROOT}/plugin-wavetable/src/IridesWavetableAap.cpp"
)

target_compile_definitions(irides_wavetable_aap PRIVATE IRIDES_USE_SYSTEM_AAP_HEADERS=1)

target_include_directories(irides_wavetable_aap
    PRIVATE
        "${IRIDES_NATIVE_ROOT}/plugin-wavetable/include"
)

target_link_libraries(irides_wavetable_aap
    PRIVATE
        irides-engine-core
        androidaudioplugin::androidaudioplugin
        log
)
