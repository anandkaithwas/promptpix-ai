#include <jni.h>

#include <exception>
#include <new>
#include <string>
#include <vector>

#include "diffusion.h"

namespace {

std::vector<uint8_t> bytes(JNIEnv* env, jbyteArray array) {
    std::vector<uint8_t> out(env->GetArrayLength(array));
    env->GetByteArrayRegion(array, 0, jsize(out.size()), reinterpret_cast<jbyte*>(out.data()));
    return out;
}

// Text crosses as UTF-8 bytes: JNI's own string encoding breaks emoji.
std::string text(JNIEnv* env, jbyteArray array) {
    const auto b = bytes(env, array);
    return std::string(b.begin(), b.end());
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_promptpix_ai_NativeDiffusion_nativeGenerate(
    JNIEnv* env, jobject, jbyteArray model, jbyteArray taesd, jbyteArray prompt, jbyteArray negative,
    jbyteArray rgb, jint width, jint height, jint steps, jfloat strength, jlong seed, jint threads, jobject listener) {
    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    jmethodID on_progress = env->GetMethodID(env->GetObjectClass(listener), "onProgress", "(Ljava/lang/String;JJ)V");
    if (!on_progress) return nullptr;
    jobject global = env->NewGlobalRef(listener);

    std::string error;
    std::vector<uint8_t> image;
    try {
        aurix::Request request;
        request.model_path = text(env, model);
        request.taesd_path = text(env, taesd);
        request.prompt = text(env, prompt);
        request.negative_prompt = text(env, negative);
        request.rgb = bytes(env, rgb);
        request.width = width;
        request.height = height;
        request.steps = steps;
        request.strength = strength;
        request.seed = seed;
        request.threads = threads;

        // The engine may report progress from one of its own threads.
        image = aurix::generate(request, [&](const char* stage, int64_t done, int64_t total) {
            JNIEnv* current = nullptr;
            const bool attach = vm->GetEnv(reinterpret_cast<void**>(&current), JNI_VERSION_1_6) == JNI_EDETACHED;
            if (attach && vm->AttachCurrentThread(&current, nullptr) != JNI_OK) return;
            if (!current) return;
            jstring name = current->NewStringUTF(stage);
            current->CallVoidMethod(global, on_progress, name, jlong(done), jlong(total));
            if (current->ExceptionCheck()) current->ExceptionClear();
            current->DeleteLocalRef(name);
            if (attach) vm->DetachCurrentThread();
        }, error);
    } catch (const std::bad_alloc&) {
        error = "Not enough free memory. Close other apps and try again.";
    } catch (const std::exception& e) {
        error = e.what();
    }

    env->DeleteGlobalRef(global);
    if (image.empty()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.c_str());
        return nullptr;
    }
    jbyteArray out = env->NewByteArray(jsize(image.size()));
    if (out) env->SetByteArrayRegion(out, 0, jsize(image.size()), reinterpret_cast<const jbyte*>(image.data()));
    return out;
}

extern "C" JNIEXPORT void JNICALL Java_com_promptpix_ai_NativeDiffusion_nativeCancel(JNIEnv*, jobject) {
    aurix::cancel();
}
