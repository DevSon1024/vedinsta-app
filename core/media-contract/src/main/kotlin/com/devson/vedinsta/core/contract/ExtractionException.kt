package com.devson.vedinsta.core.contract

/**
 * Standardized extraction failure hierarchy shared across all platform modules.
 */
sealed class ExtractionException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    class UnsupportedUrl(url: String) :
        ExtractionException("Unsupported URL: $url")

    class PrivateOrUnavailable(
        val platform: MediaPlatform,
        message: String
    ) : ExtractionException(message)

    class AuthRequired(
        val platform: MediaPlatform,
        message: String
    ) : ExtractionException(message)

    class RateLimited(
        val platform: MediaPlatform,
        message: String
    ) : ExtractionException(message)

    class NetworkError(
        message: String,
        cause: Throwable? = null
    ) : ExtractionException(message, cause)
}
