cmake_minimum_required(VERSION 3.28)
project(reminminguard_zygisk_backend LANGUAGES C CXX)

include(FetchContent)

# Pin upstream LSPlant to a source revision whose current tree documents
# Android 5.0-17 (API 21-37) support. Maven Central 6.4 is not used here.
FetchContent_Declare(lsplant_upstream
        GIT_REPOSITORY https://github.com/LSPosed/LSPlant.git
        GIT_TAG afa900775f9d3a39970b0d6b7c7d4202ded61042
        GIT_SUBMODULES
            lsplant/src/main/jni/external/dex_builder
            test/src/main/jni/external/xDL
        GIT_SUBMODULES_RECURSE TRUE
        GIT_PROGRESS TRUE
        SOURCE_SUBDIR lsplant/src/main/jni)

set(LSPLANT_BUILD_SHARED OFF CACHE BOOL "Build LSPlant as a static library" FORCE)
FetchContent_MakeAvailable(lsplant_upstream)

# The LSPlant upstream test harness uses Dobby for inline hooks and xDL for
# resolving both .dynsym and .symtab symbols in libart.so. Build xDL's C sources
# into our backend so the installed KernelSU module has no extra .so dependency.
find_package(dobby REQUIRED CONFIG)
set(RMMG_XDL_SOURCE_DIR
        "${lsplant_upstream_SOURCE_DIR}/test/src/main/jni/external/xDL/xdl/src/main/cpp")
file(GLOB RMMG_XDL_SOURCES CONFIGURE_DEPENDS "${RMMG_XDL_SOURCE_DIR}/*.c")
if(NOT RMMG_XDL_SOURCES)
    message(FATAL_ERROR "xDL sources were not populated from the pinned LSPlant submodule")
endif()

add_library(reminminguard_xdl STATIC ${RMMG_XDL_SOURCES})
target_include_directories(reminminguard_xdl PUBLIC
        "${RMMG_XDL_SOURCE_DIR}/include"
        "${RMMG_XDL_SOURCE_DIR}")
target_compile_features(reminminguard_xdl PRIVATE c_std_17)
target_compile_options(reminminguard_xdl PRIVATE -fvisibility=hidden)

add_library(reminminguard_zygisk_backend SHARED
        src/main.cpp
        src/lsplant_runtime.cpp)

if(REMINMINGUARD_EXPECTED_SIGNER_SHA256)
    string(LENGTH "${REMINMINGUARD_EXPECTED_SIGNER_SHA256}" REMINMINGUARD_SIGNER_SHA256_LENGTH)
    if(NOT REMINMINGUARD_SIGNER_SHA256_LENGTH EQUAL 64
            OR NOT REMINMINGUARD_EXPECTED_SIGNER_SHA256 MATCHES "^[0-9a-f]+$")
        message(FATAL_ERROR "REMINMINGUARD_EXPECTED_SIGNER_SHA256 must be a lowercase SHA-256 fingerprint")
    endif()
endif()

file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/reminminguard_signer_config.h"
        "#pragma once\n#define REMINMINGUARD_EXPECTED_SIGNER_SHA256 \"${REMINMINGUARD_EXPECTED_SIGNER_SHA256}\"\n")

target_include_directories(reminminguard_zygisk_backend PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/include"
        "${CMAKE_CURRENT_BINARY_DIR}")

target_compile_features(reminminguard_zygisk_backend PRIVATE cxx_std_23)
target_compile_options(reminminguard_zygisk_backend PRIVATE
        -Wall
        -Wextra
        -fvisibility=hidden
        -fno-exceptions
        -fno-rtti)

target_link_libraries(reminminguard_zygisk_backend PRIVATE
        lsplant_static
        dobby::dobby
        reminminguard_xdl
        log)

set_target_properties(reminminguard_zygisk_backend PROPERTIES
        OUTPUT_NAME "reminminguard_zygisk"
        CXX_VISIBILITY_PRESET hidden
        VISIBILITY_INLINES_HIDDEN YES)

# LSPlant performs the actual method hooks in both Debug and Release builds.
# Keep verbose native diagnostics restricted to Debug builds.
target_compile_definitions(reminminguard_zygisk_backend PRIVATE
        REMINMINGUARD_ENABLE_LSPLANT=1
        $<$<CONFIG:Debug>:REMINMINGUARD_DIAGNOSTICS=1>)
