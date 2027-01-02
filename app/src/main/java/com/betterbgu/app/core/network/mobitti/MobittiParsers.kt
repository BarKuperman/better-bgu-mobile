package com.betterbgu.app.core.network.mobitti

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class MobittiAuthException(
    override val message: String,
    val isInvalidCredentials: Boolean = false,
    val isAuthPaused: Boolean = false,
    val isSessionExpired: Boolean = false,
    val errorCode: String = "",
    val developerMessage: String = "",
) : IOException(message)

class MobittiApiException(
    override val message: String,
    val errorCode: String = "",
    val httpCode: Int = 0,
    val developerMessage: String = "",
) : IOException(message)

object MobittiConstants {
    const val DEFAULT_BASE_URL = "https://www.mobitti.com"
    const val SUPER_CLUB_ID = 56
    const val STUDENT_CLUB_ID = 256
    const val STUDENT_ROLE_ID = 1
    const val MESSAGES_MODULE_ID = 646
    const val API_VERSION = 44
    const val APP_VERSION = "2.3.6"
    const val APP_BUILD_NUMBER = "41"
    const val UNASSIGNED_ROOM_MARKER = "טרם נקבע מקום"
    const val ERROR_SESSION_EXPIRED = "er1004"
    val SESSION_EXPIRED_ERROR_CODES = setOf("1008", "er1008", "1022", "er1022", "er1004", "350")
    const val RET_CODE_SUCCESS = 0
    const val RET_CODE_INVALID_CREDENTIALS = 13
    const val RET_CODE_INVALID_CLUB = 212
    const val RET_CODE_EXPIRED_TOKEN = 350
}

/**
 * Pure-JVM XML builder for `RashimAppSrv` requests.
 * Strictly XML-escapes user credentials so passwords containing `&`, `<`, `>`, `"`, or `'`
 * never corrupt the XML envelope or inject tags.
 */
object MobittiXmlBuilder {

    fun escapeXml(raw: String): String {
        if (raw.isEmpty()) return ""
        val out = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    fun buildLoginRequestXml(
        username: String,
        password: String,
        deviceId: String,
        usingStoredCredentials: Boolean,
    ): String {
        val escapedUser = escapeXml(username.trim())
        val escapedPass = escapeXml(password)
        val escapedDeviceId = escapeXml(deviceId.trim())
        return buildString {
            append("""<?xml version="1.0"?>""")
            append("<app>")
            append("<req>203</req>")
            append("<club>${MobittiConstants.SUPER_CLUB_ID}</club>")
            append("<api_version>${MobittiConstants.API_VERSION}</api_version>")
            append("<m_model>Android</m_model>")
            append("<m_version>14</m_version>")
            append("<osVersion>android</osVersion>")
            append("<device_type>android</device_type>")
            append("<device_id>$escapedDeviceId</device_id>")
            append("<appVersion>${MobittiConstants.APP_VERSION}</appVersion>")
            append("<appBuildNumber>${MobittiConstants.APP_BUILD_NUMBER}</appBuildNumber>")
            append("<role_id>${MobittiConstants.STUDENT_ROLE_ID}</role_id>")
            append("<login_name>$escapedUser</login_name>")
            append("<pass>$escapedPass</pass>")
            append("<usingStoredCredentials>$usingStoredCredentials</usingStoredCredentials>")
            append("<isPincodeEnabled>false</isPincodeEnabled>")
            append("</app>")
        }
    }
}

data class MobittiLoginResponse(
    val retCode: Int,
    val errorText: String,
    val token: String,
    val studentName: String,
    val userId: String,
    val reloginTimeoutMinutes: Int,
    val clubId: Int,
)

data class ParsedMobittiExam(
    val stableId: String,
    val externalId: String,
    val courseName: String,
    val term: String,
    val examType: String,
    val dateText: String,
    val examDateEpochDay: Long?,
    val startTime: String?,
    val endTime: String?,
    val room: String?,
    val roomRaw: String,
    val building: String?,
    val campus: String?,
    val lastUpdatedText: String,
    val registeredToExam: Boolean,
) {
    val isRoomAssigned: Boolean
        get() = !room.isNullOrBlank() || !building.isNullOrBlank()
}

@Serializable
data class ParsedMobittiMessageField(
    val id: String = "",
    val type: String = "text",
    val data: String = "",
    val desc: String = "",
    val order: Int = 0,
    val imageLink: String = "",
)

data class ParsedMobittiMessage(
    val messageId: String,
    val sender: String,
    val title: String,
    val timeText: String,
    val sentAtEpochMs: Long,
    val fields: List<ParsedMobittiMessageField>,
    val fieldsJson: String,
    val bodyHtml: String,
    val bodyPreview: String,
    val isMobittiMessage: Boolean,
    @SerialName("acdemicMessage")
    val isAcademicMessage: Boolean,
    val isPinned: Boolean,
    val readByUserOnServer: Boolean,
    val idToDelete: String?,
)

data class ParsedMobittiMessagesPage(
    val messages: List<ParsedMobittiMessage>,
    val endOfSearch: Boolean,
    val nextOffset: Int,
)

/**
 * Pure-JVM XML and JSON parsers for Mobitti (`RashimAppSrv` and `MobittiController/1.0`).
 */
object MobittiParsers {

