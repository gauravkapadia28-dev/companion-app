package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Models sometimes wrap JSON in prose or code fences; take the first parseable object. */
fun extractJsonObject(text: String): JsonObject? {
    var start = text.indexOf('{')
    while (start >= 0) {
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
                        val candidate = text.substring(start, i + 1)
                        runCatching { lenientJson.parseToJsonElement(candidate).jsonObject }.getOrNull()?.let { return it }
                        break
                    }
                }
            }
        }
        start = text.indexOf('{', start + 1)
    }
    return null
}

/** Like [extractJsonObject], for a reply that should be a JSON array (only if the array comes first). */
fun extractJsonArray(text: String): kotlinx.serialization.json.JsonArray? {
    val start = text.indexOf('[')
    if (start < 0) return null
    val obj = text.indexOf('{')
    if (obj in 0 until start) return null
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
            '[' -> depth++
            ']' -> {
                depth--
                if (depth == 0) {
                    return runCatching { lenientJson.parseToJsonElement(text.substring(start, i + 1)) as? kotlinx.serialization.json.JsonArray }.getOrNull()
                }
            }
        }
    }
    return null
}
