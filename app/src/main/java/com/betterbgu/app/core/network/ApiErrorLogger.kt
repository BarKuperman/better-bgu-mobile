package com.betterbgu.app.core.network

import com.betterbgu.app.core.database.ApiErrorLogDao
import com.betterbgu.app.core.database.ApiErrorLogEntity
import kotlinx.coroutines.flow.Flow

interface ApiErrorSink {
    suspend fun record(
        endpoint: String,
        httpStatus: Int?,
        errorCode: String?,
        errorMessage: String,
        requestSummary: String = "",
        responseSnippet: String? = null,
        usedFallback: Boolean = false,
    )
}

class RoomApiErrorLogger(
    private val dao: ApiErrorLogDao,
) : ApiErrorSink {

    fun observeLogs(): Flow<List<ApiErrorLogEntity>> = dao.observeLogs()

    fun observeCount(): Flow<Int> = dao.observeCount()

    override suspend fun record(
        endpoint: String,
        httpStatus: Int?,
        errorCode: String?,
        errorMessage: String,
        requestSummary: String,
        responseSnippet: String?,
        usedFallback: Boolean,
    ) {
        runCatching {
            dao.insertAndPrune(
                ApiErrorLogEntity(
                    timestampMs = System.currentTimeMillis(),
                    endpoint = LogRedactor.redact(endpoint, maxLength = 120),
                    httpStatus = httpStatus,
                    errorCode = errorCode?.let { LogRedactor.redact(it, maxLength = 80) },
                    errorMessage = LogRedactor.redact(errorMessage, maxLength = 300),
                    requestSummary = LogRedactor.redact(requestSummary, maxLength = 250),
                    responseSnippet = responseSnippet?.let { LogRedactor.redact(it, maxLength = 500) },
                    usedFallback = usedFallback,
                ),
            )
        }
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
