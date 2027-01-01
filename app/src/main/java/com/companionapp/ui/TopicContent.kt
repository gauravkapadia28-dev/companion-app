package com.companionapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.BondWords
import com.companionapp.core.CharacterCard
import com.companionapp.core.Entry
import com.companionapp.core.Facts
import com.companionapp.core.FieldValue
import com.companionapp.core.PictureSettings
import com.companionapp.core.ProfileLimits
import com.companionapp.core.SimpleSchedule
import com.companionapp.core.SuggestFields
import com.companionapp.core.TagEffects
import com.companionapp.core.TagText
import com.companionapp.core.VoiceProfile
import com.companionapp.core.WorkHoursCopy
import com.companionapp.core.optionSeeds
import com.companionapp.core.suggestField
import com.companionapp.core.suggestFieldResult
import com.companionapp.core.suggestVoiceStyle
import com.companionapp.core.suggestVoiceStyleResult
import com.companionapp.core.suggestSample
import com.companionapp.core.suggestSampleResult
import com.companionapp.core.writeFromPicks
import com.companionapp.core.writeFromPicksResult

private const val BIO_LABEL = "Bio (their life so far)"

/** Topics as rows that open one at a time, in the groups given. */
@Composable
internal fun TopicList(groups: List<Pair<String, List<Entry.Topic>>>, onOpen: (Entry.Topic) -> Unit) {
    groups.forEach { (title, topics) ->
        if (title.isNotBlank()) Section(title)
        topics.forEach { t -> SummaryRow(t.title, t.example, onClick = { onOpen(t) }) }
    }
}

/**
 * The fields of one topic. The host owns the card, the way it saves and what a tag pick does; [conflicts]
 * are worked out once by the host for the whole card.
 */
@Composable
internal fun TopicContent(
    app: CompanionApp, topic: Entry.Topic, card: CharacterCard, onCard: (CharacterCard) -> Unit,
    onTags: ((String) -> String) -> Unit, conflicts: List<Facts.Contradiction>,
    tagPreview: List<String> = emptyList(), history: Map<String, List<FieldValue>> = emptyMap(),
    tagOffers: List<com.companionapp.core.TagOffer> = emptyList(),
    onAcceptTagOffer: ((String) -> Unit)? = null,
    nameFocus: FocusRequester? = null, onShaping: (() -> Unit)? = null,
    onRoutine: (() -> Unit)? = null,
) {
    val engine = app.engine
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(card)
    val save by rememberUpdatedState(onCard)
    val storeVersion by app.store.changes.collectAsState()
    val heightUnit = remember(storeVersion) { app.settings().heightUnit }

    @Composable
    fun earlier(field: String) = FieldHistory(history[field].orEmpty()) { save(SuggestFields.apply(latest, field, it)) }

    @Composable
    fun text(field: String, label: String, minLines: Int = 1, hint: String? = null, showEarlier: Boolean = true) {
        val spec = checkNotNull(com.companionapp.core.EditorFields.byId(field))
        SharedField(app, spec.copy(minLines = minLines), card, { latest }, scope, { save(it) },
            label = label, hint = hint, choices = false)
        if (field != "biography") WordCount(field, SuggestFields.value(card, field))
        if (showEarlier) earlier(field)
    }

    /** The text, then its choices, then its earlier versions. */
    @Composable
    fun textWithChoices(field: String, label: String, minLines: Int = 2, hint: String? = null) {
        text(field, label, minLines, hint, showEarlier = false)
        PickedField(field, card, app.behaviour.options, { latest }, { save(it) }, conflicts,
            writeResult = { c, f -> engine.writeFromPicksResult(c, f) }) { c, f -> engine.writeFromPicks(c, f) }
        earlier(field)
    }

    when (topic) {
        Entry.Topic.BASICS -> {
            Box(if (nameFocus == null) Modifier else Modifier.focusRequester(nameFocus)) { Column { text("name", "Name") } }
            text("biography", BIO_LABEL, minLines = 4, hint = "Write or paste their story…")
            text("age", "Age")
            text("gender", "Gender")
            text("pronouns", "Pronouns")
        }
        Entry.Topic.RELATIONSHIP -> {
            val relScope = rememberCoroutineScope()
            RelationshipChoice(app, card) { save(it) }
            earlier("relationship")
            text("userName", "What they call you")
            FocusField("meeting") {
                SuggestField("How you met", card.meeting, { save(latest.copy(meeting = it)) }, minLines = 2,
                    hint = "At a college film club six years ago…", scope = relScope,
                    suggestResult = { shown -> engine.suggestFieldResult(latest, "meeting", shown) },
                    suggest = null)
            }
            WordCount("meeting", card.meeting)
        }
        Entry.Topic.LOOKS -> {
            Note("A line or two on how they look. It grounds their pictures later. Leaving it empty is fine.")
            HeightField(card.heightCm, heightUnit,
                { save(latest.copy(heightCm = it)) },
                { u -> app.saveSettings(app.settings().copy(heightUnit = u)) })
            textWithChoices("appearance", "How they look")
        }
        Entry.Topic.LIFE_SO_FAR -> {
            Note("A few lines of their story. This is the same Bio as on ${Entry.Topic.BASICS.title}.")
            textWithChoices("biography", BIO_LABEL, minLines = 4)
            if (onShaping != null) {
                Note("A chosen life event can shape how they are now: who was involved, how it was processed, and how often it still shows.")
                TextButton(onClick = onShaping) { Text("Open formative events") }
            }
        }
        Entry.Topic.HOME -> {
            text("city", "City", hint = "Where they live")
            textWithChoices("home", "Home", hint = "Where and how they live: flat, flatmates, plants, the noisy street")
        }
        Entry.Topic.PERSONALITY -> {
            textWithChoices("personality", "Personality", minLines = 3)
            PersonalityTags(app, card) { onTags(it) }
            if (onAcceptTagOffer != null && tagOffers.isNotEmpty()) {
                TagOfferCards(offers = tagOffers, onAccept = onAcceptTagOffer)
            }
            tagPreview.forEach { Note(it) }
            TagText.pickedLines(card, app.behaviour.tags.tags).forEach { Note(it) }
            Note("A tag with no setting only guides how they write.")
        }
        Entry.Topic.VALUES -> textWithChoices("values", "Values")
        Entry.Topic.FRIENDS -> textWithChoices("friends", "Friends", hint = "Names and a line each")
        Entry.Topic.FAMILY -> textWithChoices("family", "Family")
        Entry.Topic.INTERESTS -> textWithChoices("interests", "Interests")
        Entry.Topic.WEEK -> {
            Note("What fills their week, in your words. No employer or explanation is assumed.")
            val label = "What fills their week? (in their own words)"
            val hint = "College, a job, caring, looking for work, or a mix"
            if (app.behaviour.weekContent.isUsable) {
                text("work", label, minLines = 2, hint = hint, showEarlier = false)
                WeekSection(app = app, card = card, latest = { latest }, onCard = { save(it) },
                    onEditHours = onRoutine?.let { fn -> { _ -> fn() } })
                earlier("work")
            } else textWithChoices("work", label, hint = hint)
        }
        Entry.Topic.HOW_THEY_TEXT -> HowTheyTextFields(app, card) { save(it) }
        Entry.Topic.ROUTINE -> HoursFields(app, card) { save(it) }
    }
}

