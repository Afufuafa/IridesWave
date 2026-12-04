cmake_minimum_required(VERSION 3.22)
project(IridesWaveNative LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

option(IRIDES_ENABLE_SANITIZERS "Enable ASan + UBSan for native C++ builds" OFF)
if(IRIDES_ENABLE_SANITIZERS AND NOT MSVC)
    add_compile_options(-fsanitize=address,undefined -fno-omit-frame-pointer)
    add_link_options(-fsanitize=address,undefined)
endif()

add_subdirectory(native/engine-core)
add_subdirectory(native/plugin-wavetable)

option(IRIDES_BUILD_TESTS "Build native C++ unit & WAV render verification tests" ON)
if(IRIDES_BUILD_TESTS)
    enable_testing()
    add_subdirectory(native/tests)
endif()
