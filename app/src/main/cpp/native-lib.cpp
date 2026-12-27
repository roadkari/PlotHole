#include "h3api.h"
#include <jni.h>
#include <array>
#include <algorithm>
#include <cmath>
#include <memory>
#include <string>
#include <vector>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "onnxruntime_cxx_api.h"

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define LOG_TAG "PlotHole_Edge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

    constexpr int kWindowSize = 50;
    constexpr int kNumClasses = 4;

    std::unique_ptr<Ort::Env> g_ortEnv;
    std::unique_ptr<Ort::Session> g_session;
    std::string g_waveformInputName;
    std::string g_speedInputName;
    std::string g_outputName;

    bool runInference(
            const std::array<float, kWindowSize> &waveform_data,
            float current_speed_kmh,
            std::array<float, kNumClasses> &out_logits) {
        if (!g_session || !std::isfinite(current_speed_kmh)) return false;
        for (float v: waveform_data) {
            if (!std::isfinite(v)) return false;
        }

        try {
            std::array<float, kWindowSize> waveform_buf = waveform_data;
            float speed_val = current_speed_kmh;

            std::array<int64_t, 3> waveform_shape = {1, 1, kWindowSize};
            std::array<int64_t, 2> speed_shape = {1, 1};

            Ort::MemoryInfo memory_info = Ort::MemoryInfo::CreateCpu(
                    OrtArenaAllocator, OrtMemTypeDefault);

            Ort::Value waveform_tensor = Ort::Value::CreateTensor<float>(
                    memory_info,
                    waveform_buf.data(),
                    waveform_buf.size(),
                    waveform_shape.data(),
                    waveform_shape.size());

            Ort::Value speed_tensor = Ort::Value::CreateTensor<float>(
                    memory_info,
                    &speed_val,
                    1,
                    speed_shape.data(),
                    speed_shape.size());

            const char *input_names[] = {
                    g_waveformInputName.c_str(),
                    g_speedInputName.c_str()
            };
            Ort::Value input_tensors[] = {
                    std::move(waveform_tensor),
                    std::move(speed_tensor)
            };
            const char *output_names[] = {g_outputName.c_str()};

            std::vector<Ort::Value> output_tensors = g_session->Run(
                    Ort::RunOptions{nullptr},
                    input_names,
                    input_tensors,
                    2,
                    output_names,
                    1);

            if (output_tensors.empty() || !output_tensors[0].IsTensor()) {
                LOGE("ONNX returned empty or non-tensor output");
                return false;
            }

            const auto shape_info = output_tensors[0].GetTensorTypeAndShapeInfo();
            if (shape_info.GetElementCount() != kNumClasses) {
                LOGE("Unexpected ONNX output element count: %zu", shape_info.GetElementCount());
                return false;
            }

            const float *output_arr = output_tensors[0].GetTensorData<float>();
            for (int i = 0; i < kNumClasses; ++i) {
                if (!std::isfinite(output_arr[i])) {
                    LOGE("Non-finite logit at index %d", i);
                    return false;
                }
                out_logits[i] = output_arr[i];
            }
            return true;
        } catch (const Ort::Exception &e) {
            LOGE("ONNX Inference Exception: %s", e.what());
            return false;
        }
    }

}  // namespace

// --- JNI Bridge ---

