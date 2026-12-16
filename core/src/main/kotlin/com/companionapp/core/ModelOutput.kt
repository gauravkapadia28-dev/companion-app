package com.companionapp.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** An explicit empty array is a valid result; missing arrays and malformed entries aren't. */
internal fun JsonObject.modelObjects(field: String, valid: (JsonObject) -> Boolean): List<JsonObject> {
    val array = checkNotNull(this[field] as? JsonArray) { "Missing or invalid $field array" }
    return array.map { element ->
        val item = checkNotNull(element as? JsonObject) { "Invalid entry in $field" }
        check(valid(item)) { "Invalid entry in $field" }
        item
    }
}
