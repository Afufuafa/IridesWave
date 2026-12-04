cmake_minimum_required(VERSION 3.22)
project(irides-engine-core LANGUAGES CXX)

add_library(irides-engine-core STATIC
    src/TransportClock.cpp
    src/SessionLauncher.cpp
    src/ArrangementPlayer.cpp
    src/BuiltinFx.cpp
    src/BuiltinInstruments.cpp
    src/SoundFontNode.cpp
    src/ClapPluginNode.cpp
    src/OpenUtauVocalNode.cpp
    src/Track.cpp
    src/DawEngine.cpp
)

target_include_directories(irides-engine-core
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_compile_features(irides-engine-core PUBLIC cxx_std_17)

if(MSVC)
    target_compile_options(irides-engine-core PRIVATE /W4 /wd4100)
else()
    target_compile_options(irides-engine-core PRIVATE -Wall -Wextra -Wno-unused-parameter)
endif()
