cmake_minimum_required(VERSION 3.22)
project(irides-plugin-wavetable LANGUAGES CXX)

add_library(irides-plugin-wavetable STATIC
    src/WavetableBank.cpp
    src/WavetableSynth.cpp
    src/IridesWavetableAap.cpp
)

target_include_directories(irides-plugin-wavetable
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_link_libraries(irides-plugin-wavetable
    PUBLIC
        irides-engine-core
)

target_compile_features(irides-plugin-wavetable PUBLIC cxx_std_17)

if(MSVC)
    target_compile_options(irides-plugin-wavetable PRIVATE /W4 /wd4100)
else()
    target_compile_options(irides-plugin-wavetable PRIVATE -Wall -Wextra -Wno-unused-parameter)
endif()
