#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <cstring>
#include <fstream>
#include <mutex>
#include <string>
#include <vector>

#include "cactus.h"

#define LOG_TAG "MirageJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// Cactus runtime shares global model state across calls; serialize all C ABI invocations.
std::mutex g_engine_mutex;
std::vector<uint8_t> g_rgb_scratch;
std::vector<char> g_output_buffer(4 * 1024 * 1024); // 4 MiB initial JSON buffer, grows up to 16 MiB if needed
std::string g_last_jni_error;

jbyteArray ToJByteArray(JNIEnv* env, const char* data, size_t len) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr != nullptr && len > 0) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(data));
    }
    return arr;
}

std::string JByteArrayToStdString(JNIEnv* env, jbyteArray array) {
    if (array == nullptr) {
        return {};
    }
    const jsize len = env->GetArrayLength(array);
    if (len <= 0) {
        return {};
    }
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

#if HAVE_CACTUS_PREBUILT
int RunDescribeLocked(
    const uint8_t* rgb,
    int width,
    int height,
    const char* options_cstr,
    const char* lang_cstr,
    const char* keywords_cstr
) {
    if (g_output_buffer.empty()) {
        g_output_buffer.resize(4 * 1024 * 1024);
    }
    g_output_buffer[0] = '\0';

    int rc = cactus_describe(
        rgb,
        width,
        height,
        options_cstr,
        lang_cstr,
        keywords_cstr,
        g_output_buffer.data(),
        static_cast<int>(g_output_buffer.size())
    );

    if (rc < 0 && g_output_buffer.size() < 16 * 1024 * 1024) {
        const char* err = cactus_last_error();
        if (err != nullptr && std::strstr(err, "buffer") != nullptr) {
            g_output_buffer.resize(16 * 1024 * 1024);
            g_output_buffer[0] = '\0';
            rc = cactus_describe(
                rgb,
                width,
                height,
                options_cstr,
                lang_cstr,
                keywords_cstr,
                g_output_buffer.data(),
                static_cast<int>(g_output_buffer.size())
            );
        }
    }
    return rc;
}
#endif

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeIsAbiSupported(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
#if HAVE_CACTUS_PREBUILT
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeSetThreads(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint threads
) {
#if HAVE_CACTUS_PREBUILT
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    cactus_set_threads(static_cast<int>(threads < 0 ? 0 : threads));
#else
    (void)threads;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeLoadModelFromFile(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray path_utf8
) {
#if HAVE_CACTUS_PREBUILT
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_last_jni_error.clear();

    const std::string path = JByteArrayToStdString(env, path_utf8);
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file.is_open()) {
        g_last_jni_error = "Unable to open mirage.cact file: " + path;
        LOGE("%s", g_last_jni_error.c_str());
        return -1;
    }

    const std::streamsize size = file.tellg();
    if (size <= 0) {
        g_last_jni_error = "mirage.cact file is empty: " + path;
        LOGE("%s", g_last_jni_error.c_str());
        return -1;
    }

    file.seekg(0, std::ios::beg);
    std::vector<uint8_t> weights(static_cast<size_t>(size));
    if (!file.read(reinterpret_cast<char*>(weights.data()), size)) {
        g_last_jni_error = "Failed reading mirage.cact bytes from: " + path;
        LOGE("%s", g_last_jni_error.c_str());
        return -1;
    }

    const int rc = cactus_load(weights.data(), static_cast<unsigned long long>(weights.size()));
    if (rc < 0) {
        const char* err = cactus_last_error();
        g_last_jni_error = (err != nullptr && err[0] != '\0') ? err : "cactus_load failed";
        LOGE("cactus_load error: %s", g_last_jni_error.c_str());
        return rc;
    }

    const int mask = cactus_models();
    if ((mask & CACTUS_VISION) == 0) {
        g_last_jni_error = "Loaded .cact archive does not contain a Mirage vision model (CACTUS_VISION bit missing)";
        LOGE("%s", g_last_jni_error.c_str());
        return -2;
    }

    LOGI("Loaded Mirage vision weights (%lld bytes), active model mask=%d",
         static_cast<long long>(size), mask);
    return 0;
#else
    (void)env;
    (void)path_utf8;
    g_last_jni_error = "Prebuilt Cactus engine is only available on arm64-v8a / armeabi-v7a";
    return -1;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeLoadedModelsMask(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
#if HAVE_CACTUS_PREBUILT
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return cactus_models();
#else
    return 0;
#endif
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeLastErrorBytes(
    JNIEnv* env,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_last_jni_error.empty()) {
        return ToJByteArray(env, g_last_jni_error.data(), g_last_jni_error.size());
    }
#if HAVE_CACTUS_PREBUILT
    const char* err = cactus_last_error();
    if (err != nullptr) {
        return ToJByteArray(env, err, std::strlen(err));
    }
#endif
    return ToJByteArray(env, "", 0);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_miragedemo_inference_MirageNativeBridge_nativeDescribeBitmapBytes(
    JNIEnv* env,
    jobject /* thiz */,
    jobject bitmap,
    jbyteArray options_utf8,
    jbyteArray language_utf8,
    jbyteArray keywords_utf8
) {
#if HAVE_CACTUS_PREBUILT
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_last_jni_error.clear();

    if (bitmap == nullptr) {
        g_last_jni_error = "Bitmap passed to nativeDescribeBitmapBytes is null";
        return nullptr;
    }

    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        g_last_jni_error = "AndroidBitmap_getInfo failed";
        return nullptr;
    }

    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        g_last_jni_error = "Bitmap must use Bitmap.Config.ARGB_8888";
        return nullptr;
    }

    if (info.width == 0 || info.height == 0) {
        g_last_jni_error = "Bitmap dimensions must be positive";
        return nullptr;
    }

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || pixels == nullptr) {
        g_last_jni_error = "AndroidBitmap_lockPixels failed";
        return nullptr;
    }

    const size_t width = static_cast<size_t>(info.width);
    const size_t height = static_cast<size_t>(info.height);
    const size_t rgb_size = width * height * 3;
    if (g_rgb_scratch.size() < rgb_size) {
        g_rgb_scratch.resize(rgb_size);
    }

    // Pack RGBA_8888 rows (honoring row stride) into contiguous 3-channel RGB uint8 buffer
    const auto* src_base = static_cast<const uint8_t*>(pixels);
    uint8_t* dst = g_rgb_scratch.data();
    for (size_t y = 0; y < height; ++y) {
        const uint8_t* row = src_base + y * info.stride;
        for (size_t x = 0; x < width; ++x) {
            const size_t src_idx = x * 4;
            *dst++ = row[src_idx + 0]; // R
            *dst++ = row[src_idx + 1]; // G
            *dst++ = row[src_idx + 2]; // B
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);

    const std::string options_str = JByteArrayToStdString(env, options_utf8);
    const std::string lang_str = JByteArrayToStdString(env, language_utf8);
    const std::string keywords_str = JByteArrayToStdString(env, keywords_utf8);

    const char* options_cstr = options_str.empty() ? "{}" : options_str.c_str();
    const char* lang_cstr = lang_str.empty() ? nullptr : lang_str.c_str();
    const char* keywords_cstr = keywords_str.empty() ? nullptr : keywords_str.c_str();

    const int rc = RunDescribeLocked(
        g_rgb_scratch.data(),
        static_cast<int>(width),
        static_cast<int>(height),
        options_cstr,
        lang_cstr,
        keywords_cstr
    );

    if (rc < 0) {
        const char* err = cactus_last_error();
        g_last_jni_error = (err != nullptr && err[0] != '\0') ? err : "cactus_describe returned error";
        LOGE("cactus_describe failed: %s", g_last_jni_error.c_str());
        return nullptr;
    }

    // Note: cactus_describe returns generated token count (>= 0), while g_output_buffer holds
    // a NUL-terminated UTF-8 JSON document.
    const size_t json_len = std::strlen(g_output_buffer.data());
    return ToJByteArray(env, g_output_buffer.data(), json_len);
#else
    (void)env;
    (void)bitmap;
    (void)options_utf8;
    (void)language_utf8;
    (void)keywords_utf8;
    g_last_jni_error = "Prebuilt Cactus engine not available on this ABI";
    return nullptr;
#endif
}
