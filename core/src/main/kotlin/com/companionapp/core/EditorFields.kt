package com.companionapp.core

/**
 * B05: the one list of text fields the shared editor shows, used by creation and by later editing, so a field
 * has the same label, hint, choices and custom details wherever it is opened.
 */
object EditorFields {
    data class Spec(
        /** The card field, as [SuggestFields] names it. Also the key for picks and custom details. */
        val id: String,
        val label: String,
        val minLines: Int = 1,
        val hint: String? = null,
        /** Written choices are offered from the option catalogue of the same name. */
        val picks: Boolean = false,
    )

    val NAME = Spec("name", "Name")
    val BIO = Spec("biography", "Life so far", minLines = 4, picks = true)
    val AGE = Spec("age", "Age")
    val GENDER = Spec("gender", "Gender")
    val PRONOUNS = Spec("pronouns", "Pronouns")
    val USER_NAME = Spec("userName", "What they call you")
    val WORK = Spec("work", "What fills their week? (in their own words)", 2, "College, a job, caring, looking for work, or a mix")
    val CITY = Spec("city", "City", hint = "Where they live")
    val APPEARANCE = Spec("appearance", "How they look", minLines = 2, picks = true)
    val PERSONALITY = Spec("personality", "Personality", minLines = 3, picks = true)
    val VALUES = Spec("values", "Values", minLines = 2, picks = true)
    val INTERESTS = Spec("interests", "Interests", minLines = 2, picks = true)
    val HOME = Spec("home", "Home", minLines = 2,
        hint = "Where and how they live: flat, flatmates, plants, the noisy street", picks = true)
    val FAMILY = Spec("family", "Family", minLines = 2, picks = true)
    val FRIENDS = Spec("friends", "Friends", minLines = 2, hint = "Names and a line each. Their people grow on People too.",
        picks = true)

    val all: List<Spec> = listOf(NAME, BIO, AGE, GENDER, PRONOUNS, USER_NAME, WORK, CITY, APPEARANCE, PERSONALITY, VALUES,
        INTERESTS, HOME, FAMILY, FRIENDS)

    fun byId(id: String): Spec? = all.firstOrNull { it.id == id }

    /** City is under Basics during creation and Home after activation. */
    fun creationTopicFor(field: String): Entry.Topic? =
        if (field == CITY.id) Entry.Topic.BASICS else topicFor(field)

    fun topicFor(field: String): Entry.Topic? = when (field) {
        "name", "age", "gender", "pronouns" -> Entry.Topic.BASICS
        "relationship", "userName", "meeting" -> Entry.Topic.RELATIONSHIP
        "work" -> Entry.Topic.WEEK
        "appearance" -> Entry.Topic.LOOKS
        "personality" -> Entry.Topic.PERSONALITY
        "values" -> Entry.Topic.VALUES
        "interests" -> Entry.Topic.INTERESTS
        "biography" -> Entry.Topic.LIFE_SO_FAR
        "city", "home" -> Entry.Topic.HOME
        "family" -> Entry.Topic.FAMILY
        "friends" -> Entry.Topic.FRIENDS
        else -> null
    }

    const val BIO_WORDS = 2000
    private val gap = Regex("\\s+")

    fun words(text: String): Int = text.split(gap).count { it.isNotBlank() }

    /** The Bio's word count. An overlong Bio is kept whole and says how much to cut. */
    fun bioNote(text: String): String? {
        val count = words(text)
        return when {
            count == 0 -> null
            count <= BIO_WORDS -> "$count of 2,000 words"
            else -> "$count words. Cut ${count - BIO_WORDS} to stay within 2,000. Nothing is trimmed for you."
        }
    }

    fun guidedPrevious(topic: Entry.Topic): Entry.Topic? =
        Entry.Topic.entries.firstOrNull { guidedNext(it) == topic }

    /** The guided path from Character: the topic after [topic], or null for the list of all topics. */
    fun guidedNext(topic: Entry.Topic): Entry.Topic? = when (topic) {
        Entry.Topic.RELATIONSHIP -> Entry.Topic.LOOKS
        Entry.Topic.LOOKS -> Entry.Topic.LIFE_SO_FAR
        Entry.Topic.LIFE_SO_FAR -> Entry.Topic.HOME
        Entry.Topic.HOME -> Entry.Topic.PERSONALITY
        else -> null
    }
}
