#include <jni.h>
#include <string>
#include <vector>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "onnxruntime_cxx_api.h"

#define LOG_TAG "PlotHole_Edge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jstring JNICALL
Java_com_app_plothole_MainActivity_loadAndRunModel(
        JNIEnv* env,
        jobject /* this */,
        jobject assetManager) {

    // Initialize the AAssetManager
    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    if (!mgr) {
        LOGE("Failed to get AAssetManager");
        return env->NewStringUTF("AssetManager failed");
    }

    // Open the model from src/main/assets
    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) {
        LOGE("Failed to open PaveNet_Edge_Model.onnx");
        return env->NewStringUTF("Model file not found in assets");
    }

    // Read the entire .onnx file into a standard C++ byte vector
    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(length);
    AAsset_read(asset, modelData.data(), length);
    AAsset_close(asset);

    // Initialize ONNX Runtime Environment and Session
    try {
        Ort::Env ortEnv(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;

        // Optimize for edge deployment
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        // Load the model directly from the in-memory array
        Ort::Session session(ortEnv, modelData.data(), length, sessionOptions);

        return env->NewStringUTF("PaveNet Model loaded into memory successfully!");

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception: %s", e.what());
        return env->NewStringUTF(e.what());
    }
}