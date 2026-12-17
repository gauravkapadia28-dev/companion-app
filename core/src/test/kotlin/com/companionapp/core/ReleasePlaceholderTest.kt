package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleasePlaceholderTest {
    private val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
    private val files = dir.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(dir).path.replace(File.separatorChar, '/') to it.readText() }
    private val tag = "behaviour-v" + files.getValue("VERSION").trim()

    @Test fun aReleaseAskingForAFieldThisAppDoesntFillIsRefused() {
        val sync = BehaviourSync(InMemoryStore(), { files[it] }, FixedClock(0)) { null }
        assertNull(sync.validate(files, tag), "the repo's own behaviour is valid")
        val key = files.keys.filter { it.startsWith("prompts/") }.sorted().first()
        val name = key.removePrefix("prompts/").removeSuffix(".txt")
        val why = sync.validate(files + (key to files.getValue(key) + "\n{{brand_new_field}}"), tag)
        assertTrue(why != null && "brand_new_field" in why && name in why, "a prompt with a field this app can't fill is refused: $why")
        // Dropping a field is fine: the app just has nothing to put there.
        val dropped = files.getValue(key).let { t -> placeholders(t).fold(t) { acc, p -> acc.replace("{{$p}}", "") } }
        assertNull(sync.validate(files + (key to dropped), tag))
    }

    @Test fun placeholdersAreFoundByName() {
        assertEquals(setOf("char", "user"), placeholders("{{char}} texts {{user}}, {{char}} again, { not } {{ spaced }}"))
    }
}
