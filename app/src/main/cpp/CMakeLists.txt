cmake_minimum_required(VERSION 3.28)
project(reminminguard_android LANGUAGES CXX)

# Keep the Zygisk backend source outside the Android app module while exposing
# a CMake entry point from the conventional Android src/main/cpp location.
set(REMINMINGUARD_ZYGISK_SOURCE
        "${CMAKE_CURRENT_LIST_DIR}/../../../../zygisk-backend")

add_subdirectory(
        "${REMINMINGUARD_ZYGISK_SOURCE}"
        "${CMAKE_CURRENT_BINARY_DIR}/zygisk-backend")
