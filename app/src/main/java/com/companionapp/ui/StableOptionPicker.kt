package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.Facts
import com.companionapp.core.OptionCatalog
import com.companionapp.core.OptionFile
import com.companionapp.core.OptionFit
import com.companionapp.core.OptionInterest
import com.companionapp.core.OptionItem
import com.companionapp.core.OptionSearch
import com.companionapp.core.PickerActions
import com.companionapp.core.PickerNavigation
import com.companionapp.core.PickerVisit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.random.Random

/** B04.1: choices of the open question that are composed before the picker is first drawn. */
private const val FIRST_FRAME_ROWS = 4

/**
 * Round 4, A2: the stable picker used by setup and later editing. Visible rows live in a per-visit
 * order and are checked against the latest draft, so checking never moves a row. Search is paged and
 * grouped without a hidden ceiling; View chosen groups every saved pick (custom and unresolved too).
 */
@Composable
fun StableOptionPicker(
    field: String,
    file: OptionFile?,
    all: Map<String, OptionFile>,
    picks: Map<String, List<String>>,
    age: Int?,
    relationshipKind: String,
    latestPicks: () -> Map<String, List<String>>,
    onPicksChange: (Map<String, List<String>>) -> Unit,
    onClear: () -> Unit,
    onWriteFromPicks: (suspend () -> String)?,
    prose: String = "",
    frequency: Map<String, String> = emptyMap(),
    onFrequencyChange: ((Map<String, String>) -> Unit)? = null,
    preferNotToSay: List<String> = emptyList(),
    onPreferNotToSay: ((List<String>) -> Unit)? = null,
    /** Round 4, A5a: the field's authored notes, shown beside a pick change so they never look removed with it. */
    ownNotes: List<String> = emptyList(),
    /** Round 4, A5a: conservative contradictions for this field, resolved explicitly (never silently deleted). */
    conflicts: List<Facts.Contradiction> = emptyList(),
    /** Round 4, A-D1 (D4): durable "Keep as written" resolution stored beside the card. */
    onKeepConflict: ((Facts.Contradiction) -> Unit)? = null,
    onArchiveNote: ((String) -> Unit)? = null,
    onEditNote: ((String, String) -> Unit)? = null,
    onUseMyWords: ((String) -> Unit)? = null,
    /** Round 4, A4: past events explicitly linked to a pick; removing the pick asks Keep or Remove, default Keep. */
    linkedEventsFor: ((String) -> List<Pair<String, String>>)? = null,
    onRemoveLinkedEvent: ((String) -> Unit)? = null,
) {
    if (file == null) return
    val appContext = LocalContext.current.applicationContext as? CompanionApp
    val crossRules = appContext?.behaviour?.optionRules ?: com.companionapp.core.CrossOptionRules()
    val formScroll = LocalFormScroll.current
    val trace = LocalEditorProbe.current
    // Round 4, A-D1 (D8): compact picker navigation (query, page, expansion, chosen sheet, scroll offset)
    // is restored by field from private storage, never from a saved-state bundle carrying the card.
    val initialNav = remember(field) {
        trace.timed("nav_read") {
            appContext?.let { PickerNavigation.read(it.store, field) } ?: PickerNavigation(field = field)
        }
    }
    var visit by remember(field, file) {
        mutableStateOf(trace.timed("visit_start") {
            PickerVisit.start(file, all, picks, age, relationshipKind, prose, crossRules = crossRules)
        })
    }
    val refreshKey = listOf(field, picks.toString(), age, relationshipKind, prose)
    LaunchedEffect(refreshKey) {
        visit = trace.timed("refresh") {
            visit.withNewEligible(file, all, latestPicks(), age, relationshipKind, prose, crossRules = crossRules)
        }
    }
    var query by remember(field, file) { mutableStateOf(initialNav.query) }
    var searchPage by remember(field, file) { mutableStateOf(initialNav.searchPage) }
    var chosenOpen by remember(field, file) { mutableStateOf(initialNav.chosenOpen) }
    var confirmClear by remember(field, file) { mutableStateOf(false) }
    var removeParent by remember(field, file) { mutableStateOf<String?>(null) }
    var conflictId by remember(field, file) { mutableStateOf<String?>(null) }
    var replaceId by remember(field, file) { mutableStateOf<String?>(null) }
    var undoPicks by remember(field, file) { mutableStateOf<Map<String, List<String>>?>(null) }
    var undoFreq by remember(field, file) { mutableStateOf<Map<String, String>?>(null) }
    var writing by remember(field, file) { mutableStateOf(false) }
    var showAllParts by remember(field, file) { mutableStateOf(initialNav.showAllParts) }
    var openParts by remember(field, file) { mutableStateOf(initialNav.openParts.toSet()) }
    var skippedForNow by remember(field, file) { mutableStateOf(false) }
    // B04.1: a picker opened on its own first composes only the top of the list (search and the first
    // choices); everything below follows on the next frame. Forms with several pickers compose them fully.
    // Never where a scroll position has to survive, because a shorter first frame would clamp it, and never
    // for a restored search.
    val mayDefer = LocalDeferPicker.current
    var complete by remember(field, file) {
        mutableStateOf(!mayDefer || formScroll == null || query.isNotBlank() ||
            Snapshot.withoutReadObservation { formScroll.value } != 0)
    }
    LaunchedEffect(field, file) {
        if (!complete) {
            withFrameNanos { }
            complete = true
        }
    }
    if (complete && trace != null) SideEffect { trace.full() }
    fun saveNav() {
        val ctx = appContext ?: return
        trace.timed("nav_save") {
            val nav = PickerNavigation(
                field = field, query = query, searchPage = searchPage, showAllParts = showAllParts,
                openParts = openParts.toList(), chosenOpen = chosenOpen,
                expandedSections = initialNav.expandedSections, scrollAnchorId = initialNav.scrollAnchorId,
                scrollOffset = formScroll?.value ?: initialNav.scrollOffset,
            )
            if (PickerNavigation.read(ctx.store, field) != nav) PickerNavigation.write(ctx.store, nav)
        }
    }
    LaunchedEffect(query, searchPage, showAllParts, openParts, chosenOpen) { saveNav() }
    DisposableEffect(field) { onDispose { saveNav() } }
    var keptBoth by remember(field, file) { mutableStateOf(emptySet<Pair<String, String>>()) }
    var acknowledged by remember(field, file) { mutableStateOf(emptySet<String>()) }
    var activeConflict by remember(field, file) { mutableStateOf<Facts.Contradiction?>(null) }
    var editingConflictNote by remember(field, file) { mutableStateOf<Pair<Facts.Contradiction, String>?>(null) }
    var linkedRemove by remember(field, file) { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
    val scope = rememberCoroutineScope()

    val current = latestPicks()
    val pickedIds = current.values.flatten().toSet()
    fun commit(next: Map<String, List<String>>) { onPicksChange(next) }
    fun commitFreq(next: Map<String, String>) { onFrequencyChange?.invoke(next) }
    fun labelOf(id: String) = PickerActions.labelOf(id, all)
    fun ownerOf(id: String): Pair<OptionFile, OptionItem>? =
        all.values.firstNotNullOfOrNull { f -> f.byId(id)?.let { f to it } }

    fun performRemove(id: String) {
        val cur = latestPicks()
        undoPicks = cur
        undoFreq = frequency
        if (id.startsWith("custom:")) {
            val ownerField = id.removePrefix("custom:").substringBefore(':')
            commit(cur + (ownerField to cur[ownerField].orEmpty().filterNot { it == id }))
            return
        }
        if (field == "interests") {
            val edit = OptionFit.removeInterest(cur, frequency, id, all)
            commit(edit.picks)
            commitFreq(edit.frequency)
        } else {
            commit(OptionFit.togglePick(cur, id, all))
        }
    }

    // Soft tensions are computed once per picks change, never scanned per row on every draw.
    val softTensions = remember(picks, crossRules) {
        val picked = picks.values.flatten().distinct()
        val out = linkedMapOf<String, String>()
        for (f in all.values) for (o in f.options) {
            val reason = picked.firstNotNullOfOrNull { p ->
                if (p == o.id) null else com.companionapp.core.OptionRules.softTension(o.id, p, all, crossRules)
            }
            if (reason != null) out[o.id] = reason
        }
        out
    }

    /** Round 4, A4: removing a pick linked to past events asks Keep historical event (default) or Remove. */
    fun removePick(id: String) {
        val linked = linkedEventsFor?.invoke(id).orEmpty()
        if (linked.isNotEmpty()) {
            linkedRemove = id to linked
            return
        }
        performRemove(id)
    }

    fun removeAny(id: String) = removePick(id)

    fun tap(id: String) {
        val cur = latestPicks()
        val selected = cur.values.flatten().contains(id)
        if (selected) {
            val deps = PickerActions.dependants(cur, id, all)
            if (deps.isNotEmpty()) removeParent = id
            else removePick(id)
            return
        }
        val owners = PickerActions.blockers(id, cur, all, crossRules = crossRules)
        if (owners.isNotEmpty()) { conflictId = id; return }
        val (owner, option) = ownerOf(id) ?: return
        val inPart = cur[owner.field].orEmpty().count { owner.byId(it)?.part == option.part }
        val part = owner.part(option.part)
        val room = part == null || part.max <= 0 || inPart < part.max
        if (!room) {
            val oldIds = cur[owner.field].orEmpty().filter { owner.byId(it)?.part == option.part }
            val deps = oldIds.flatMap { PickerActions.dependants(cur, it, all) }
            if (deps.isNotEmpty()) { replaceId = id; return }
            undoPicks = cur
            undoFreq = frequency
            commit(cur + (owner.field to (cur[owner.field].orEmpty().filterNot { it in oldIds } + id)))
        } else {
            undoPicks = cur
            undoFreq = frequency
            commit(cur + (owner.field to (cur[owner.field].orEmpty() + id)))
        }
    }


    Column(Modifier.fillMaxWidth()) {
        // 1. Topic name, number chosen and View chosen; no second growing chip cloud above the list.
        val inField = current[field].orEmpty()
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${field.replaceFirstChar { it.uppercaseChar() }} \u00b7 ${inField.size} chosen",
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { chosenOpen = true }) { Text("View chosen") }
        }
        if (field == "family" && onPreferNotToSay != null) {
            val optedOut = field in preferNotToSay
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    onPreferNotToSay(if (optedOut) preferNotToSay - field else preferNotToSay + field)
                }) { Text(if (optedOut) "Prefer not to say \u00b7 on" else "Prefer not to say") }
                TextButton(onClick = { skippedForNow = !skippedForNow }) {
                    Text(if (skippedForNow) "Show family details" else "Skip for now")
                }
            }
            if (optedOut) {
                Note("This is your choice to leave the topic alone. It never says anything about them, and it does not erase a family history already written.")
                if (prose.isNotBlank() || inField.isNotEmpty()) {
                    Note("Declining to add detail won't erase what is already here. You can review or change it whenever you like.")
                }
            }
            if (skippedForNow) Note("Skipped for this visit only; nothing is hidden for good. Skipped answers can be edited in the family picker during this visit; skipping is not a saved preference.")
        }
        if (!(skippedForNow && field == "family")) {
        val probe = LocalEditorProbe.current?.takeIf { field == "interests" && it.measuringPicker }
        val search: @Composable () -> Unit = {
            Field(OptionCatalog.searchLabel(field), query, {
                probe?.query()
                query = it
                searchPage = 0
            }, hint = OptionCatalog.searchHint(field))
        }
        if (probe == null) search() else Column(probe.search()) { search() }
        if (field == "work") {
            Note("In their own words: write anything in the field above. Picks below are ideas only and never replace your words. Usual hours live on Routine and hours.")
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            val hits = remember(file, picks.toString(), age, relationshipKind, q) {
                OptionSearch.results(file, latestPicks(), age, relationshipKind, q)
            }
            val pageSize = PickerVisit.PAGE_SIZE
            val shownHits = hits.take((searchPage + 1) * pageSize)
            if (hits.isEmpty()) {
                Note("Nothing matches that. Try another word, or add it as your own detail below.")
                OutlinedButton(onClick = {
                    val cur = latestPicks()
                    undoPicks = cur
                    commit(PickerActions.addCustom(cur, field, q))
                }) { Text("Add \u201c$q\u201d") }
            } else {
                OptionSearch.grouped(file, shownHits).forEach { group ->
                    Text(group.part.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    group.hits.forEach { hit ->
                        val checked = hit.option.id in latestPicks()[field].orEmpty()
                        val detail = listOfNotNull(
                            hit.option.takeIf { it.qualify }?.text,
                            softTensions[hit.option.id],
                        ).joinToString(" ").ifEmpty { null }
                        OptionRow(hit.option.label, checked, group.part.label, enabled = true,
                            measurement = if (probe != null && hit == shownHits.first()) probe.result() else Modifier,
                            detail = detail) { tap(hit.option.id) }
                    }
                }
                if (OptionSearch.hasMore(hits, searchPage, pageSize)) {
                    TextButton(onClick = { searchPage++ }) { Text("Show 8 more") }
                }
                Note("Searching never changes what is selected.")
            }
        } else {
            val pickedNow = latestPicks()[field].orEmpty()
            val partsWithRows = file.parts.filter { visit.visible(it.id).isNotEmpty() }
            // Round 4, A4: open only the first relevant group; later groups show a chosen-value summary;
            // "Add a detail" exposes the rest. A folded group stays behind More details unless it already
            // has a saved pick, which surfaces it on this visit (removing the last pick folds it again).
            val firstOpen = partsWithRows.firstOrNull { p ->
                !p.folded || pickedNow.any { file.byId(it)?.part == p.id }
            }?.id
            var moreSeen = false
            for (part in partsWithRows) {
                if (!complete && part.id != firstOpen) continue
                val hasPicked = pickedNow.any { file.byId(it)?.part == part.id }
                val open = (showAllParts || part.id == firstOpen || part.id in openParts || (part.folded && hasPicked)) &&
                    (!part.folded || showAllParts || hasPicked)
                if (!open) {
                    if (part.folded) continue
                    val chosenLabels = pickedNow.mapNotNull { id -> file.byId(id)?.takeIf { it.part == part.id }?.label }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(part.label, style = MaterialTheme.typography.labelLarge)
                            Note(if (chosenLabels.isEmpty()) "Nothing chosen" else chosenLabels.joinToString(", "))
                        }
                        TextButton(onClick = { openParts = openParts + part.id }) {
                            Text(if (chosenLabels.isEmpty()) "Add" else "Change")
                        }
                    }
                    continue
                }
                if (part.folded && !moreSeen) {
                    moreSeen = true
                    Text("More details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                }
                val ids = visit.visible(part.id).let { if (complete) it else it.take(FIRST_FRAME_ROWS) }
                Text(part.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                if (field == "interests" && part.id == "depth") {
                    Note("Specific details kept from the old list; a frequency is set beside each interest.")
                }
                if (part.min > 0) Note("Suggested minimum: ${part.min}")
                if (part.max == 1 && hasPicked) Note("Choosing another here replaces the current pick.")
                ids.forEach { id ->
                    val cur = latestPicks()
                    val checked = id in cur[field].orEmpty()
                    trace?.count("rows")
                    val review = trace.timed("needs_review") {
                        PickerActions.needsReview(id, all, cur, age, relationshipKind)
                    }
                    val option = file.byId(id)
                    val detail = listOfNotNull(
                        option?.let { if (it.qualify) it.text else null },
                        softTensions[id],
                    ).joinToString(" ").ifEmpty { null }
                    OptionRow(option?.label ?: labelOf(id), checked, part.label, enabled = true, review = review,
                        measurement = if (probe != null && part.id == firstOpen && id == ids.first())
                            probe.option(id, checked) else Modifier,
                        detail = detail,
                        legacy = option?.legacy == true) { tap(id) }
                    if (field == "interests" && checked && option != null && option.part != "depth" &&
                        !option.id.startsWith(OptionInterest.LEGACY_PREFIX)) {
                        val key = OptionFit.frequencyOf(cur, frequency, option.id, all)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("How often", modifier = Modifier.padding(end = 8.dp))
                            OptionInterest.SELECTABLE.forEach { choice ->
                                FilterChip(
                                    selected = if (choice.key == OptionInterest.UNSPECIFIED)
                                        key == OptionInterest.UNSPECIFIED || key.isBlank()
                                    else key == choice.key,
                                    onClick = {
                                        val atTap = latestPicks()
                                        undoPicks = atTap; undoFreq = frequency
                                        val edit = OptionFit.setFrequency(atTap, frequency, option.id, choice.key, all)
                                        commit(edit.picks); commitFreq(edit.frequency)
                                    },
                                    label = { Text(choice.label) },
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                            }
                        }
                        if (key == OptionInterest.OFTEN_LEGACY) {
                            Note("Often (legacy): the old wording is kept until you choose a frequency.")
                        }
                    }
                }
                if (!complete) continue
                if (!visit.exhausted(part.id)) {
                    TextButton(onClick = { visit = visit.showMore(part.id) }) { Text("Show 8 more") }
                } else if (ids.isNotEmpty()) Note("That's everything for this question.")
                // Only a true exclusive state blocks; exact blockers are named and Review opens Replace/Cancel.
                val curPart = latestPicks()
                trace.timed("part_conflicts") {
                    OptionFit.conflicts(file, curPart.values.flatten().toSet(), age, relationshipKind,
                        part = part.id, allOptions = all, crossRules = crossRules)
                }.take(4).forEach { c ->
                    Note("\u201c${c.option.label}\u201d is exclusive with ${c.blocking.joinToString(" and ") { "\u2018${labelOf(it)}\u2019" }}.")
                    TextButton(onClick = { conflictId = c.option.id }) { Text("Review") }
                }
            }
            if (complete) {
                if (!showAllParts) {
                    TextButton(onClick = { showAllParts = true }) { Text("Add a detail") }
                } else {
                    TextButton(onClick = { showAllParts = false; openParts = emptySet() }) { Text("Show fewer details") }
                }
                TextButton(onClick = {
                    visit = PickerVisit.start(file, all, latestPicks(), age, relationshipKind, prose,
                        seed = Random.nextLong(), crossRules = crossRules)
                }) { Text("Refresh ideas") }
            }
        }
        }

        if (complete) {
            (undoPicks ?: undoFreq)?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Note("Selection changed.")
                    TextButton(onClick = {
                        undoPicks?.let { previous -> commit(previous) }
                        undoFreq?.let { previous -> commitFreq(previous) }
                        undoPicks = null; undoFreq = null
                    }) { Text("Undo") }
                }
            }
            if (inField.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${inField.size} picked", modifier = Modifier.weight(1f))
                    TextButton(onClick = { confirmClear = true }) { Text("Clear") }
                }
            }
            if (ownNotes.isNotEmpty()) {
                // Round 4, A5a: removing or replacing a choice never touches the field's own words; show them here.
                val first = ownNotes.first().replace(Regex("\\s+"), " ").take(120)
                Note("Your own words in this field stay when choices change: \u201c$first\u201d" +
                    (if (ownNotes.size > 1) " (+${ownNotes.size - 1} more)" else ""))
            }
            // Round 4, A5a: conflict notes show the exact pair; Keep as written, Edit or Archive are explicit choices.
            val openConflicts = conflicts.filterNot { conflictKey(it) in acknowledged }
            if (openConflicts.isNotEmpty()) {
                Text("Saved words and choices that disagree", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp))
                Note("Keep as written, edit or archive one. Nothing is removed for you.")
                openConflicts.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(conflictText(c, ::labelOf), modifier = Modifier.weight(1f))
                        TextButton(onClick = { activeConflict = c }) { Text("Review") }
                    }
                }
            }
            if (onWriteFromPicks != null && inField.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        if (writing) return@OutlinedButton
                        writing = true
                        scope.launch {
                            try { onWriteFromPicks() }
                            catch (e: CancellationException) { throw e }
                            finally { writing = false }
                        }
                    },
                    enabled = !writing,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) { Text(if (writing) "Writing\u2026" else "Write it from my picks") }
            }
        }
    }

    // View chosen: grouped by question, custom and unresolved values included, Remove still available.
    if (chosenOpen) {
        val groups = PickerActions.chosen(latestPicks(), all, age, relationshipKind, frequency)
        val chosenSet = latestPicks().values.flatten().toSet()
        val fieldIds = latestPicks()[field].orEmpty().toSet()
        val askBoth = OptionFit.reviewPairs(chosenSet, all)
            .filter { (a, b) -> a in fieldIds || b in fieldIds }
            .filter { (a, b) -> (a to b) !in keptBoth }
        AlertDialog(
            onDismissRequest = { chosenOpen = false },
            title = { Text("View chosen") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (groups.isEmpty()) Text("Nothing chosen yet.")
                    if (askBoth.isNotEmpty()) {
                        Text("Do both apply?", style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp))
                        askBoth.forEach { (a, b) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("\u201c${labelOf(a)}\u201d and \u201c${labelOf(b)}\u201d", modifier = Modifier.weight(1f))
                                TextButton(onClick = { keptBoth = keptBoth + (a to b) }) { Text("Keep both") }
                            }
                        }
                    }
                    groups.forEach { g ->
                        Text(g.field.replaceFirstChar { it.uppercaseChar() }, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp))
                        g.items.forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.label)
                                    if (item.review) Note("Needs review: the saved detail no longer meets its rule.")
                                }
                                TextButton(onClick = { removeAny(item.id); chosenOpen = false }) { Text("Remove") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chosenOpen = false }) { Text("Done") } },
        )
    }
    removeParent?.let { parent ->
        val cur = latestPicks()
        val deps = PickerActions.dependants(cur, parent, all)
        AlertDialog(
            onDismissRequest = { removeParent = null },
            title = { Text("Remove ${labelOf(parent)}?") },
            text = { Text("This also removes: ${deps.joinToString(", ") { labelOf(it) }}. Nothing is removed until you choose Remove together.") },
            confirmButton = {
                TextButton(onClick = {
                    undoPicks = cur; undoFreq = frequency
                    commit(PickerActions.removeTogether(cur, parent, all))
                    if (field == "interests") {
                        val owner = ownerOf(parent)
                        if (owner != null && owner.second.part != "depth") commitFreq(frequency - parent)
                    }
                    removeParent = null
                }) { Text("Remove together") }
            },
            dismissButton = { TextButton(onClick = { removeParent = null }) { Text("Cancel") } },
        )
    }
    conflictId?.let { cid ->
        val cur = latestPicks()
        val groups = PickerActions.blockers(cid, cur, all, crossRules = crossRules)
        val reasons = groups.values.flatten().mapNotNull { blockerId ->
            com.companionapp.core.OptionRules.ruleReason(cid, blockerId, all, crossRules)
        }.distinct()
        AlertDialog(
            onDismissRequest = { conflictId = null },
            title = { Text("Replace to add ${labelOf(cid)}?") },
            text = {
                Column {
                    groups.forEach { (ownerField, ids) ->
                        Note("${ownerField.replaceFirstChar { it.uppercaseChar() }}: " + ids.joinToString(", ") { labelOf(it) })
                    }
                    reasons.forEach { reason -> Text(reason) }
                    Note("These are exclusive states. Switch removes every blocker and adds this as one action. Undo restores all of it.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    undoPicks = cur; undoFreq = frequency
                    commit(PickerActions.replaceAndAdd(cur, cid, all, crossRules = crossRules))
                    conflictId = null
                }) { Text("Switch (removes blockers)") }
            },
            dismissButton = { TextButton(onClick = { conflictId = null }) { Text("Cancel") } },
        )
    }
    replaceId?.let { rid ->
        val cur = latestPicks()
        val owner = ownerOf(rid)
        val oldIds = if (owner != null) cur[owner.first.field].orEmpty().filter { owner.first.byId(it)?.part == owner.second.part } else emptyList()
        AlertDialog(
            onDismissRequest = { replaceId = null },
            title = { Text("Replace ${oldIds.joinToString(", ") { labelOf(it) }} with ${labelOf(rid)}?") },
            text = { Text("Other details depend on the current choice. Replace swaps both picks and can be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    if (owner != null) {
                        undoPicks = cur; undoFreq = frequency
                        commit(cur + (owner.first.field to (cur[owner.first.field].orEmpty().filterNot { it in oldIds } + rid)))
                    }
                    replaceId = null
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { replaceId = null }) { Text("Cancel") } },
        )
    }
    if (confirmClear) {
        val cur = latestPicks()
        val ids = cur[field].orEmpty()
        val deps = ids.flatMap { PickerActions.dependants(cur, it, all) }.distinct()
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear ${field.replaceFirstChar { it.uppercaseChar() }} picks?") },
            text = {
                Text("This clears ${ids.size} pick${if (ids.size == 1) "" else "s"} in this question only" +
                    (if (deps.isNotEmpty()) " and ${deps.size} dependant${if (deps.size == 1) "" else "s"}" else "") +
                    ". Your words and other questions stay.")
            },
            confirmButton = {
                TextButton(onClick = {
                    undoPicks = cur; undoFreq = frequency
                    onClear()
                    if (field == "interests") commitFreq(emptyMap())
                    confirmClear = false
                }) { Text("Clear picks") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
    linkedRemove?.let { (id, linked) ->
        AlertDialog(
            onDismissRequest = { linkedRemove = null },
            title = { Text("Keep the linked past event?") },
            text = {
                Column {
                    Text("Removing ${labelOf(id)} doesn't erase what happened. This event is linked: " +
                        linked.joinToString(", ") { it.second } + ".")
                    Note("Keep historical event leaves it in their past. Remove linked event removes only that event; a named person is never deleted.")
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        performRemove(id)
                        linkedRemove = null
                    }) { Text("Keep historical event") }
                    TextButton(onClick = {
                        linked.forEach { (eventId, _) -> onRemoveLinkedEvent?.invoke(eventId) }
                        performRemove(id)
                        linkedRemove = null
                    }) { Text("Remove linked event") }
                }
            },
            dismissButton = { TextButton(onClick = { linkedRemove = null }) { Text("Cancel") } },
        )
    }
    activeConflict?.let { c ->
        AlertDialog(
            onDismissRequest = { activeConflict = null },
            title = { Text("Keep, edit or archive?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(conflictText(c, ::labelOf))
                    Note("Both statements stay visible with their sources: the choice comes from your picks, the note from your own words. Keeping leaves both as they are; nothing is removed for you.")
                    Row {
                        TextButton(onClick = {
                            onKeepConflict?.invoke(c)
                            acknowledged = acknowledged + conflictKey(c)
                            activeConflict = null
                        }) { Text("Keep as written") }
                    }
                    when (c.kind) {
                        "note_and_pick" -> Column {
                            Row {
                                TextButton(onClick = {
                                    onUseMyWords?.invoke(c.a)
                                    acknowledged = acknowledged + conflictKey(c)
                                    activeConflict = null
                                }) { Text("Use my words") }
                                TextButton(onClick = {
                                    onArchiveNote?.invoke(c.b)
                                    acknowledged = acknowledged + conflictKey(c)
                                    activeConflict = null
                                }) { Text("Use choice (archive note)") }
                            }
                            TextButton(onClick = { editingConflictNote = c to c.b }) { Text("Edit note") }
                        }
                        "note_and_note" -> Column {
                            Row {
                                TextButton(onClick = {
                                    onArchiveNote?.invoke(c.a)
                                    acknowledged = acknowledged + conflictKey(c)
                                    activeConflict = null
                                }) { Text("Archive first") }
                                TextButton(onClick = {
                                    onArchiveNote?.invoke(c.b)
                                    acknowledged = acknowledged + conflictKey(c)
                                    activeConflict = null
                                }) { Text("Archive second") }
                            }
                            Row {
                                TextButton(onClick = { editingConflictNote = c to c.a }) { Text("Edit first") }
                                TextButton(onClick = { editingConflictNote = c to c.b }) { Text("Edit second") }
                            }
                        }
                        else -> TextButton(onClick = {
                            activeConflict = null
                            chosenOpen = true
                        }) { Text("Open View chosen") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeConflict = null }) { Text("Close") } },
        )
    }
    editingConflictNote?.let { (c, original) ->
        var editText by remember(c, original) { mutableStateOf(original) }
        AlertDialog(
            onDismissRequest = { editingConflictNote = null },
            title = { Text("Edit note") },
            text = { OutlinedTextField(value = editText, onValueChange = { editText = it }, label = { Text("Your words") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = editText.isNotBlank(), onClick = {
                    onEditNote?.invoke(original, editText)
                    acknowledged = acknowledged + conflictKey(c)
                    editingConflictNote = null
                    activeConflict = null
                }) { Text("Save note") }
            },
            dismissButton = { TextButton(onClick = { editingConflictNote = null }) { Text("Cancel") } },
        )
    }
}

private fun conflictKey(c: Facts.Contradiction): String = "${c.kind}|${c.a}|${c.b}"

private fun conflictText(c: Facts.Contradiction, labelOf: (String) -> String): String = when (c.kind) {
    "note_and_pick" -> "Your pick \u201c${labelOf(c.a)}\u201d and your note \u201c${c.b}\u201d disagree"
    "note_and_note" -> "Two notes disagree: \u201c${c.a}\u201d and \u201c${c.b}\u201d"
    else -> "\u201c${labelOf(c.a)}\u201d and \u201c${labelOf(c.b)}\u201d are exclusive states"
}

/** One row with a fixed checkmark slot; checking never reflows neighbours. */
@Composable
internal fun OptionRow(label: String, checked: Boolean, group: String, enabled: Boolean = true,
                       review: Boolean = false, detail: String? = null, legacy: Boolean = false,
                       measurement: Modifier = Modifier,
                       onToggle: () -> Unit) {
    Row(
        measurement.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).semantics {
            contentDescription = "$label, ${if (checked) "checked" else "not checked"}, $group" +
                (if (review) ", needs review" else "") + (if (detail != null) ", $detail" else "")
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(label)
            // Round 4, A4: a label that hides a number, schedule, cause, relationship or judgement shows the
            // full assertion as a qualifying line before the tap commits.
            if (detail != null) Note(detail)
            if (legacy) Note("Old combined wording kept as saved.")
            if (review) Note("Needs review")
        }
    }
}

