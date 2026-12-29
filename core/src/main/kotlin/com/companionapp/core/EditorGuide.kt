package com.companionapp.core

/**
 * B05: the offline guide to the installed build. Its entries ship with the app, so they match its screens.
 * Reading it changes nothing and calls no model; a destination opens only when it is tapped.
 */
object EditorGuide {
    /** The screens a guide link may open. [id] matches the app's route. */
    enum class Destination(val id: String, val label: String) {
        WHO("who_are", "Who they are"),
        ROUTINE("routine_hours", "Routine and hours"),
        TEXTING("how_they_text", "How they text"),
        MESSAGES("messages_settings", "Messages they start"),
        KEYS("keys", "Keys"),
        MODELS("models_spending", "Models and spending"),
        DATA("data", "Your data"),
        HISTORY("history", "History"),
        MEMORY("memory", "What they remember"),
        CLOSENESS("closeness", "Closeness"),
        PICTURE_SETTINGS("picture_settings", "Picture settings"),
        SEARCH("profile_search", "Search profile"),
    }

    /** Names a link may still carry from before a screen was renamed. */
    private val renamed = mapOf(
        "routines" to Destination.ROUTINE,
        "reply_pace" to Destination.TEXTING,
        "edit_details" to Destination.WHO,
    )

    /** The screen [link] means, or null. An unknown link opens nothing. */
    fun resolve(link: String): Destination? {
        val id = link.trim().lowercase()
        return Destination.entries.firstOrNull { it.id == id } ?: renamed[id]
    }

    /** A screen to offer under a topic, with what it is for when a topic offers more than one. */
    data class Link(val to: String, val why: String = "")

    data class Topic(
        val id: String,
        val title: String,
        val keywords: String,
        val steps: List<String>,
        val links: List<Link> = emptyList(),
    )

    val topics: List<Topic> = listOf(
        Topic("reply_later", "Make them reply later",
            "reply later slower slow longer answer respond pace busy delay wait fast quicker",
            listOf(
                "If they're busy at certain times, open their name, then Routine and hours, and change those hours.",
                "If they usually take longer to answer, open their name, then How they text. Under Their pace, pick " +
                    "how quickly they usually reply, then Save.",
            ),
            listOf(Link("routine_hours", "When they're busy, asleep or away from the phone"),
                Link("how_they_text", "Reply pace: how quickly they usually answer"))),
        Topic("hours", "Change their hours or week",
            "hours routine schedule sleep wake work college shift week day time busy",
            listOf("Tap their name at the top of Chat.", "Open Routine and hours.", "Change the times, then save."),
            listOf(Link("routine_hours"))),
        Topic("details", "Change who they are",
            "name age gender pronouns bio story appearance looks personality tags values interests home family friends edit",
            listOf("Tap their name at the top of Chat.", "Open Edit details.",
                "Change any field, then Save. Check what this changes shows the effects first."),
            listOf(Link("who_are"))),
        Topic("search", "Find something you wrote about them",
            "search find look tag person detail passage where wrote",
            listOf("Open Edit details.", "Tap Search profile.", "Search by words, or pick a tag or a person."),
            listOf(Link("profile_search"))),
        Topic("texts_first", "Change how often they text first",
            "text first message start initiate often rarely quiet hours notification notifications",
            listOf(
                "Their habit is on their name, then How they text, under Their pace.",
                "Permission and quiet hours are in Settings, under Messages they start.",
            ),
            listOf(Link("how_they_text", "How often they tend to"),
                Link("messages_settings", "Whether they may, and when"))),
        Topic("undo", "Undo a change to them",
            "undo history earlier version revert back previous mistake",
            listOf("Tap their name at the top of Chat.", "Open History.", "Pick the change and undo it."),
            listOf(Link("history"))),
        Topic("memory", "See or change what they remember",
            "memory remember forget forgot memories correct",
            listOf("Tap their name at the top of Chat.", "Open What they remember."),
            listOf(Link("memory"))),
        Topic("closeness", "Change how close you are",
            "closeness close stage relationship start over trust familiar",
            listOf("Tap their name at the top of Chat.", "Open Closeness."),
            listOf(Link("closeness"))),
        Topic("key", "Connect or replace a key",
            "key api openrouter deepseek connect provider setup credential",
            listOf("Open Settings, then Models and spending, then Keys.",
                "Paste the key into its field on this phone and save. Never put a key in a chat or a note."),
            listOf(Link("keys"))),
        Topic("spending", "See or limit spending",
            "cost spending money cap limit price model models budget",
            listOf("Open Settings, then Models and spending."),
            listOf(Link("models_spending"))),
        Topic("backup", "Back up or restore",
            "backup restore export import save data move phone delete",
            listOf("Open Settings, then Your data."),
            listOf(Link("data"))),
        Topic("pictures", "Turn pictures on or off",
            "picture pictures photo photos image images selfie",
            listOf("Open Settings, then Pictures."),
            listOf(Link("picture_settings"))),
    )

    private val filler = setOf("how", "do", "i", "can", "the", "a", "an", "to", "of", "her", "his", "their", "them",
        "they", "she", "he", "my", "make", "change", "where", "what", "is", "are", "it", "on", "or", "and", "set")

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in filler }

    /** Topics for a question, best first. A blank question lists them all; no match lists none. */
    fun search(query: String): List<Topic> {
        val wanted = words(query)
        if (query.isBlank()) return topics
        if (wanted.isEmpty()) return emptyList()
        return topics.map { topic ->
            val have = words(topic.title + " " + topic.keywords).toSet()
            topic to wanted.count { word -> have.any { it == word || (word.length > 3 && it.startsWith(word)) } }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }
}
