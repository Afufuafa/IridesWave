cmake_minimum_required(VERSION 3.22)
project(irides-clap-pack LANGUAGES CXX)

add_library(irides_clap_pack SHARED
    IridesClapPack.cpp
)

target_include_directories(irides_clap_pack
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/../engine-core/include
)

target_compile_features(irides_clap_pack PRIVATE cxx_std_17)

if(MSVC)
    target_compile_options(irides_clap_pack PRIVATE /W4 /wd4100)
else()
    target_compile_options(irides_clap_pack PRIVATE -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden -O3)
endif()
