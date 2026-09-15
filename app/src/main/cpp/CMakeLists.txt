cmake_minimum_required(VERSION 3.22.1)
project("plothole")

# Map the extracted ONNX Runtime shared library
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES
        IMPORTED_LOCATION ${ONNX_DIR}/jni/${ANDROID_ABI}/libonnxruntime.so)

# Point to the local headers directory
include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include)

add_library(${CMAKE_PROJECT_NAME} SHARED
        native-lib.cpp)

target_link_libraries(${CMAKE_PROJECT_NAME}
        onnxruntime
        android
        log)