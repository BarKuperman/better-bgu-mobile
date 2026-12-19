package com.betterbgu.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException

/** A successful HTTP response that cannot safely authorize replacing cached deadlines. */
internal class IncompleteDeadlineResponse(
    val reasonCode: String = "unknown",
) : IOException(
    "Moodle returned incomplete deadline data. Cached items were kept.",
)

internal fun JsonObject.deadlineId(key: String, reasonCode: String = "invalid_id"): Long =
    (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        ?: throw IncompleteDeadlineResponse(reasonCode)

/**
 * A warning about one course invalidates that course only. For `mod_assign_get_assignments`,
 * Moodle 4.5 also emits `{"item":"module","itemid":<cmid>,"warningcode":"1"}` whenever a course
 * contains a hidden or availability-restricted assignment module, while still returning all
 * visible assignments in `courses[]`; those expected per-module access warnings are ignored when
 * [allowModuleAccessWarnings] is enabled. If any warning's scope is unclear, the entire response
 * is unsafe. Never include server text in the exception.
 */
internal class DeadlineResponse(
    rawJson: String,
    field: String,
    requestedIds: List<Long>,
    allowModuleAccessWarnings: Boolean = false,
) {
    val rows: JsonArray
    val eligibleCourses: Set<Long>

    init {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw IncompleteDeadlineResponse("invalid_json")
        rows = root[field] as? JsonArray ?: throw IncompleteDeadlineResponse("missing_array")
        val warnings = root["warnings"] ?: JsonArray(emptyList())
        if (warnings !is JsonArray) throw IncompleteDeadlineResponse("invalid_warnings")
        val eligible = requestedIds.toMutableSet()
        for (element in warnings) {
            val warning = element as? JsonObject ?: throw IncompleteDeadlineResponse("invalid_warning_entry")
            val item = (warning["item"] as? JsonPrimitive)?.content
            when {
                item == "course" -> {
                    val id = warning.deadlineId("itemid", "invalid_warning_itemid")
                    if (id !in requestedIds) throw IncompleteDeadlineResponse("unexpected_warning_course")
                    eligible.remove(id)
                }
                allowModuleAccessWarnings && item == "module" -> {
                    warning.deadlineId("itemid", "invalid_warning_itemid")
                    val warningCode = (warning["warningcode"] as? JsonPrimitive)?.content
                    if (warningCode != "1") {
                        throw IncompleteDeadlineResponse("unexpected_module_warning")
                    }
                }
                else -> throw IncompleteDeadlineResponse("unexpected_warning_item")
            }
        }
        eligibleCourses = eligible
    }
}
