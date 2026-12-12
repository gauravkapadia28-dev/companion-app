package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Models sometimes wrap JSON in prose or code fences; take the first balanced object. */
fun extractJsonObject(text: String): JsonObject? {
    val start = text.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var inString = false
    var escape = false
    for (i in start until text.length) {
        val c = text[i]
        if (inString) {
            when {
                escape -> escape = false
                c == '\\' -> escape = true
                c == '"' -> inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) {
                    return runCatching { lenientJson.parseToJsonElement(text.substring(start, i + 1)).jsonObject }.getOrNull()
                }
            }
        }
    }
    return null
}
