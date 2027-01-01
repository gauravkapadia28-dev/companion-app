package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.OptionFile
import com.companionapp.core.Routine
import com.companionapp.core.TimetableEdit
import com.companionapp.core.WeekActivity
import com.companionapp.core.WeekContent
import com.companionapp.core.WeekEdit
import com.companionapp.core.WeekKinds
import com.companionapp.core.WeekKindsHours
import com.companionapp.core.WeekLegacy
import com.companionapp.core.WeekLinks
import com.companionapp.core.WeekOption
import com.companionapp.core.WeekPlan
import com.companionapp.core.WeekRoutine
import com.companionapp.core.WeekSearch
import com.companionapp.core.WeekSide
import com.companionapp.core.WeekSideDef
import com.companionapp.core.WeekStarter
import com.companionapp.core.Weeks

/** What a "the activity already exists" offer is about. */
private sealed interface Offer {
    val activityId: String
    data class FromStarter(val starter: WeekStarter, override val activityId: String) : Offer
    data class FromOption(val option: WeekOption, override val activityId: String) : Offer
}

/**
 * Round 4, A3: "What fills their week?" made of activities. One question with eight entrances, starters
 * with their own undo, activity cards keyed by persistent ids, every question optional, groups that take
 * "In my own words", a single "Anything else they do regularly?" list, and "Other week details" for old
 * facts without an unambiguous owner. Every change is draft-only until the screen's Save; Undo restores the
 * whole group. The legacy projection is shown read-only until the first accepted save.
 */
