#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cmath>
#include <cstdint>

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devson_vedinsta_nativeengine_NativeEngine_nativeFastDownscale(
        JNIEnv* env,
        jobject /* this */,
        jobject srcBitmap,
        jobject dstBitmap) {
    if (srcBitmap == nullptr || dstBitmap == nullptr) {
        return JNI_FALSE;
    }

    AndroidBitmapInfo srcInfo {};
    AndroidBitmapInfo dstInfo {};
    if (AndroidBitmap_getInfo(env, srcBitmap, &srcInfo) != ANDROID_BITMAP_RESULT_SUCCESS ||
        AndroidBitmap_getInfo(env, dstBitmap, &dstInfo) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }

    if (srcInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        dstInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        srcInfo.width == 0 || srcInfo.height == 0 ||
        dstInfo.width == 0 || dstInfo.height == 0) {
        return JNI_FALSE;
    }

    void* srcRaw = nullptr;
    void* dstRaw = nullptr;
    if (AndroidBitmap_lockPixels(env, srcBitmap, &srcRaw) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }
    if (AndroidBitmap_lockPixels(env, dstBitmap, &dstRaw) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, srcBitmap);
        return JNI_FALSE;
    }

    const auto* srcBytes = static_cast<const uint8_t*>(srcRaw);
    auto* dstBytes = static_cast<uint8_t*>(dstRaw);

    const uint32_t srcW = srcInfo.width;
    const uint32_t srcH = srcInfo.height;
    const uint32_t dstW = dstInfo.width;
    const uint32_t dstH = dstInfo.height;

    const float scaleX = static_cast<float>(srcW) / static_cast<float>(dstW);
    const float scaleY = static_cast<float>(srcH) / static_cast<float>(dstH);

    // Bilinear box filtering over each destination pixel's source footprint.
    for (uint32_t dy = 0; dy < dstH; ++dy) {
        const float fy0 = static_cast<float>(dy) * scaleY;
        const float fy1 = static_cast<float>(dy + 1) * scaleY;
        const uint32_t sy0 = std::min(srcH - 1, static_cast<uint32_t>(std::floor(fy0)));
        const uint32_t sy1 = std::min(srcH, std::max(sy0 + 1, static_cast<uint32_t>(std::ceil(fy1))));

        auto* dstRow = reinterpret_cast<uint32_t*>(dstBytes + static_cast<size_t>(dy) * dstInfo.stride);

        for (uint32_t dx = 0; dx < dstW; ++dx) {
            const float fx0 = static_cast<float>(dx) * scaleX;
            const float fx1 = static_cast<float>(dx + 1) * scaleX;
            const uint32_t sx0 = std::min(srcW - 1, static_cast<uint32_t>(std::floor(fx0)));
            const uint32_t sx1 = std::min(srcW, std::max(sx0 + 1, static_cast<uint32_t>(std::ceil(fx1))));

            uint32_t sumR = 0;
            uint32_t sumG = 0;
            uint32_t sumB = 0;
            uint32_t sumA = 0;
            uint32_t count = 0;

            for (uint32_t sy = sy0; sy < sy1; ++sy) {
                const auto* srcRow = reinterpret_cast<const uint32_t*>(
                    srcBytes + static_cast<size_t>(sy) * srcInfo.stride
                );
                for (uint32_t sx = sx0; sx < sx1; ++sx) {
                    const uint32_t px = srcRow[sx];
                    sumR += px & 0xFFU;
                    sumG += (px >> 8) & 0xFFU;
                    sumB += (px >> 16) & 0xFFU;
                    sumA += (px >> 24) & 0xFFU;
                    ++count;
                }
            }

            if (count == 0) {
                dstRow[dx] = 0U;
            } else {
                const uint32_t r = sumR / count;
                const uint32_t g = sumG / count;
                const uint32_t b = sumB / count;
                const uint32_t a = sumA / count;
                dstRow[dx] = r | (g << 8) | (b << 16) | (a << 24);
            }
        }
    }

    AndroidBitmap_unlockPixels(env, dstBitmap);
    AndroidBitmap_unlockPixels(env, srcBitmap);
    return JNI_TRUE;
}
