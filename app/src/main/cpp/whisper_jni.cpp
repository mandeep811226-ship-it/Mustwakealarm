#include <jni.h>
#include <android/log.h>
#include <whisper.h>
#include <algorithm>
#include <string>
#include <thread>
#include <vector>
#define LOG_TAG "MustWakeWhisper"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
extern "C" JNIEXPORT jstring JNICALL
Java_com_mustwake_alarm_spiritual_recognition_WhisperNativeBridge_transcribeNative(
 JNIEnv *env, jobject, jstring modelPath, jshortArray pcm16, jstring languageTag) {
 if (!modelPath || !pcm16 || !languageTag) return nullptr;
 const char *pathChars=env->GetStringUTFChars(modelPath,nullptr);
 const char *langChars=env->GetStringUTFChars(languageTag,nullptr);
 if (!pathChars || !langChars) { if(pathChars) env->ReleaseStringUTFChars(modelPath,pathChars); if(langChars) env->ReleaseStringUTFChars(languageTag,langChars); return nullptr; }
 std::string path(pathChars), language(langChars);
 env->ReleaseStringUTFChars(modelPath,pathChars); env->ReleaseStringUTFChars(languageTag,langChars);
 const jsize n=env->GetArrayLength(pcm16);
 if(n<1600 || n>192000) return nullptr;
 std::vector<jshort> raw((size_t)n); env->GetShortArrayRegion(pcm16,0,n,raw.data()); if(env->ExceptionCheck()) return nullptr;
 std::vector<float> samples((size_t)n); for(jsize i=0;i<n;i++) samples[(size_t)i]=(float)raw[(size_t)i]/32768.0f;
 whisper_context_params cp=whisper_context_default_params(); cp.use_gpu=false;
 whisper_context *ctx=whisper_init_from_file_with_params(path.c_str(),cp);
 if(!ctx){LOGE("Whisper model init failed"); return nullptr;}
 whisper_full_params p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
 p.n_threads=std::max(1,std::min(4,(int)std::thread::hardware_concurrency()));
 p.translate=false; p.no_context=true; p.no_timestamps=true; p.single_segment=false;
 p.print_realtime=false; p.print_progress=false; p.print_timestamps=false; p.print_special=false;
 p.language=language.empty()?"auto":language.c_str();
 int rc=whisper_full(ctx,p,samples.data(),(int)samples.size()); std::string out;
 if(rc==0){int count=whisper_full_n_segments(ctx); for(int i=0;i<count;i++){const char *part=whisper_full_get_segment_text(ctx,i); if(part) out+=part;}}
 else LOGE("whisper_full failed: %d",rc);
 whisper_free(ctx); if(rc!=0 || out.empty()) return nullptr; return env->NewStringUTF(out.c_str());
}