@Composable
fun WeekSection(
    app: CompanionApp,
    card: CharacterCard,
    latest: () -> CharacterCard,
    onCard: (CharacterCard) -> Unit,
    onEditHours: ((String) -> Unit)? = null,
) {
    val content = app.behaviour.weekContent
    val options = app.behaviour.options
    if (!content.isUsable) return
    val version by app.store.changes.collectAsState()
    val current = latest()
    val plan = WeekLegacy.preview(current, content, options)
    val legacyPreview = current.week == null && current.picks["work"].orEmpty().isNotEmpty()
    val routine = remember(version) { runCatching { app.engine.life.records.routine() }.getOrNull() }
    val links = remember(version) { WeekLinks.read(app.store) }
    val saved = remember(version) { app.engine.life.timetable() }
    // A last day that has gone by makes it past, even when it was saved ahead of time; an overnight last shift stays active until it ends.
    fun isPast(a: WeekActivity) = if (a.lastDay.isNotBlank())
        TimetableEdit.isPastAt(saved, a.id, app.clock.zoned(app.clock.now()).toLocalDateTime()) else a.past

    var undoPlan by remember { mutableStateOf<WeekPlan?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var showAllStarters by remember { mutableStateOf(false) }
    var showAllHits by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var proseHint by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<Offer?>(null) }
    var typeChange by remember { mutableStateOf<WeekEdit.TypeChange?>(null) }
    var removal by remember { mutableStateOf<WeekEdit.Removal?>(null) }
    var promote by remember { mutableStateOf<WeekSide?>(null) }
    var assign by remember { mutableStateOf<String?>(null) }

    fun setPlan(next: WeekPlan, undoable: Boolean = true) {
        if (undoable) undoPlan = plan
        onCard(latest().copy(week = next))
    }

    /** The plan to add to: a new ID never repeats one that an undone change used. */
    fun planForNew() = WeekEdit.withReservedIds(app.store, plan)

    fun undoAll() {
        undoPlan?.let { onCard(latest().copy(week = it)) }
        undoPlan = null
    }

    fun chooseOption(option: WeekOption) {
        val base = planForNew()
        val res = WeekSearch.choose(base, option, content, options)
        if (res.offerExisting) offer = Offer.FromOption(option, res.activityId)
        else if (res.plan != base) {
            setPlan(res.plan)
            // A specific role goes straight to its detail card; a side joins the list below.
            editingId = if (option.kind == Weeks.SIDE_KIND) null else res.activityId.takeIf { it.isNotBlank() }
            query = ""
        }
    }

    fun openKind(kind: String, title: String) {
        val (next, id) = WeekEdit.addActivity(planForNew(), kind, title)
        setPlan(next)
        editingId = id
        addOpen = false
        query = ""
    }

    fun chooseStarter(starter: WeekStarter) {
        val res = WeekEdit.useStarter(planForNew(), starter, content)
        if (res.offerExisting) offer = Offer.FromStarter(starter, res.activityId)
        else {
            setPlan(res.plan)
            editingId = res.activityId
            addOpen = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (legacyPreview) {
            Note("Read from the earlier setup. Nothing is written until you save; you can edit or remove anything below.")
        }
        if (undoPlan != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Note("Week changed.")
                TextButton(onClick = { undoAll() }) { Text("Undo") }
            }
        }

        // One question, eight entrances; when prose already leads, an optional Add an activity instead.
        val leadWithProse = current.work.isNotBlank() && plan.activities.isEmpty() && !addOpen
        if (leadWithProse) {
            Text("What fills their week?", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Note("Your own words come first. Nothing is guessed from them. Add activities if you want more structure later.")
            OutlinedButton(onClick = { addOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Add an activity") }
        } else if (addOpen || plan.activities.isEmpty() || query.isNotBlank()) {
            Text("What fills their week?", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            ChipGroup {
                content.entrances.forEach { e ->
                    FilterChip(selected = false, onClick = { openKind(e.kind, e.title.ifBlank { e.label }) }, label = { Text(e.label) })
                }
                FilterChip(selected = false, onClick = { openKind(WeekKinds.OTHER, "Something else") }, label = { Text("Something else") })
                FilterChip(selected = false, onClick = { proseHint = true }, label = { Text("Write it myself") })
            }
            if (proseHint) Note("Write it in their own words above. It stays as written, not an activity.")
            Field("Search or add", query, { query = it; showAllHits = false }, hint = "college, nurse, books, driving, retired\u2026")
        } else {
            OutlinedButton(onClick = { addOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("Add an activity") }
        }

        // Search: local results with their own paths; choosing a role goes to its detail card.
        if (query.isNotBlank()) {
            val result = remember(query, plan, version) { WeekSearch.search(content, options, query) }
            if (result.entrances.isNotEmpty()) {
                ChipGroup {
                    result.entrances.forEach { e ->
                        FilterChip(selected = false, onClick = { openKind(e.kind, e.title.ifBlank { e.label }) },
                            label = { Text("Start with ${e.label}") })
                    }
                }
            }
            val shown = if (showAllHits) result.hits else result.hits.take(8)
            if (result.hits.isEmpty()) Note("Nothing matches yet. Add it in your own words below.")
            shown.forEach { hit ->
                SummaryRow(title = hit.option.label, summary = "${hit.path} \u00b7 ${hit.option.meaning}",
                    onClick = { chooseOption(hit.option) })
            }
            if (result.hits.size > 8 && !showAllHits) TextButton(onClick = { showAllHits = true }) { Text("Show 8 more") }
            if (result.hits.isNotEmpty()) Note("Searching never changes anything saved.")
            if (result.suggestCustom) {
                OutlinedButton(onClick = { openKind(WeekKinds.OTHER, query.trim()) }) {
                    Text("Add \"${query.trim()}\"")
                }
            }
        }

        // Start with a detail: four rows first, then Show more; separate from search results.
        if (query.isBlank() && editingId == null) {
            Text("Start with a detail", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            val starters = if (showAllStarters) content.starters else content.starters.take(4)
            starters.forEach { s ->
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    OptionRow(label = s.label, checked = WeekEdit.starterChecked(plan, s), group = "Start with a detail") { chooseStarter(s) }
                    Note(s.row + " \u00b7 " + s.detail)
                }
            }
            if (content.starters.size > 4) {
                TextButton(onClick = { showAllStarters = !showAllStarters }) { Text(if (showAllStarters) "Show fewer" else "Show more") }
            }
        }
        // Activity cards in creation order; the first is only the lead for summaries.
        if (editingId == null) {
            plan.activities.forEachIndexed { index, activity ->
                ActivityCard(
                    content = content, activity = activity, past = isPast(activity), index = index, routine = routine, links = links,
                    onEdit = { editingId = activity.id },
                    onMoveUp = { setPlan(WeekEdit.moveUp(plan, activity.id)) },
                    onRemove = { removal = WeekEdit.removalPreview(plan, activity.id, links, routine) },
                    onEditHours = onEditHours,
                )
            }
            if (plan.activities.isNotEmpty()) {
                OutlinedButton(onClick = { addOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text("Add another activity")
                }
                Note("The first activity leads summaries. Each activity keeps its own questions.")
            }
        }

        // The activity editor for the open card.
        editingId?.let { id ->
            val activity = plan.activity(id)
            if (activity == null) editingId = null
            else WeekActivityEditor(
                content = content, options = options, plan = plan, activity = activity, past = isPast(activity), links = links, routine = routine,
                onPlan = { setPlan(it) },
                onDone = { editingId = null },
                onChangeType = { newKind -> typeChange = WeekEdit.changeType(plan, id, newKind, content, links, routine, latest().work) },
                onRemove = { removal = WeekEdit.removalPreview(plan, id, links, routine) },
            )
        }

        // Anything else they do regularly? Once, below all activities.
        if (editingId == null) {
            AnythingElse(content = content, plan = plan, onPlan = { setPlan(it) },
                onAdd = { setPlan(WeekEdit.addSide(planForNew(), it)) }, onPromote = { promote = it })
        }

        // Other week details: old facts with more than one possible owner, or no known owner.
        if (editingId == null && plan.unassigned.isNotEmpty()) {
            Text("Other week details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Note("Saved details with no clear owner. Assign or remove each one; nothing is guessed.")
            plan.unassigned.forEach { detail ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(detail.text, modifier = Modifier.weight(1f))
                    TextButton(onClick = { assign = detail.id }) { Text("Assign") }
                    TextButton(onClick = { setPlan(WeekEdit.removeDetail(plan, detail.id)) }) { Text("Remove") }
                }
            }
        }
        if (undoPlan != null) {
            TextButton(onClick = { undoAll() }) { Text("Undo") }
        }
    }
    // ---- dialogs ----
    offer?.let { o ->
        val existing = plan.activity(o.activityId)
        AlertDialog(
            onDismissRequest = { offer = null },
            title = { Text("The activity already exists") },
            text = {
                Column {
                    Text((existing?.title ?: "That activity") + " already holds these details.")
                    Note("We won't create a duplicate. Add the detail there, or add a separate activity with a label.")
                }
            },
            confirmButton = {
                Column {
                    TextButton(onClick = {
                        val next = when (o) {
                            is Offer.FromStarter -> WeekEdit.addStarterTo(plan, o.activityId, o.starter, content)
                            is Offer.FromOption -> WeekEdit.addChoice(plan, o.activityId, o.option, content)
                        }
                        setPlan(next)
                        editingId = o.activityId
                        offer = null
                        query = ""
                    }) { Text("Add to ${existing?.title ?: "the existing activity"}") }
                    TextButton(onClick = {
                        val res = when (o) {
                            is Offer.FromStarter -> WeekEdit.addStarterSeparate(planForNew(), o.starter, content)
                                .let { WeekEdit.ChooseResult(it.plan, it.activityId, created = it.created) }
                            is Offer.FromOption -> WeekEdit.chooseSeparate(planForNew(), o.option, content)
                        }
                        setPlan(res.plan)
                        editingId = res.activityId
                        offer = null
                        query = ""
                    }) { Text("Add separate activity") }
                }
            },
            dismissButton = { TextButton(onClick = { offer = null }) { Text("Cancel") } },
        )
    }

    typeChange?.let { tc ->
        AlertDialog(
            onDismissRequest = { typeChange = null },
            title = { Text("Change this activity's type?") },
            text = {
                Column {
                    tc.lines.forEach { Note(it) }
                    tc.proseNote?.let { Note(it) }
                    Note("Nothing changes until you confirm. Cancel changes nothing.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    setPlan(tc.plan)
                    typeChange = null
                }) { Text("Change type") }
            },
            dismissButton = { TextButton(onClick = { typeChange = null }) { Text("Cancel") } },
        )
    }

    removal?.let { rm ->
        AlertDialog(
            onDismissRequest = { removal = null },
            title = { Text("Remove ${rm.activity?.title ?: "this activity"}?") },
            text = {
                Column {
                    rm.lines.forEach { Note(it) }
                    if (rm.blocks.isNotEmpty()) Note("Saving will unlink these blocks and keep their hours and labels. Edit or delete the blocks in Routine and hours.")
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        setPlan(rm.plan)
                        removal = null
                    }) { Text("Remove activity") }
                }
            },
            dismissButton = { TextButton(onClick = { removal = null }) { Text("Cancel") } },
        )
    }
    promote?.let { side ->
        AlertDialog(
            onDismissRequest = { promote = null },
            title = { Text("Which group does this belong under?") },
            text = {
                Column {
                    Text(side.label + " \u00b7 " + side.meaning)
                    Note("It keeps its wording and leaves this list, so it only appears once.")
                    ChipGroup {
                        WeekKinds.ALL.forEach { k ->
                            FilterChip(selected = false, onClick = {
                                setPlan(WeekEdit.promoteSide(planForNew(), side.instanceId, k, content))
                                promote = null
                            }, label = { Text(if (k == WeekKinds.OTHER) "Something else" else WeekKinds.path(k)) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { promote = null }) { Text("Cancel") } },
        )
    }

    assign?.let { detailId ->
        val detail = plan.unassigned.firstOrNull { it.id == detailId }
        AlertDialog(
            onDismissRequest = { assign = null },
            title = { Text("Assign this detail?") },
            text = {
                Column {
                    detail?.let { Text(it.text) }
                    Note("Choose the activity it belongs to. Only compatible details are attached.")
                    ChipGroup {
                        plan.activities.forEach { a ->
                            FilterChip(selected = false, onClick = {
                                val d = detail ?: return@FilterChip
                                val part = options["work"]?.byId(d.source)?.part.orEmpty()
                                val qid = WeekLegacy.compatibleQuestion(a.kind, part) ?: WeekLegacy.LEGACY_QUESTION_ID
                                setPlan(WeekEdit.assignDetail(plan, d.id, a.id, qid, content))
                                assign = null
                            }, label = { Text(a.title) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { assign = null }) { Text("Cancel") } },
        )
    }
}

/** One collapsed activity card: title, one line of chosen details, optional Routine link, Edit, Move up. */
@Composable
private fun ActivityCard(
    content: WeekContent, activity: WeekActivity, past: Boolean, index: Int, routine: Routine?, links: WeekLinks,
    onEdit: () -> Unit, onMoveUp: () -> Unit, onRemove: () -> Unit,
    onEditHours: ((String) -> Unit)? = null,
) {
    val blocks = WeekRoutine.refs(activity.id, routine, links)
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onEdit)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (activity.label.isBlank()) activity.title else "${activity.title} \u00b7 ${activity.label}",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (index > 0) TextButton(onClick = onMoveUp) { Text("Move up") }
            }
            Note(WeekKinds.path(activity.kind) + (if (past) " \u00b7 past period" else ""))
            Text(WeekEdit.activityLine(activity))
            when (links.modeFor(activity.id)) {
                WeekKindsHours.VARIES -> Note("Hours vary; no fixed timetable.")
                WeekKindsHours.NO_FIXED -> Note("No fixed hours.")
            }
            if (blocks.isNotEmpty()) Note("Routine link: " + blocks.joinToString(", ") { it.label })
            if (past) Note(activity.pastNote.ifBlank { "An earlier period." } + " It does not set current availability.")
            Row {
                TextButton(onClick = onEdit) { Text("Edit") }
                if (onEditHours != null) TextButton(onClick = { onEditHours(activity.id) }) { Text("Edit hours") }
                TextButton(onClick = onRemove) { Text("Remove") }
            }
        }
    }
}

/** "Anything else they do regularly?": the 30 kept sides grouped by action, once below all activities. */
@Composable
private fun AnythingElse(content: WeekContent, plan: WeekPlan, onPlan: (WeekPlan) -> Unit,
                         onAdd: (WeekSideDef) -> Unit, onPromote: (WeekSide) -> Unit) {
    Text("Anything else they do regularly?", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    Note("Grouped by what it is. Stored wording stays as it is; no income is inferred when it isn't mentioned.")
    plan.also.forEach { side ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(side.label)
                Note(side.meaning)
            }
            TextButton(onClick = { onPromote(side) }) { Text("Move to its own activity") }
            TextButton(onClick = { onPlan(WeekEdit.removeSide(plan, side.instanceId)) }) { Text("Remove") }
        }
    }
    content.sideGroups().forEach { (group, defs) ->
        val visible = defs.filter { d -> plan.also.any { it.id == d.id } || !WeekEdit.sideRepresented(plan, d) }
        if (visible.isNotEmpty()) {
            val hasSelected = visible.any { d -> plan.also.any { it.id == d.id } }
            var open by remember(group) { mutableStateOf(!content.isGroupCollapsed(group) || hasSelected) }
            if (open) {
                if (group != "No extras") {
                    Text(group, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                }
                ChipGroup {
                    visible.forEach { def ->
                        val chosen = plan.also.any { it.id == def.id }
                        // Round 4, A-D2: a qualifying side shows its full stored assertion before the tap commits.
                        Column {
                            FilterChip(selected = chosen, onClick = {
                                if (chosen) onPlan(WeekEdit.removeSide(plan, plan.also.first { it.id == def.id }.instanceId))
                                else onAdd(def)
                            }, label = { Text(def.label) })
                            if (def.qualify) Note(def.meaning)
                        }
                    }
                }
            } else {
                TextButton(onClick = { open = true }) { Text("Show $group (${visible.size})") }
            }
        }
    }
}

/**
 * The open activity: first choice opens the relevant questions only, every question is optional, each group
 * takes "In my own words", and Done returns to the list with Add another activity.
 */
@Composable
private fun WeekActivityEditor(
    content: WeekContent, options: Map<String, OptionFile>, plan: WeekPlan, activity: WeekActivity, past: Boolean,
    links: WeekLinks, routine: Routine?,
    onPlan: (WeekPlan) -> Unit, onDone: () -> Unit,
    onChangeType: (String) -> Unit, onRemove: () -> Unit,
) {
    val blocks = WeekRoutine.refs(activity.id, routine, links)
    var typeOpen by remember(activity.id) { mutableStateOf(false) }
    val pages = remember(activity.id) { mutableStateMapOf<String, Int>() }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Editing " + activity.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onDone) { Text("Done") }
            }
            Note("Every question is optional. One tap on a chosen detail removes it in place. Save commits the current form or choices; before Save, they remain a draft on this phone.")
            Field("Title", activity.title, { onPlan(WeekEdit.rename(plan, activity.id, it)) })
            Field("Optional label", activity.label, { onPlan(WeekEdit.rename(plan, activity.id, activity.title, it)) },
                hint = "e.g. Evenings, when two are alike")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { typeOpen = !typeOpen }) { Text("Change type (" + WeekKinds.path(activity.kind) + ")") }
                TextButton(onClick = onRemove) { Text("Remove activity") }
            }
            if (typeOpen) {
                ChipGroup {
                    WeekKinds.ALL.filter { it != activity.kind }.forEach { k ->
                        FilterChip(selected = false, onClick = { typeOpen = false; onChangeType(k) },
                            label = { Text(if (k == WeekKinds.OTHER) "Something else" else WeekKinds.path(k)) })
                    }
                }
            }
            when (links.modeFor(activity.id)) {
                WeekKindsHours.VARIES -> Note("Hours vary; no fixed timetable.")
                WeekKindsHours.NO_FIXED -> Note("No fixed hours.")
            }
            if (blocks.isNotEmpty()) Note("Routine link: " + blocks.joinToString(", ") { it.label })
            Note("Hours are edited on Routine and hours; this card only shows what is linked.")
            if (past) Note("Past period: " + activity.pastNote.ifBlank { "an earlier period" } + ". It does not set current availability.")

            val questions = content.questionsFor(activity.kind)
            if (questions.isEmpty()) {
                // Something else: a custom title, optional details and a feeling, all in the owner's own words.
                listOf("other" to "What fills their week?", "other_feeling" to "How does it feel?").forEach { (qid, label) ->
                    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    CustomGroup(plan, activity, qid, label, content, onPlan)
                }
            }
            // Round 4, A-D2: keep one stable option order for this visit, so a selected chip never moves or
            // re-sorts under an older/newer marker as choices change.
            val order = remember(activity.id) { mutableStateMapOf<String, List<WeekOption>>() }
            questions.forEach { q ->
                val all = order.getOrPut(q.id) { content.orderedOptionsFor(q.id, options, activity) }
                val page = pages[q.id] ?: 0
                Text(q.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                if (q.optional) Note("Optional extra, only for paid employment.")
                if (all.isEmpty()) Note("No fixed choices for this one; use In my own words.")
                all.take((page + 1) * 8).forEach { o ->
                    val chosen = activity.choices.firstOrNull { it.id == o.id && it.questionId == q.id }
                    OptionRow(label = o.label, checked = chosen != null, group = q.label) {
                        onPlan(
                            if (chosen != null) WeekEdit.removeChoice(plan, activity.id, chosen.instanceId)
                            else WeekEdit.addChoice(plan, activity.id, o, content)
                        )
                    }
                    Note(o.meaning)
                    if (content.disciplineMismatch(activity, o)) Note("Usually for a different subject or role")
                }
                if (all.size > (page + 1) * 8) TextButton(onClick = { pages[q.id] = page + 1 }) { Text("Show 8 more") }
                // A choice the bundle no longer knows never disappears from the card.
                activity.choices.filter { c -> c.questionId == q.id && all.none { it.id == c.id } }.forEach { c ->
                    OptionRow(label = c.label.ifBlank { c.id }, checked = true, group = q.label, review = true) {
                        onPlan(WeekEdit.removeChoice(plan, activity.id, c.instanceId))
                    }
                    Note(c.meaning.ifBlank { "Saved detail." })
                }
                CustomGroup(plan, activity, q.id, q.label, content, onPlan)
            }
            // Round 4, A-D2: legacy/from-earlier choices stay visible, readable and removable; they are
            // never offered afresh and never silently dropped from an old profile.
            val knownQuestions = questions.map { it.id }.toSet()
            val earlier = activity.choices.filter { it.questionId == WeekLegacy.LEGACY_QUESTION_ID || it.questionId !in knownQuestions }
            if (earlier.isNotEmpty()) {
                Text("From earlier setup", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Note("Saved wording from an earlier release. Kept as written; remove any detail you no longer need.")
                earlier.forEach { c ->
                    OptionRow(label = c.label.ifBlank { c.id }, checked = true, group = "From earlier setup", review = true) {
                        onPlan(WeekEdit.removeChoice(plan, activity.id, c.instanceId))
                    }
                    Note(c.meaning.ifBlank { "Saved detail." })
                }
            }
            Field("Saved narrative (never turned into hours)", activity.narrative,
                { onPlan(WeekEdit.setNarrative(plan, activity.id, it)) }, minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDone) { Text("Done") }
                if (activity.choices.isEmpty() && activity.custom.isEmpty()) {
                    TextButton(onClick = onDone) { Text("Skip for now") }
                }
            }
            if (activity.choices.isEmpty() && activity.custom.isEmpty()) Note("Skipped for this visit only; nothing is hidden for good.")
            Note("Done returns to the list; Add another activity sits there.")
        }
    }
}

/** One group's "In my own words": entries have their own ids, removed in place, optional like every question. */
@Composable
private fun CustomGroup(
    plan: WeekPlan, activity: WeekActivity, questionId: String, label: String,
    content: WeekContent, onPlan: (WeekPlan) -> Unit,
) {
    var open by remember(activity.id, questionId) { mutableStateOf(false) }
    var text by remember(activity.id, questionId) { mutableStateOf("") }
    activity.custom.filter { it.questionId == questionId }.forEach { c ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(c.text, modifier = Modifier.weight(1f))
            TextButton(onClick = { onPlan(WeekEdit.removeCustom(plan, activity.id, c.id)) }) { Text("Remove") }
        }
    }
    if (open) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Field("In my own words: $label", text, { text = it })
            }
            TextButton(onClick = {
                val value = text.trim()
                if (value.isNotEmpty()) onPlan(WeekEdit.addCustom(plan, activity.id, questionId, value, content))
                text = ""
                open = false
            }) { Text("Add") }
        }
    } else {
        TextButton(onClick = { open = true }) { Text("In my own words") }
    }
}
