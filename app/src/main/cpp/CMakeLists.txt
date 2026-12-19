cmake_minimum_required(VERSION 3.22)
project(aurix_diffusion C CXX)

# Inference is unusably slow without optimisation, so debug APKs use it too.
set(CMAKE_BUILD_TYPE Release)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF)

option(AURIX_SMOKE_TEST "Build the desktop smoke test instead of the Android library" OFF)

# stable-diffusion.cpp (MIT), pinned to an exact commit.
set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_OPENSSL OFF CACHE BOOL "" FORCE)
set(SD_WEBP OFF CACHE BOOL "" FORCE)
set(SD_WEBM OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
if(ANDROID)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    # NativeDiffusion.kt checks for these CPU features before loading the library.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

include(FetchContent)
FetchContent_Declare(sdcpp
    GIT_REPOSITORY https://github.com/leejet/stable-diffusion.cpp.git
    GIT_TAG 4aaf34b9868d73d60405e241e1f448428e38f941
    GIT_SUBMODULES ggml)
FetchContent_MakeAvailable(sdcpp)

if(AURIX_SMOKE_TEST)
    add_executable(aurix_smoke diffusion.cpp smoke_test.cpp)
    target_link_libraries(aurix_smoke PRIVATE stable-diffusion)
else()
    add_library(aurix_diffusion SHARED diffusion.cpp jni_bridge.cpp)
    target_link_libraries(aurix_diffusion PRIVATE stable-diffusion log)
    target_link_options(aurix_diffusion PRIVATE -Wl,-z,max-page-size=16384)
endif()
