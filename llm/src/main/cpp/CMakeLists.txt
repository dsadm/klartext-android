cmake_minimum_required(VERSION 3.22)

project(klartext_llm LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED LLAMA_SOURCE_DIR)
    message(FATAL_ERROR "LLAMA_SOURCE_DIR fehlt (wird von llm/build.gradle.kts gesetzt)")
endif()

# llama.cpp as a library only: no tools, server, examples, tests, network or OpenMP.
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
# CPU backend as loadable modules: on arm64 one library per CPU feature level (dotprod, i8mm, SVE …);
# the bridge loads the best one the phone supports at runtime.
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_SYSTEM_ARCH "ARM")
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
else()
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
endif()

add_subdirectory(${LLAMA_SOURCE_DIR} llama-build)

add_library(klartext_llm SHARED klartext_llm.cpp)
target_link_libraries(klartext_llm PRIVATE llama ggml android log)
# Export only the JNIEXPORT entry points; everything else in the bridge stays internal.
target_compile_options(klartext_llm PRIVATE -fvisibility=hidden -fvisibility-inlines-hidden)
target_link_options(klartext_llm PRIVATE -Wl,--exclude-libs,ALL)
