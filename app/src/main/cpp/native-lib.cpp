#include <algorithm>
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

    // 1. Initialize the AAssetManager
    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    if (!mgr) {
        LOGE("Failed to get AAssetManager");
        return env->NewStringUTF("Error: AssetManager failed");
    }

    // 2. Open and read the model
    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) {
        LOGE("Failed to open PaveNet_Edge_Model.onnx");
        return env->NewStringUTF("Error: Model file not found in assets");
    }

    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(length);
    AAsset_read(asset, modelData.data(), length);
    AAsset_close(asset);

    try {
        // 3. Initialize Environment and Session
        Ort::Env ortEnv(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        Ort::Session session(ortEnv, modelData.data(), length, sessionOptions);

        // ---------------------------------------------------------
        // INFERENCE LOGIC BEGINS HERE
        // ---------------------------------------------------------

        // 4. Create dummy input data: [norm_rms, norm_variance, entropy]
        std::vector<float> input_values = {0.5f, 1.2f, 0.8f};
        std::vector<int64_t> input_shape = {1, 3}; // 1 row, 3 columns

        // 5. Create ONNX Tensor bound to our C++ vector
        Ort::MemoryInfo memory_info = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
        Ort::Value input_tensor = Ort::Value::CreateTensor<float>(
                memory_info,
                input_values.data(),
                input_values.size(),
                input_shape.data(),
                input_shape.size());

        // 6. Dynamically get input and output layer names from the model
        Ort::AllocatorWithDefaultOptions allocator;
        auto input_name_ptr = session.GetInputNameAllocated(0, allocator);
        auto output_name_ptr = session.GetOutputNameAllocated(0, allocator);

        const char* input_names[] = {input_name_ptr.get()};
        const char* output_names[] = {output_name_ptr.get()};

        // 7. Run the model!
        std::vector<Ort::Value> output_tensors = session.Run(
                Ort::RunOptions{nullptr},
                input_names,
                &input_tensor,
                1,
                output_names,
                1);

        // 8. Extract the output tensor as Floats (Probabilities/Logits for 4 classes)
        float* output_arr = output_tensors[0].GetTensorMutableData<float>();

        // Perform an ArgMax to find the index of the highest probability
        // output_arr + 4 because we have 4 RI classes (0, 1, 2, 3)
        int prediction = std::distance(output_arr, std::max_element(output_arr, output_arr + 4));

        // 9. Format the result for the Android UI
        std::string result_msg = "Success! Predicted RI Class: " + std::to_string(prediction);
        return env->NewStringUTF(result_msg.c_str());

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception: %s", e.what());
        return env->NewStringUTF(e.what());
    }
}

// TODO: break the single function into a persistent C++ class (initModel() and predict()) when wiring up the real sensor data.