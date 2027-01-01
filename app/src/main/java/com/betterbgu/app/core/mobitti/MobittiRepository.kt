package com.betterbgu.app.core.mobitti

import androidx.room.withTransaction
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.database.MobittiMessageEntity
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.mobitti.MobittiClient
import com.betterbgu.app.core.network.mobitti.ParsedMobittiExam
import com.betterbgu.app.core.network.mobitti.ParsedMobittiMessage
import kotlinx.coroutines.flow.Flow

/**
 * Room-backed repository for MyBGU / Mobitti exam hours & rooms (`getExamsList`)
 * and private student inbox announcements (`getClientMessages`, strictly `onlyInFeed=false`).
 *
 * Strictly read-only toward Mobitti — local read flags are stored only in Room.
 */
class MobittiRepository(
    private val database: AppDatabase,
    private val mobittiClient: MobittiClient,
) {
    private val dao = database.mobittiDao()

    fun observeExams(): Flow<List<MobittiExamEntity>> = dao.observeAllExams()

    fun observePrivateMessages(): Flow<List<MobittiMessageEntity>> = dao.observeAllMessages()

    fun observePrivateMessage(messageId: String): Flow<MobittiMessageEntity?> =
        dao.observeMessageById(messageId)

    fun observeUnreadPrivateMessagesCount(): Flow<Int> = dao.observeUnreadMessagesCount()

    suspend fun syncExams(): Result<Int> = runCatchingCancellable {
        val parsed = mobittiClient.fetchExamsList()
        val now = System.currentTimeMillis()
        val entities = parsed.map { it.toEntity(now) }
        database.withTransaction {
            dao.clearExams()
            if (entities.isNotEmpty()) {
                dao.upsertAllExams(entities)
            }
        }
        entities.size
    }

    suspend fun syncPrivateMessages(): Result<Int> = runCatchingCancellable {
        val parsed = mobittiClient.fetchAllPrivateMessages()
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existingById = dao.getAllMessagesOnce().associateBy { it.messageId }
            val entities = parsed.map { item ->
                val existing = existingById[item.messageId]
                item.toEntity(
                    now = now,
                    // Preserve local read state for already-known messages; for brand-new rows
                    // respect server's initial read flag so historical read inbox items don't flood unread counts.
                    isRead = existing?.isRead ?: item.readByUserOnServer,
                )
            }
            if (entities.isEmpty()) {
                dao.clearMessages()
            } else {
                dao.upsertAllMessages(entities)
                dao.deleteMissingMessages(entities.map { it.messageId })
            }
        }
        parsed.size
    }

    suspend fun markMessageRead(messageId: String) {
        if (messageId.isBlank()) return
        dao.markMessageRead(messageId)
    }

    suspend fun markAllMessagesRead() {
        dao.markAllMessagesRead()
    }

    private fun ParsedMobittiExam.toEntity(now: Long): MobittiExamEntity = MobittiExamEntity(
        id = stableId,
        externalId = externalId,
        courseName = courseName,
        term = term,
        examType = examType,
        dateText = dateText,
        examDateEpochDay = examDateEpochDay,
        startTime = startTime,
        endTime = endTime,
        room = room,
        roomRaw = roomRaw,
        building = building,
        campus = campus,
        lastUpdatedText = lastUpdatedText,
        registeredToExam = registeredToExam,
        lastSyncedAt = now,
    )

    private fun ParsedMobittiMessage.toEntity(
        now: Long,
        isRead: Boolean,
    ): MobittiMessageEntity = MobittiMessageEntity(
        messageId = messageId,
        sender = sender,
        title = title,
        timeText = timeText,
        sentAtEpochMs = sentAtEpochMs,
        fieldsJson = fieldsJson,
        bodyHtml = bodyHtml,
        bodyPreview = bodyPreview,
        isMobittiMessage = isMobittiMessage,
        isAcademicMessage = isAcademicMessage,
        isPinned = isPinned,
        isRead = isRead,
        lastSyncedAt = now,
    )
}
