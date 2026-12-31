package com.companionapp.core

/**
 * Where the user is while creating someone, kept inside [FirstRun.State] so a restart opens the same place
 * with its way back. An empty trail is the guided path; anything on it is a side trip that returns there.
 */
object Creation {
    /** Saved in place of a topic while the list of topics is open. */
    const val TOPICS = "TOPICS"

    /** The suggested order. After the last one comes the choice of [OPTIONAL] topics. */
    val GUIDED = listOf(Entry.Topic.BASICS, Entry.Topic.RELATIONSHIP, Entry.Topic.LOOKS,
        Entry.Topic.LIFE_SO_FAR, Entry.Topic.HOME, Entry.Topic.PERSONALITY)
    val OPTIONAL = Entry.Topic.entries - GUIDED.toSet()

    fun atTopics(state: FirstRun.State): Boolean = state.topicId == TOPICS

    /** The saved topic by name. Older drafts only have a step, which opens the first topic that used it. */
    fun topic(state: FirstRun.State): Entry.Topic? = Entry.Topic.of(state.topic) ?: Entry.Topic.of(state.topicId)
        ?: Entry.Topic.entries.firstOrNull { it.legacyStep == state.step }

    fun start(card: CharacterCard = FirstRun.State().card): FirstRun.State =
        at(FirstRun.State(card = card), Entry.Topic.BASICS.name, emptyList())

    /** A draft from before there were topics opens on the first one with what it holds. */
    fun resume(state: FirstRun.State): FirstRun.State =
        if (topic(state) != null || atTopics(state)) state else at(state, Entry.Topic.BASICS.name, emptyList())

    fun onSideTrip(state: FirstRun.State): Boolean = state.trail.isNotEmpty()

    /** Opens [topic] from wherever the user is; Back and Done return here. */
    fun openTopic(state: FirstRun.State, topic: Entry.Topic): FirstRun.State =
        at(state, topic.name, state.trail + place(state))

    /** Opens the list of topics, going back to it when the user came through it already. */
    fun openTopics(state: FirstRun.State): FirstRun.State = when (val i = state.trail.indexOf(TOPICS)) {
        -1 -> if (atTopics(state)) state else at(state, TOPICS, state.trail + place(state))
        else -> at(state, TOPICS, state.trail.take(i))
    }

    /** Skip and Next both keep what's there: on along the guided path, or back from a side trip. */
    fun next(state: FirstRun.State): FirstRun.State {
        if (onSideTrip(state)) return checkNotNull(back(state))
        val following = GUIDED.getOrNull(GUIDED.indexOf(topic(state)).takeIf { it >= 0 }?.plus(1) ?: GUIDED.size)
        return at(state, following?.name ?: TOPICS, emptyList())
    }

    /** One visit back, or null when that leaves creation. */
    fun back(state: FirstRun.State): FirstRun.State? {
        if (onSideTrip(state)) return at(state, state.trail.last(), state.trail.dropLast(1))
        if (atTopics(state)) return at(state, GUIDED.last().name, emptyList())
        val topic = topic(state) ?: return null
        val i = GUIDED.indexOf(topic)
        return when {
            i > 0 -> at(state, GUIDED[i - 1].name, emptyList())
            i == 0 -> null
            else -> at(state, TOPICS, emptyList())
        }
    }

    /** Start chatting without a name goes to the name; Back or Done returns to the caller. */
    fun askForName(state: FirstRun.State): FirstRun.State =
        if (!atTopics(state) && topic(state) == Entry.Topic.BASICS) state else openTopic(state, Entry.Topic.BASICS)

    private fun place(state: FirstRun.State): String =
        if (atTopics(state)) TOPICS else (topic(state) ?: Entry.Topic.BASICS).name

    private fun at(state: FirstRun.State, place: String, trail: List<String>): FirstRun.State =
        state.copy(step = Entry.Topic.of(place)?.legacyStep ?: state.step, topicId = place, trail = trail)
}