    private val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val DATE_DMY_REGEX = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})$""")
    private val TIME_HM_REGEX = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""")
    private val MESSAGE_TIME_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?$""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseLoginResponse(xml: String): MobittiLoginResponse {
        val trimmed = xml.trim()
        if (trimmed.isEmpty()) {
            throw MobittiApiException("Empty login response from MyBGU.")
        }
        val doc = Jsoup.parse(trimmed, "", Parser.xmlParser())
        val resultNode = doc.selectFirst("app > result") ?: doc.selectFirst("result")
            ?: throw MobittiApiException("Unexpected login response format from MyBGU.")

        val retCodeText = resultNode.selectFirst("ret_code")?.text()?.trim().orEmpty()
        val retCode = retCodeText.toIntOrNull()
            ?: throw MobittiApiException("Invalid status code in MyBGU login response.")
        val errorText = resultNode.selectFirst("text")?.text()?.trim().orEmpty()

        val dataNode = doc.selectFirst("app > data") ?: doc.selectFirst("data")
        val token = dataNode?.selectFirst("id")?.text()?.trim().orEmpty()
        val studentName = dataNode?.selectFirst("name")?.text()?.trim().orEmpty()
        val userId = dataNode?.selectFirst("user_id")?.text()?.trim().orEmpty()
        val reloginTimeout = dataNode?.selectFirst("relogin_timeout")?.text()?.trim()?.toIntOrNull() ?: 15
        val clubId = dataNode?.selectFirst("club_id")?.text()?.trim()?.toIntOrNull()
            ?: MobittiConstants.STUDENT_CLUB_ID

        return MobittiLoginResponse(
            retCode = retCode,
            errorText = errorText,
            token = token,
            studentName = studentName,
            userId = userId,
            reloginTimeoutMinutes = reloginTimeout,
            clubId = clubId,
        )
    }

    fun parseExamsListResponse(body: String): List<ParsedMobittiExam> {
        val root = parseEnvelopeAndCheckStatus(body)
        val dataArray = root["data"] as? JsonArray ?: return emptyList()

        val seenKeys = HashMap<String, Int>()
        val results = ArrayList<ParsedMobittiExam>(dataArray.size)
        for (element in dataArray) {
            val obj = element as? JsonObject ?: continue
            val courseName = obj.optString("name").trim()
            val dateText = obj.optString("date").trim()
            if (courseName.isEmpty() && dateText.isEmpty()) continue

            val externalId = obj.optString("id").trim()
            val term = normalizeTerm(obj.optString("term"))
            val examType = obj.optString("type").trim()
            val epochDay = parseDmyDateToEpochDay(dateText)
            val startTime = normalizeTime(obj.optString("startTime"))
            val endTime = normalizeTime(obj.optString("endTime"))
            val roomRaw = obj.optString("room").trim()
            val room = normalizeLocationPart(roomRaw)
            val building = normalizeLocationPart(obj.optString("building"))
            val campus = normalizeLocationPart(obj.optString("campus"))
            val lastUpdatedDate = obj.optString("lastUpdatedDate").trim()
            val lastUpdatedTime = obj.optString("lastUpdatedTime").trim()
            val lastUpdatedText = listOf(lastUpdatedDate, lastUpdatedTime)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            val registeredToExam = obj.optBoolean("registeredToExam", default = false)

            val baseKey = buildExamStableKey(
                courseName = courseName,
                term = term,
                dateText = dateText,
                startTime = startTime,
            )
            val occurrence = (seenKeys[baseKey] ?: 0) + 1
            seenKeys[baseKey] = occurrence
            val stableId = if (occurrence == 1) baseKey else "${baseKey}_$occurrence"

            results += ParsedMobittiExam(
                stableId = stableId,
                externalId = externalId,
                courseName = courseName,
                term = term,
                examType = examType,
                dateText = dateText,
                examDateEpochDay = epochDay,
                startTime = startTime,
                endTime = endTime,
                room = room,
                roomRaw = roomRaw,
                building = building,
                campus = campus,
                lastUpdatedText = lastUpdatedText,
                registeredToExam = registeredToExam,
            )
        }
        return results
    }

    fun parseClientMessagesResponse(body: String): ParsedMobittiMessagesPage {
        val root = parseEnvelopeAndCheckStatus(body)
        val dataArray = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val messages = ArrayList<ParsedMobittiMessage>(dataArray.size)

        for (element in dataArray) {
            val obj = element as? JsonObject ?: continue
            val messageId = obj.optString("messageId").trim()
            if (messageId.isEmpty()) continue

            val sender = obj.optString("sender").trim()
            val title = obj.optString("title").trim()
            val topHtmlContent = obj.optString("htmlContent").trim().takeIf { it.isNotEmpty() }
            val timeText = obj.optString("time").trim()
            val sentAtEpochMs = parseMessageTimestampMs(timeText)
            val fields = parseMessageFields(obj["fields"] as? JsonArray)

            val textHtmlParts = fields
                .filter { it.type == "text" && it.data.isNotBlank() }
                .map { it.data.trim() }

            val bodyHtml = when {
                textHtmlParts.isNotEmpty() -> textHtmlParts.joinToString("\n")
                !topHtmlContent.isNullOrBlank() -> topHtmlContent
                else -> ""
            }

            val strippedPreview = if (bodyHtml.isNotBlank()) {
                Jsoup.parse(bodyHtml).text().replace(WHITESPACE_REGEX, " ").trim()
            } else {
                ""
            }
            val effectiveTitle = title.ifBlank {
                strippedPreview.take(120).ifBlank { sender.ifBlank { "הודעה" } }
            }
            val bodyPreview = strippedPreview.ifBlank { title }

            messages += ParsedMobittiMessage(
                messageId = messageId,
                sender = sender,
                title = effectiveTitle,
                timeText = timeText,
                sentAtEpochMs = sentAtEpochMs,
                fields = fields,
                fieldsJson = encodeFieldsJson(fields),
                bodyHtml = bodyHtml,
                bodyPreview = bodyPreview,
                isMobittiMessage = obj.optBoolean("mobittiMessage", default = true),
                // Upstream Mobitti JSON intentionally spells this key "acdemicMessage"
                isAcademicMessage = obj.optBoolean("acdemicMessage", default = false),
                isPinned = obj.optBoolean("pinToTop", default = false),
                readByUserOnServer = obj.optBoolean("readByUser", default = false),
                idToDelete = obj.optString("idToDelete").trim().takeIf { it.isNotEmpty() },
            )
        }

        val offsetObj = root["offset"] as? JsonObject
        val endOfSearch = offsetObj?.optBoolean("endOfSearch", default = true) ?: true
        val currentOffset = offsetObj?.optInt("currentOffset", default = messages.size) ?: messages.size

        return ParsedMobittiMessagesPage(
            messages = messages,
            endOfSearch = endOfSearch,
            nextOffset = currentOffset,
        )
    }

    fun encodeFieldsJson(fields: List<ParsedMobittiMessageField>): String {
        return json.encodeToString(fields)
    }

    fun decodeFieldsJson(raw: String?): List<ParsedMobittiMessageField> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ParsedMobittiMessageField>>(raw)
        }.getOrDefault(emptyList())
    }

    fun parseDmyDateToEpochDay(raw: String): Long? {
        val match = DATE_DMY_REGEX.matchEntire(raw.trim()) ?: return null
        val day = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val year = match.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(year, month, day).toEpochDay() }.getOrNull()
    }

    fun normalizeTime(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = TIME_HM_REGEX.matchEntire(trimmed) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return String.format(Locale.US, "%02d:%02d", hour, minute)
    }

    fun normalizeLocationPart(raw: String?): String? {
        val trimmed = raw?.trim()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed == MobittiConstants.UNASSIGNED_ROOM_MARKER) return null
        if (trimmed == "-" || trimmed == "--") return null
        return trimmed
    }

    fun normalizeTerm(raw: String?): String {
        val trimmed = raw?.trim()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .replace('׳', '\'')
            .replace('’', '\'')
            .replace('`', '\'')
    }

    fun parseMessageTimestampMs(raw: String): Long {
        val match = MESSAGE_TIME_REGEX.matchEntire(raw.trim()) ?: return 0L
        val year = match.groupValues[1].toIntOrNull() ?: return 0L
        val month = match.groupValues[2].toIntOrNull() ?: return 0L
        val day = match.groupValues[3].toIntOrNull() ?: return 0L
        val hour = match.groupValues[4].toIntOrNull() ?: return 0L
        val minute = match.groupValues[5].toIntOrNull() ?: return 0L
        val second = match.groupValues[6].toIntOrNull() ?: 0
        return runCatching {
            LocalDateTime.of(year, month, day, hour, minute, second)
                .atZone(ISRAEL_ZONE)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)
    }

    private fun parseMessageFields(array: JsonArray?): List<ParsedMobittiMessageField> {
        if (array == null || array.isEmpty()) return emptyList()
        val parsed = ArrayList<ParsedMobittiMessageField>(array.size)
        for ((index, element) in array.withIndex()) {
            val obj = element as? JsonObject ?: continue
            val type = obj.optString("type").trim().lowercase(Locale.ROOT).ifEmpty { "text" }
            val id = obj.optString("id").trim()
            val desc = obj.optString("desc").trim()
            val order = obj.optInt("order", default = index + 1)
            val imageLink = sanitizeHttpsOrHttpUrl(obj.optString("imageLink"))
            val rawData = obj.optString("data").trim()

            val effectiveData = when (type) {
                "text" -> rawData.ifBlank { extractLocalizedMessage(obj["messageLangsData"] as? JsonArray) }
                "image", "video" -> sanitizeHttpsUrl(rawData)
                else -> rawData
            }
            if (effectiveData.isBlank()) continue

            parsed += ParsedMobittiMessageField(
                id = id,
                type = type,
                data = effectiveData,
                desc = desc,
                order = order,
                imageLink = imageLink,
            )
        }
        return parsed.sortedWith(compareBy<ParsedMobittiMessageField> { it.order }.thenBy { it.id })
    }

    private fun extractLocalizedMessage(langsArray: JsonArray?): String {
        if (langsArray == null || langsArray.isEmpty()) return ""
        var firstNonBlank = ""
        for (item in langsArray) {
            val obj = item as? JsonObject ?: continue
            val msg = obj.optString("message").trim()
            if (msg.isEmpty()) continue
            val lang = obj.optString("lang").trim().lowercase(Locale.ROOT)
            if (lang == "he") return msg
            if (firstNonBlank.isEmpty()) firstNonBlank = msg
        }
        return firstNonBlank
    }

    private fun sanitizeHttpsUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else ""
    }

    private fun sanitizeHttpsOrHttpUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            trimmed
        } else {
            ""
        }
    }

    fun checkEnvelopeStatus(body: String) {
        parseEnvelopeAndCheckStatus(body)
    }

    fun isSessionExpiredStatus(
        errorCode: String,
        errorMessage: String = "",
        developerMessage: String = "",
    ): Boolean {
        val code = errorCode.trim().lowercase(Locale.ROOT)
        if (code in MobittiConstants.SESSION_EXPIRED_ERROR_CODES) return true
        val combined = "$errorMessage $developerMessage".lowercase(Locale.ROOT)
        return combined.contains("session expired") ||
            combined.contains("expired session") ||
            combined.contains("token expired") ||
            combined.contains("invalid token") ||
            combined.contains("not logged in") ||
            combined.contains("פג תוקף")
    }

    private fun parseEnvelopeAndCheckStatus(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            throw MobittiApiException("Empty response from MyBGU.")
        }
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }
            .getOrElse { err ->
                throw MobittiApiException("Unexpected response format from MyBGU: ${err.message}")
            }

        val statusObj = root["status"] as? JsonObject
        val errorCode = statusObj?.optString("errorCode").orEmpty().trim()
        val errorMsg = statusObj?.optString("errorMessage").orEmpty().trim()
        val devMsg = statusObj?.optString("developerErrorMessage").orEmpty().trim()
        if (errorCode.isNotEmpty() || isSessionExpiredStatus("", errorMsg, devMsg)) {
            if (isSessionExpiredStatus(errorCode, errorMsg, devMsg)) {
                throw MobittiAuthException(
                    message = errorMsg.ifBlank { "MyBGU session expired." },
                    isSessionExpired = true,
                    errorCode = errorCode,
                    developerMessage = devMsg,
                )
            }
            throw MobittiApiException(
                message = errorMsg.ifBlank { "MyBGU request failed ($errorCode)." },
                errorCode = errorCode,
                developerMessage = devMsg,
            )
        }
        return root
    }

    private fun buildExamStableKey(
        courseName: String,
        term: String,
        dateText: String,
        startTime: String?,
    ): String {
        val canonical = listOf(
            courseName.lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, " ").trim(),
            term.lowercase(Locale.ROOT).trim(),
            dateText.trim(),
            startTime.orEmpty().trim(),
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return "mobitti_exam_$digest"
    }

    private fun JsonObject.optString(key: String): String {
        val element: JsonElement = this[key] ?: return ""
        if (element is JsonNull) return ""
        return (element as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean {
        val element: JsonElement = this[key] ?: return default
        if (element is JsonNull) return default
        val prim = element as? JsonPrimitive ?: return default
        return prim.booleanOrNull
            ?: when (prim.contentOrNull?.trim()?.lowercase(Locale.ROOT)) {
                "true", "1" -> true
                "false", "0" -> false
                else -> default
            }
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val element: JsonElement = this[key] ?: return default
        if (element is JsonNull) return default
        return (element as? JsonPrimitive)?.intOrNull ?: default
    }
}
