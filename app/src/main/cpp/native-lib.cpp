#include "h3api.h"
#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <memory>
#include <cmath>
#include <numeric>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "onnxruntime_cxx_api.h"

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define LOG_TAG "PlotHole_Edge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

std::unique_ptr<Ort::Env> g_ortEnv;
std::unique_ptr<Ort::Session> g_session;
std::string g_inputName;
std::string g_outputName;

// --- Signal Processing Helpers ---

float calculateMean(const std::vector<float>& data) {
    float sum = std::accumulate(data.begin(), data.end(), 0.0f);
    return sum / static_cast<float>(data.size());
}

float calculateVariance(const std::vector<float>& data, float mean) {
    float var_sum = 0.0f;
    for (float x : data) var_sum += (x - mean) * (x - mean);
    return var_sum / static_cast<float>(data.size());
}

float calculateRMS(const std::vector<float>& data) {
    float sq_sum = 0.0f;
    for (float x : data) sq_sum += x * x;
    return std::sqrt(sq_sum / static_cast<float>(data.size()));
}

float calculateEntropy(const std::vector<float>& data) {
    float energy_sum = 0.0f;
    for (float x : data) energy_sum += x * x;
    if (energy_sum == 0.0f) return 0.0f;

    float entropy = 0.0f;
    for (float x : data) {
        float p = (x * x) / energy_sum;
        if (p > 0) entropy -= p * std::log(p);
    }
    return entropy;
}

// --- JNI Bridge ---

extern "C" JNIEXPORT jboolean JNICALL
Java_com_app_plothole_engine_AiEngine_initModel(JNIEnv* env, jobject /* this */, jobject assetManager) {
    if (g_session) return JNI_TRUE;

    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) return JNI_FALSE;

    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(length);
    AAsset_read(asset, modelData.data(), length);
    AAsset_close(asset);

    try {
        g_ortEnv = std::make_unique<Ort::Env>(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        g_session = std::make_unique<Ort::Session>(*g_ortEnv, modelData.data(), length, sessionOptions);

        Ort::AllocatorWithDefaultOptions allocator;
        auto input_name_ptr = g_session->GetInputNameAllocated(0, allocator);
        auto output_name_ptr = g_session->GetOutputNameAllocated(0, allocator);
        g_inputName = input_name_ptr.get();
        g_outputName = output_name_ptr.get();

        return JNI_TRUE;
    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception: %s", e.what());
        g_session.reset();
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_app_plothole_engine_AiEngine_predict(JNIEnv* env, jobject /* this */, jfloatArray raw_vibration, jfloat current_speed_kmh) {
    if (!g_session) return -1;

    // 1. Get the 50 raw Z-axis samples from Kotlin
    jsize length = env->GetArrayLength(raw_vibration);
    if (length != 50) return -1;

    jfloat* raw_ptr = env->GetFloatArrayElements(raw_vibration, nullptr);
    std::vector<float> z_data(raw_ptr, raw_ptr + length);
    env->ReleaseFloatArrayElements(raw_vibration, raw_ptr, JNI_ABORT);

    // 2. Feature Extraction + Velocity Normalization (50 km/h reference, 1.0 km/h parity floor)
    float mean = calculateMean(z_data);
    float raw_variance = calculateVariance(z_data, mean);
    float raw_rms = calculateRMS(z_data);
    float entropy = calculateEntropy(z_data);

    float norm_scalar = 50.0f / std::max(current_speed_kmh, 1.0f);
    float norm_rms = raw_rms * norm_scalar;
    float norm_variance = raw_variance * (norm_scalar * norm_scalar);

    // 3. Package the 3 features into the tensor shape [1, 3]
    std::vector<float> input_values = {norm_rms, norm_variance, entropy};
    std::vector<int64_t> input_shape = {1, 3};

    Ort::MemoryInfo memory_info = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
    Ort::Value input_tensor = Ort::Value::CreateTensor<float>(
            memory_info, input_values.data(), input_values.size(), input_shape.data(), input_shape.size());

    const char *input_names[] = {g_inputName.c_str()};
    const char *output_names[] = {g_outputName.c_str()};

    try {
        // 4. Execute Inference
        std::vector<Ort::Value> output_tensors = g_session->Run(
                Ort::RunOptions{nullptr}, input_names, &input_tensor, 1, output_names, 1);

        // 5. ArgMax Prediction
        auto *output_arr = output_tensors[0].GetTensorMutableData<float>();
        int prediction = static_cast<int>(std::distance(output_arr, std::max_element(output_arr,
                                                                                     output_arr +
                                                                                     4)));

        return (jint)prediction;

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Inference Exception: %s", e.what());
        return -1;
    }
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_app_plothole_engine_AiEngine_getH3Hexagon(JNIEnv *env, jobject /* this */, jdouble lat,
                                                jdouble lng, jint res) {
    LatLng ll;
    ll.lat = lat * (M_PI / 180.0);
    ll.lng = lng * (M_PI / 180.0);

    H3Index index;
    H3Error err = latLngToCell(&ll, res, &index);
    if (err != E_SUCCESS) return env->NewStringUTF("INVALID_H3");

    char hexStr[17];
    H3Error strErr = h3ToString(index, hexStr, sizeof(hexStr));
    if (strErr != E_SUCCESS) return env->NewStringUTF("INVALID_H3");

    return env->NewStringUTF(hexStr);
}