extern "C" JNIEXPORT jboolean JNICALL
Java_com_app_plothole_engine_AiEngine_initModel(
        JNIEnv *env, jobject /* this */, jobject assetManager) {
    if (g_session) return JNI_TRUE;

    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) {
        LOGE("Failed to open PaveNet_Edge_Model.onnx from assets");
        return JNI_FALSE;
    }

    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(static_cast<size_t>(length));
    AAsset_read(asset, modelData.data(), static_cast<size_t>(length));
    AAsset_close(asset);

    try {
        g_ortEnv = std::make_unique<Ort::Env>(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        g_session = std::make_unique<Ort::Session>(
                *g_ortEnv, modelData.data(), modelData.size(), sessionOptions);

        const size_t inputCount = g_session->GetInputCount();
        const size_t outputCount = g_session->GetOutputCount();
        if (inputCount != 2 || outputCount < 1) {
            LOGE("Model contract mismatch: expected 2 inputs & >=1 output, got %zu & %zu",
                 inputCount, outputCount);
            g_session.reset();
            return JNI_FALSE;
        }

        Ort::AllocatorWithDefaultOptions allocator;
        g_waveformInputName.clear();
        g_speedInputName.clear();

        for (size_t i = 0; i < inputCount; ++i) {
            auto name_ptr = g_session->GetInputNameAllocated(i, allocator);
            std::string name(name_ptr.get());
            if (name == "waveform") {
                g_waveformInputName = std::move(name);
            } else if (name == "speed_kmh") {
                g_speedInputName = std::move(name);
            }
        }

        if (g_waveformInputName.empty() || g_speedInputName.empty()) {
            LOGE("Missing required ONNX inputs ('waveform', 'speed_kmh')");
            g_session.reset();
            return JNI_FALSE;
        }

        auto output_name_ptr = g_session->GetOutputNameAllocated(0, allocator);
        g_outputName = output_name_ptr.get();

        return JNI_TRUE;
    } catch (const Ort::Exception& e) {
        LOGE("ONNX Init Exception: %s", e.what());
        g_session.reset();
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_app_plothole_engine_AiEngine_predict(
        JNIEnv *env, jobject /* this */, jfloatArray waveform, jfloat current_speed_kmh) {
    if (!g_session || waveform == nullptr) return -1;
    if (env->GetArrayLength(waveform) != kWindowSize) return -1;

    std::array<float, kWindowSize> waveform_data{};
    env->GetFloatArrayRegion(waveform, 0, kWindowSize, waveform_data.data());
    if (env->ExceptionCheck()) return -1;

    std::array<float, kNumClasses> logits{};
    if (!runInference(waveform_data, current_speed_kmh, logits)) return -1;

    const auto max_it = std::max_element(logits.begin(), logits.end());
    return static_cast<jint>(std::distance(logits.begin(), max_it));
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_app_plothole_engine_AiEngine_predictLogits(
        JNIEnv *env, jobject /* this */, jfloatArray waveform, jfloat current_speed_kmh) {
    if (!g_session || waveform == nullptr) return nullptr;
    if (env->GetArrayLength(waveform) != kWindowSize) return nullptr;

    std::array<float, kWindowSize> waveform_data{};
    env->GetFloatArrayRegion(waveform, 0, kWindowSize, waveform_data.data());
    if (env->ExceptionCheck()) return nullptr;

    std::array<float, kNumClasses> logits{};
    if (!runInference(waveform_data, current_speed_kmh, logits)) return nullptr;

    jfloatArray result = env->NewFloatArray(kNumClasses);
    if (result == nullptr) return nullptr;
    env->SetFloatArrayRegion(result, 0, kNumClasses, logits.data());
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_app_plothole_engine_AiEngine_getH3Hexagon(
        JNIEnv *env, jobject /* this */, jdouble lat, jdouble lng, jint res) {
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

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_app_plothole_engine_AiEngine_getH3GridDisk(
        JNIEnv *env, jobject /* this */, jstring hex_id, jint k) {
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;

    if (hex_id == nullptr || k < 0 || k > 5) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }

    const char *hexStr = env->GetStringUTFChars(hex_id, nullptr);
    if (hexStr == nullptr) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }

    H3Index origin = 0;
    H3Error parseErr = stringToH3(hexStr, &origin);
    env->ReleaseStringUTFChars(hex_id, hexStr);
    if (parseErr != E_SUCCESS || origin == 0) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }

    int64_t maxCells = 0;
    if (maxGridDiskSize(static_cast<int>(k), &maxCells) != E_SUCCESS || maxCells <= 0) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }

    std::vector<H3Index> disk(static_cast<size_t>(maxCells), 0);
    if (gridDisk(origin, static_cast<int>(k), disk.data()) != E_SUCCESS) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }

    std::vector<std::string> validHexes;
    validHexes.reserve(disk.size());
    char buf[17];
    for (H3Index cell: disk) {
        if (cell == 0) continue;
        if (h3ToString(cell, buf, sizeof(buf)) == E_SUCCESS) {
            validHexes.emplace_back(buf);
        }
    }

    jobjectArray result = env->NewObjectArray(
            static_cast<jsize>(validHexes.size()), stringClass, nullptr);
    if (result == nullptr) return nullptr;

    for (jsize i = 0; i < static_cast<jsize>(validHexes.size()); ++i) {
        jstring s = env->NewStringUTF(validHexes[static_cast<size_t>(i)].c_str());
        env->SetObjectArrayElement(result, i, s);
        env->DeleteLocalRef(s);
    }
    return result;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_app_plothole_engine_AiEngine_getH3CellCenter(
        JNIEnv *env, jobject /* this */, jstring hex_id) {
    if (hex_id == nullptr) return nullptr;

    const char *hexStr = env->GetStringUTFChars(hex_id, nullptr);
    if (hexStr == nullptr) return nullptr;

    H3Index cell = 0;
    H3Error parseErr = stringToH3(hexStr, &cell);
    env->ReleaseStringUTFChars(hex_id, hexStr);
    if (parseErr != E_SUCCESS || cell == 0) return nullptr;

    LatLng ll{};
    if (cellToLatLng(cell, &ll) != E_SUCCESS) return nullptr;

    double coords[2] = {
            ll.lat * (180.0 / M_PI),
            ll.lng * (180.0 / M_PI)
    };

    jdoubleArray result = env->NewDoubleArray(2);
    if (result == nullptr) return nullptr;
    env->SetDoubleArrayRegion(result, 0, 2, coords);
    return result;
}