package com.betterbgu.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException

/** A successful HTTP response that cannot safely authorize replacing cached deadlines. */
internal class IncompleteDeadlineResponse : IOException(
    "Moodle returned incomplete deadline data. Cached items were kept.",
)

internal fun JsonObject.deadlineId(key: String): Long =
    (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: throw IncompleteDeadlineResponse()

/**
 * A warning about one course invalidates that course only. If its scope is unclear,
 * the entire response is unsafe. Never include server text in the exception.
 */
internal class DeadlineResponse(rawJson: String, field: String, requestedIds: List<Long>) {
    val rows: JsonArray
    val eligibleCourses: Set<Long>

    init {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw IncompleteDeadlineResponse()
        rows = root[field] as? JsonArray ?: throw IncompleteDeadlineResponse()
        val warnings = root["warnings"] ?: JsonArray(emptyList())
        if (warnings !is JsonArray) throw IncompleteDeadlineResponse()
        val eligible = requestedIds.toMutableSet()
        for (element in warnings) {
            val warning = element as? JsonObject ?: throw IncompleteDeadlineResponse()
            val item = (warning["item"] as? JsonPrimitive)?.content
            if (item != "course") throw IncompleteDeadlineResponse()
            val id = warning.deadlineId("itemid")
            if (id !in requestedIds) throw IncompleteDeadlineResponse()
            eligible.remove(id)
        }
        eligibleCourses = eligible
    }
}
