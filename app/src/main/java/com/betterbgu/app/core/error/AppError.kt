package com.betterbgu.app.core.error

enum class AppErrorKind {
    OFFLINE,
    TIMEOUT,
    RATE_LIMITED,
    AUTH_EXPIRED,
    INVALID_CREDENTIALS,
    TLS_ERROR,
    SERVER_ERROR,
    INCOMPLETE_DATA,
    MEDIA_UNSUPPORTED,
    DOWNLOAD_INTERRUPTED,
    NO_HANDLER_APP,
    STORAGE_ERROR,
    UNKNOWN,
}

enum class AppErrorTone {
    ERROR,
    WARNING,
}

enum class ErrorSource {
    MOODLE,
    GEZER,
    MOBITTI,
    PLAYER,
    DOWNLOAD,
    FILE,
    CALENDAR,
    GENERIC,
}

data class AppError(
    val kind: AppErrorKind,
    val message: String,
    val tone: AppErrorTone = AppErrorTone.ERROR,
    val isRetryable: Boolean = true,
    val needsCredentialUpdate: Boolean = false,
)
