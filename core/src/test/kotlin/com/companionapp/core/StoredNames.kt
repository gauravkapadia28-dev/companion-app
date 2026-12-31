package com.companionapp.core

import java.io.File

/** The names of everything the app stores, read from its own source, for checking them against the data inventory. */
internal object StoredNames {
    val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    private class Source(val path: String, val text: String)

    private fun sources() = listOf("core/src/main/kotlin", "app/src/main/java").flatMap { dir ->
        File(root, dir).walkTopDown().filter { it.extension == "kt" }.map { Source(it.name, it.readText()) }.toList()
    }

    private val CONST = Regex("""\bconst val (\w+)(?:: String)? = ("[^"\n]*"|[\w.]+)""")
    private const val RECEIVER = """(?:\b(?:store|s|to|from|staged|target|base|backing|db)|[sS]tore)"""
    private val KV = Regex("""$RECEIVER\??\.(?:get|put|nextId|kvKeys|deleteKvPrefix)\(\s*("[^"\n]*"|[\w.]+)""")
    private val RECORD = Regex("""$RECEIVER\??\.(?:putRecord|record|records)\(\s*("[^"\n]*"|[\w.]+)""")
    /** A key put together by a function of its own, such as `private fun recallKey(id: Long) = "recall.${'$'}id"`. */
    private val KEY_FUNCTION = Regex("""fun \w*(?:[kK]ey|[pP]refix)\w*\([^)]*\)[^=\n]*= ("[^"\n]*"|\w+)""")
    private val STORED_CONST = Regex("""K_\w+|KIND|KEY|KEY_\w+|\w*PREFIX|\w*NEXT""")

    /**
     * Names that are arguments of a helper which passes them on: the constants its callers use are found by their own
     * declarations. A new one here has to be a parameter, never a stored name.
     */
    private val PASSED_ON = setOf("key", "kind", "k", "it", "prefix", "counterKey", "legacyKey", "at.first", "key.first",
        "it.kind", "snap.kind", "before")

    /** Constants that look like stored names and aren't. */
    val NOT_STORED = setOf(
        "Notifier.kt:KEY_REPLY", "CardMigration.kt:LEGACY_APPEARANCE_PREFIX", "CardMigration.kt:APPEARANCE_PREFIX",
        "OptionRules.kt:LEGACY_PREFIX", "Homes.kt:PREFIX", "ProfileDetails.kt:FIELD_PREFIX", "ProfileDetails.kt:ENTRY_PREFIX",
        "BondHistory.kt:PREFIX", "Interests.kt:PREFIX", "LinkReturn.kt:ID_PREFIX", "CompanionImages.kt:PREFIX", "LinkV2.kt:URI_PREFIX",
        "CompanionShare.kt:KEYSTORE_ALIAS_PREFIX", "Notices.kt:FAILED_PREFIX", "Notices.kt:CAP_PREFIX",
        // Names in the phone's key safe, listed in the inventory with the keys.
        "ProviderRoles.kt:FIRST_KEY", "ProviderRoles.kt:SEARCH_KEY",
    )

    class Found(val kv: Set<String>, val records: Set<String>, val unknown: List<String>)

    fun find(): Found {
        val all = sources()
        val consts = all.associate { s -> s.path to CONST.findAll(s.text).groupBy({ it.groupValues[1] }, { it.groupValues[2] }) }

        fun literal(expr: String, path: String, depth: Int = 0): List<String> {
            if (depth > 5) return emptyList()
            if (expr.startsWith("\"")) {
                val inner = expr.trim('"')
                val lead = Regex("""^\$\{?(\w+)}?""").find(inner)
                if (lead == null) return listOf(inner.substringBefore('$'))
                return literal(lead.groupValues[1], path, depth + 1).map { (it + inner.substring(lead.range.last + 1)).substringBefore('$') }
            }
            val name = expr.substringAfterLast('.')
            val owner = expr.substringBeforeLast('.', "").substringAfterLast('.')
            val files = when {
                owner.isNotEmpty() -> all.filter { Regex("""\b(?:object|class) $owner\b""").containsMatchIn(it.text) }.map { it.path }
                consts[path]?.containsKey(name) == true -> listOf(path)
                else -> consts.keys.toList()
            }
            return files.flatMap { f -> consts[f]?.get(name).orEmpty().flatMap { literal(it, f, depth + 1) } }.distinct()
        }

        val kv = sortedSetOf<String>()
        val records = sortedSetOf<String>()
        val unknown = mutableListOf<String>()
        for (s in all) {
            fun add(found: MatchResult, into: MutableSet<String>) {
                val expr = found.groupValues[1]
                if (expr in PASSED_ON || expr.trim('"').startsWith("\$prefix")) return
                // A call to a key function, whose own text is read below.
                if (s.text.getOrNull(found.range.last + 1) == '(') return
                val names = literal(expr, s.path)
                if (names.isEmpty()) unknown += "${s.path}: $expr" else into += names
            }
            KV.findAll(s.text).forEach { add(it, kv) }
            RECORD.findAll(s.text).forEach { add(it, records) }
            KEY_FUNCTION.findAll(s.text).forEach { m ->
                kv += literal(m.groupValues[1], s.path).filter { '.' in it }
            }
        }
        // A stored name can reach the store through a helper, so the constants count by themselves.
        for ((path, named) in consts) for (name in named.keys) if (STORED_CONST.matches(name) && "$path:$name" !in NOT_STORED) {
            for (value in literal(name, path)) if (value !in kv && value !in records) {
                if (name.startsWith("K_") || name == "KIND") records += value else kv += value
            }
        }
        return Found(kv, records, unknown)
    }
}
