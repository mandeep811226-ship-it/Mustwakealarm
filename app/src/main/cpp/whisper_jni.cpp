#include <jni.h>
#include <android/log.h>
#include <whisper.h>
#include <algorithm>
#include <cstdint>
#include <cmath>
#include <chrono>
#include <string>
#include <thread>
#include <vector>
#define LOG_TAG "MustWakeWhisper"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static whisper_context *fromHandle(jlong handle) {
    return reinterpret_cast<whisper_context *>(static_cast<intptr_t>(handle));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mustwake_alarm_spiritual_recognition_WhisperNativeBridge_createContextNative(
        JNIEnv *env, jobject, jstring modelPath) {
    if (modelPath == nullptr) return 0;
    const char *pathChars = env->GetStringUTFChars(modelPath, nullptr);
    if (pathChars == nullptr) return 0;
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(pathChars, params);
    env->ReleaseStringUTFChars(modelPath, pathChars);
    if (ctx == nullptr) {
        LOGE("Whisper model initialization failed");
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(ctx));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mustwake_alarm_spiritual_recognition_WhisperNativeBridge_transcribeNative(
        JNIEnv *env, jobject, jlong contextHandle, jshortArray pcm16, jstring languageTag) {
    whisper_context *ctx = fromHandle(contextHandle);
    if (ctx == nullptr || pcm16 == nullptr || languageTag == nullptr) return nullptr;
    const char *langChars = env->GetStringUTFChars(languageTag, nullptr);
    if (langChars == nullptr) return nullptr;
    std::string language(langChars);
    env->ReleaseStringUTFChars(languageTag, langChars);
    const jsize n = env->GetArrayLength(pcm16);
    if (n < 1600 || n > 480000) return nullptr;
    std::vector<jshort> raw(static_cast<size_t>(n));
    env->GetShortArrayRegion(pcm16, 0, n, raw.data());
    if (env->ExceptionCheck()) return nullptr;
    std::vector<float> samples(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) samples[static_cast<size_t>(i)] = static_cast<float>(raw[static_cast<size_t>(i)]) / 32768.0f;
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    const unsigned int hw = std::thread::hardware_concurrency();
    params.n_threads = std::max(1, std::min(4, static_cast<int>(hw == 0 ? 2 : hw)));
    LOGI("inference_config samples=%d audio_ms=%d hardware_threads=%u selected_threads=%d language=%s", static_cast<int>(n), static_cast<int>(n * 1000 / 16000), hw, params.n_threads, language.c_str());
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = true;
    params.single_segment = true;
    // Fixed short practice phrases: avoid fallback and multi-hypothesis passes.
    params.greedy.best_of = 1;
    params.temperature_inc = 0.0f;
    // Longer captured phrases need enough decoder budget to avoid truncation.
    params.max_tokens = n > 5 * 16000 ? 200 : 48;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.language = language.empty() ? "auto" : language.c_str();
    whisper_reset_timings(ctx);
    const auto inferenceStarted = std::chrono::steady_clock::now();
    const int rc = whisper_full(ctx, params, samples.data(), static_cast<int>(samples.size()));
    const auto inferenceElapsed = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - inferenceStarted).count();
    const whisper_timings *timings = whisper_get_timings(ctx);
    LOGI("inference_finished audio_ms=%d inference_ms=%lld encode_ms=%.2f decode_ms=%.2f sample_ms=%.2f return_code=%d",
         static_cast<int>(n * 1000 / 16000), static_cast<long long>(inferenceElapsed),
         timings ? timings->encode_ms : -1.0f,
         timings ? timings->decode_ms : -1.0f,
         timings ? timings->sample_ms : -1.0f, rc);
    if (rc != 0) {
        LOGE("whisper_full failed: %d", rc);
        return nullptr;
    }
    std::string output;
    const int count = whisper_full_n_segments(ctx);
    for (int i = 0; i < count; ++i) {
        const char *part = whisper_full_get_segment_text(ctx, i);
        if (part != nullptr) output += part;
    }
    return output.empty() ? nullptr : env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_mustwake_alarm_spiritual_recognition_WhisperNativeBridge_getLastMetricsNative(
        JNIEnv *env, jobject, jlong contextHandle) {
    whisper_context *ctx = fromHandle(contextHandle);
    if (ctx == nullptr) return nullptr;

    const int count = whisper_full_n_segments(ctx);
    double noSpeechTotal = 0.0;
    double tokenTotal = 0.0;
    float minTokenProbability = 1.0f;
    int tokenCount = 0;

    for (int i = 0; i < count; ++i) {
        const float noSpeech = whisper_full_get_segment_no_speech_prob(ctx, i);
        if (std::isfinite(noSpeech)) noSpeechTotal += noSpeech;

        const int tokens = whisper_full_n_tokens(ctx, i);
        for (int j = 0; j < tokens; ++j) {
            const float probability = whisper_full_get_token_p(ctx, i, j);
            if (std::isfinite(probability)) {
                tokenTotal += probability;
                minTokenProbability = std::min(minTokenProbability, probability);
                ++tokenCount;
            }
        }
    }

    const whisper_timings *timings = whisper_get_timings(ctx);
    const jfloat values[] = {
        static_cast<jfloat>(count),
        count > 0 ? static_cast<jfloat>(noSpeechTotal / count) : -1.0f,
        tokenCount > 0 ? static_cast<jfloat>(tokenTotal / tokenCount) : -1.0f,
        tokenCount > 0 ? minTokenProbability : -1.0f,
        timings ? timings->encode_ms : -1.0f,
        timings ? timings->decode_ms : -1.0f,
        timings ? timings->sample_ms : -1.0f
    };
    jfloatArray result = env->NewFloatArray(7);
    if (result != nullptr) env->SetFloatArrayRegion(result, 0, 7, values);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mustwake_alarm_spiritual_recognition_WhisperNativeBridge_releaseContextNative(
        JNIEnv *, jobject, jlong contextHandle) {
    whisper_context *ctx = fromHandle(contextHandle);
    if (ctx != nullptr) whisper_free(ctx);
}
