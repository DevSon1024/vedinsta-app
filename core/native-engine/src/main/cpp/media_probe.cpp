#include <jni.h>
#include <media/NdkMediaExtractor.h>
#include <media/NdkMediaFormat.h>
#include <sys/stat.h>
#include <cstdint>
#include <cstring>
#include <limits>

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_devson_vedinsta_nativeengine_NativeEngine_nativeProbeVideo(
        JNIEnv* env,
        jobject /* this */,
        jint fd) {
    if (fd < 0) {
        return nullptr;
    }

    AMediaExtractor* extractor = AMediaExtractor_new();
    if (extractor == nullptr) {
        return nullptr;
    }

    off64_t length = std::numeric_limits<off64_t>::max();
    struct stat64 st {};
    if (fstat64(fd, &st) == 0 && st.st_size > 0) {
        length = static_cast<off64_t>(st.st_size);
    }

    if (AMediaExtractor_setDataSourceFd(extractor, fd, 0, length) != AMEDIA_OK) {
        AMediaExtractor_delete(extractor);
        return nullptr;
    }

    jlong resultValues[4] = {0L, 0L, 0L, 0L};
    bool foundVideoTrack = false;

    const size_t trackCount = AMediaExtractor_getTrackCount(extractor);
    for (size_t i = 0; i < trackCount; ++i) {
        AMediaFormat* format = AMediaExtractor_getTrackFormat(extractor, i);
        if (format == nullptr) {
            continue;
        }

        const char* mime = nullptr;
        if (AMediaFormat_getString(format, AMEDIAFORMAT_KEY_MIME, &mime) &&
            mime != nullptr &&
            std::strncmp(mime, "video/", 6) == 0) {
            int64_t durationUs = 0;
            int32_t width = 0;
            int32_t height = 0;
            int32_t bitrate = 0;

            AMediaFormat_getInt64(format, AMEDIAFORMAT_KEY_DURATION, &durationUs);
            AMediaFormat_getInt32(format, AMEDIAFORMAT_KEY_WIDTH, &width);
            AMediaFormat_getInt32(format, AMEDIAFORMAT_KEY_HEIGHT, &height);
            AMediaFormat_getInt32(format, AMEDIAFORMAT_KEY_BIT_RATE, &bitrate);

            resultValues[0] = static_cast<jlong>(durationUs > 0 ? durationUs / 1000LL : 0LL);
            resultValues[1] = static_cast<jlong>(width > 0 ? width : 0);
            resultValues[2] = static_cast<jlong>(height > 0 ? height : 0);
            resultValues[3] = static_cast<jlong>(bitrate > 0 ? bitrate : 0);

            foundVideoTrack = true;
            AMediaFormat_delete(format);
            break;
        }

        AMediaFormat_delete(format);
    }

    AMediaExtractor_delete(extractor);

    if (!foundVideoTrack) {
        return nullptr;
    }

    jlongArray out = env->NewLongArray(4);
    if (out != nullptr) {
        env->SetLongArrayRegion(out, 0, 4, resultValues);
    }
    return out;
}
