#include <jni.h>
#include <android/log.h>

extern "C" JNIEXPORT jstring JNICALL
Java_com_devson_vedinsta_nativeengine_NativeEngine_nativePing(
        JNIEnv* env,
        jobject /* this */) {
    return env->NewStringUTF("vedinsta_native_ready");
}
