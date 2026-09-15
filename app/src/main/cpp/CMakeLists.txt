cmake_minimum_required(VERSION 3.22.1)
project("plothole")

# --- 1. ONNX RUNTIME CONFIG ---
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES
        IMPORTED_LOCATION ${ONNX_DIR}/jni/${ANDROID_ABI}/libonnxruntime.so
)
# This includes your ONNX C++ headers
include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include)

# --- 2. UBER H3 CONFIG (v4.5.0) ---
# Automatically find all the C source files inside the H3 lib folder
file(GLOB_RECURSE H3_SOURCES "h3lib/lib/*.c")

# H3 uses a template file (h3api.h.in). We use CMake to generate the final h3api.h header.
set(H3_VERSION_MAJOR 4)
set(H3_VERSION_MINOR 5)
set(H3_VERSION_PATCH 0)
configure_file(h3lib/include/h3api.h.in ${CMAKE_CURRENT_SOURCE_DIR}/h3lib/include/h3api.h @ONLY)

# --- 3. BUILD THE PLOTHOLE NATIVE ENGINE ---
# Combine your C++ logic and all the Uber H3 C logic into a single library
add_library(plothole SHARED
        native-lib.cpp
        ${H3_SOURCES}
)

# Tell the compiler where to find the newly generated H3 header and the original H3 headers
target_include_directories(plothole PRIVATE
        ${CMAKE_CURRENT_BINARY_DIR}
        h3lib/include
)

# Link the standard Android libraries, the C Math library (m), and ONNX
target_link_libraries(plothole
        android
        log
        m
        onnxruntime
)