/** The words used and the limit beside a limited field, saying how many to cut once it is over. */
@Composable
internal fun WordCount(field: String, text: String) {
    val line = remember(field, text) { ProfileLimits.line(field, text) } ?: return
    if (ProfileLimits.excess(field, text) == 0) Note(line)
    else Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** What they are to the user in the user's words, and how that makes them talk. Nothing starts picked. */
@Composable
internal fun RelationshipChoice(app: CompanionApp, card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val labels = mapOf("friend" to "Friend", "close friend" to "Close friend", "partner" to "Partner")
    val relScope = rememberCoroutineScope()
    val latestCard by rememberUpdatedState(card)
    FocusField("relationship") {
        SuggestField("Who are they to you now?", card.relationship, { onChange(card.copy(relationship = it)) }, minLines = 2,
            hint = "Best friend from college, flatmate of three years…", scope = relScope,
            suggestResult = { shown -> app.engine.suggestFieldResult(latestCard, "relationship", shown) },
            suggest = null)
    }
    WordCount("relationship", card.relationship)
    Text("Talks to you like", style = MaterialTheme.typography.labelLarge)
    ChipGroup {
        BondWords.KINDS.forEach { kind ->
            val label = labels[kind] ?: kind
            FilterChip(selected = BondWords.kind(card).equals(kind, ignoreCase = true),
                onClick = { onChange(BondWords.pick(card, kind)) }, label = { Text(label) },
                modifier = Modifier.semantics { contentDescription = "Talks to you like: $label" })
        }
    }
    Note("Optional. Picking one also fills in an empty answer; tap it again to clear it. With none picked they're warm without assuming what you are to each other.")
}

/** Time pickers for waking, sleeping and work, work days and the phone, seeding the routine. */
@Composable
internal fun HoursFields(app: CompanionApp, card: CharacterCard, onCard: (CharacterCard) -> Unit) {
    val s = card.schedule
    val copy = WorkHoursCopy.forCard(card)
    val version by app.store.changes.collectAsState()
    val ledger = remember(version) { TagEffects.read(app.store) }
    val scheduleTags = remember(app.behaviour.tags) {
        app.behaviour.tags.tags
            .filter { "sleepShift" in it.sets || "phoneAway" in it.sets }
            .map { it.label.trim().lowercase() }
            .toSet()
    }
    val pickedTags = remember(card.tags) {
        card.tags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }
    fun setSchedule(updated: SimpleSchedule) = onCard(card.copy(schedule = updated))
    Note("These seed their routine, which can be changed later in Routine and hours.")
    if (ledger.routine.isNotEmpty() || pickedTags.any { it in scheduleTags }) {
        Note("A night owl or early bird tag has already moved them.")
    }
    TimeField("Wakes at", s.wake) { setSchedule(s.copy(wake = it)) }
    TimeField("Sleeps at", s.sleep) { setSchedule(s.copy(sleep = it)) }
    WeekdayChips(copy.daysLabel, s.workDays) { setSchedule(s.copy(workDays = it)) }
    TimeField(copy.startLabel, s.workStart) { setSchedule(s.copy(workStart = it)) }
    TimeField(copy.endLabel, s.workEnd) { setSchedule(s.copy(workEnd = it)) }
    Text(copy.phoneLabel, style = MaterialTheme.typography.labelLarge)
    ChipGroup {
        listOf("nearby" to "Phone nearby", "away" to "Phone away").forEach { (p, label) ->
            FilterChip(selected = s.workPhone == p, onClick = { setSchedule(s.copy(workPhone = p)) }, label = { Text(label) })
        }
    }
    Note(copy.note)
}

/** How they text: the defaults already chosen, with Add more (optional) for samples and the two Never fields. */
@Composable
internal fun HowTheyTextFields(app: CompanionApp, card: CharacterCard, onCard: (CharacterCard) -> Unit) {
    val v = card.voice
    val latest by rememberUpdatedState(card)
    fun setVoice(updated: VoiceProfile) = onCard(card.copy(voice = updated))
    var more by remember { mutableStateOf(false) }
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val picturesOn = remember(version) { PictureSettings.config(app.settings(), app.behaviour.models.images).enabled }
    var offerDismissed by remember { mutableStateOf(false) }
    Note("Use these: everything has a sensible start picked. Change anything you like; it can all be changed later on How they text.")
    if (card.appearance.isNotBlank() && !picturesOn && !offerDismissed) {
        PicturesEnableOffer(
            onEnable = { choices.saveSettings { it.copy(imagesEnabled = true) } },
            onDismiss = { offerDismissed = true },
        )
    }
    Text("Casing", style = MaterialTheme.typography.labelLarge)
    ChipGroup {
        listOf("normal", "mostly-lowercase", "lowercase").forEach { cs ->
            FilterChip(selected = v.casing == cs, onClick = { setVoice(v.copy(casing = cs)) }, label = { Text(cs) })
        }
    }
    WordRangeField(v.usualWordsMin, v.usualWordsMax, showBubbles = false,
        onMinChange = { setVoice(v.copy(usualWordsMin = it)) },
        onMaxChange = { setVoice(v.copy(usualWordsMax = it)) })
    SuggestField("Emoji they use", v.emoji, { setVoice(v.copy(emoji = it)) }, hint = "\ud83d\ude2d \ud83d\ude44 \u2728", scope = rememberCoroutineScope(),
        suggestResult = { shown -> app.engine.suggestVoiceStyleResult(false, v.emoji, shown, draft = latest) },
        suggest = null)
    SuggestField("How they laugh", v.laugh, { setVoice(v.copy(laugh = it)) }, hint = "haha, lol, hahaha", scope = rememberCoroutineScope(),
        suggestResult = { shown -> app.engine.suggestVoiceStyleResult(true, v.laugh, shown, draft = latest) },
        suggest = null)
    TextButton(onClick = { more = !more }) { Text(if (more) "Show less" else "Add more (optional)") }
    if (more) {
        Section("Sample messages (optional)")
        Note("A dozen is a fine start, one per line. Add [banter], [comfort], [annoyed] and the like to show when each one fits.")
        SuggestField("Sample messages", card.samples, { onCard(card.copy(samples = it)) }, minLines = 6,
            scope = rememberCoroutineScope(),
            suggestResult = { shown -> app.engine.suggestSampleResult(card.samples, shown, draft = latest) },
            suggest = null)
        NeverFields(card, onCard)
    }
}
