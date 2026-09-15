#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <memory>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "onnxruntime_cxx_api.h"

#define LOG_TAG "PlotHole_Edge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Global pointers to keep the ONNX context alive in memory
std::unique_ptr<Ort::Env> g_ortEnv;
std::unique_ptr<Ort::Session> g_session;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_app_plothole_MainActivity_initModel(JNIEnv* env, jobject /* this */, jobject assetManager) {
    // Prevent double-initialization
    if (g_session) return JNI_TRUE;

    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    if (!mgr) {
        LOGE("Failed to get AAssetManager");
        return JNI_FALSE;
    }

    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) {
        LOGE("Failed to open PaveNet_Edge_Model.onnx");
        return JNI_FALSE;
    }

    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(length);
    AAsset_read(asset, modelData.data(), length);
    AAsset_close(asset);

    try {
        g_ortEnv = std::make_unique<Ort::Env>(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;

        // Edge optimizations
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        g_session = std::make_unique<Ort::Session>(*g_ortEnv, modelData.data(), length, sessionOptions);
        return JNI_TRUE;

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception during init: %s", e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_app_plothole_MainActivity_predict(JNIEnv* env, jobject /* this */, jfloatArray features) {
    if (!g_session) {
        LOGE("Error: Model not initialized!");
        return -1;
    }

    // 1. Unpack the Kotlin FloatArray into a standard C++ Vector
    jsize length = env->GetArrayLength(features);
    if (length != 3) {
        LOGE("Expected 3 features, got %d", length);
        return -1;
    }

    jfloat* feature_ptr = env->GetFloatArrayElements(features, nullptr);
    std::vector<float> input_values(feature_ptr, feature_ptr + length);
    // Release with JNI_ABORT because we don't need to copy changes back to Kotlin
    env->ReleaseFloatArrayElements(features, feature_ptr, JNI_ABORT);

    // 2. Bind the data to an ONNX Tensor
    std::vector<int64_t> input_shape = {1, 3};
    Ort::MemoryInfo memory_info = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
    Ort::Value input_tensor = Ort::Value::CreateTensor<float>(
            memory_info, input_values.data(), input_values.size(), input_shape.data(), input_shape.size());

    Ort::AllocatorWithDefaultOptions allocator;
    auto input_name_ptr = g_session->GetInputNameAllocated(0, allocator);
    auto output_name_ptr = g_session->GetOutputNameAllocated(0, allocator);

    const char* input_names[] = {input_name_ptr.get()};
    const char* output_names[] = {output_name_ptr.get()};

    try {
        // 3. Execute real-time inference
        std::vector<Ort::Value> output_tensors = g_session->Run(
                Ort::RunOptions{nullptr}, input_names, &input_tensor, 1, output_names, 1);

        // 4. ArgMax to find the class with the highest probability
        float* output_arr = output_tensors[0].GetTensorMutableData<float>();
        int prediction = std::distance(output_arr, std::max_element(output_arr, output_arr + 4));

        return (jint)prediction;

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception during inference: %s", e.what());
        return -1;
    }
}