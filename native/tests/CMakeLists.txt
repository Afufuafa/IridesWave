add_executable(irides_engine_tests
    test_engine_suite.cpp
)

target_link_libraries(irides_engine_tests
    PRIVATE
        irides-engine-core
        irides-plugin-wavetable
)

add_test(NAME IridesEngineFullSuite COMMAND irides_engine_tests)
