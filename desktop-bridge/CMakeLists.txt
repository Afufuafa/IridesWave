cmake_minimum_required(VERSION 3.20)
project(IridesBridgeServer LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(ENGINE_CORE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../native/engine-core")

add_executable(IridesBridgeServer
    IridesBridgeServer.cpp
    Vst3PluginNode.cpp
    "${ENGINE_CORE_DIR}/src/ClapPluginNode.cpp"
)

target_include_directories(IridesBridgeServer PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${ENGINE_CORE_DIR}/include"
)

if(WIN32)
    target_link_libraries(IridesBridgeServer PRIVATE ws2_32 user32 gdi32 ole32)
    target_compile_definitions(IridesBridgeServer PRIVATE _WIN32_WINNT=0x0601 UNICODE _UNICODE NOMINMAX)

    add_executable(IridesStudioLink WIN32
        IridesStudioLinkApp.cpp
        IridesBridgeServer.cpp
        Vst3PluginNode.cpp
        "${ENGINE_CORE_DIR}/src/ClapPluginNode.cpp"
        IridesStudioLink.rc
        IridesStudioLink.manifest
    )
    target_include_directories(IridesStudioLink PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}"
        "${ENGINE_CORE_DIR}/include"
    )
    target_compile_definitions(IridesStudioLink PRIVATE
        IRIDES_BRIDGE_EMBEDDED
        _WIN32_WINNT=0x0A00
        UNICODE
        _UNICODE
        NOMINMAX
    )
    target_compile_options(IridesStudioLink PRIVATE /utf-8)
    target_link_libraries(IridesStudioLink PRIVATE
        ws2_32 iphlpapi dxgi dwmapi user32 gdi32 shell32 ole32 comctl32 advapi32
    )
else()
    find_package(Threads REQUIRED)
    target_link_libraries(IridesBridgeServer PRIVATE Threads::Threads ${CMAKE_DL_LIBS})
endif()
