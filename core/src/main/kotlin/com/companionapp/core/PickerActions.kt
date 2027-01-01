package com.companionapp.core

/** Round 4, A2.2: the exact outcomes for ambiguous taps, kept pure so they can be tested. */
object PickerActions {
    /** Values an id depends on: changing or removing it affects these children (e.g. an interest's depth or optional detail). */
    fun dependants(picks: Map<String, List<String>>, id: String, all: Map<String, OptionFile>): List<String> {
        val owner = all.values.firstOrNull { it.byId(id) != null } ?: return emptyList()
        val selected = picks.values.flatten().toSet()
        val attached = owner.options.filter { o ->
            o.id in selected && o.id != id && o.whenRule.needsAny == listOf(id)
        }.map { it.id }
        // Round 4, A4: old generated depth ids are frequency variants of their interest and go with it.
        val legacy = if (owner.field == "interests") OptionInterest.legacyIds(id).filter { it in selected } else emptyList()
        return (attached + legacy).distinct()
    }

    /** Options that block [id] through a true exclusive state, grouped by the field that owns each blocker. */
    fun blockers(
        id: String,
        picks: Map<String, List<String>>,
        all: Map<String, OptionFile>,
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): Map<String, List<String>> {
        if (OptionRules.find(id, all) == null) return emptyMap()
        val out = linkedMapOf<String, MutableList<String>>()
        for ((field, ids) in picks) {
            for (pid in ids) {
                if (pid != id && OptionRules.exclusive(pid, id, all, crossRules)) {
                    out.getOrPut(field) { mutableListOf() }.add(pid)
                }
            }
        }
        return out
    }

    /** Remove the selected parent and every attached child together (never a partial removal). */
    fun removeTogether(picks: Map<String, List<String>>, id: String, all: Map<String, OptionFile>): Map<String, List<String>> {
        val owner = all.values.firstOrNull { it.byId(id) != null } ?: return picks
        val drop = setOf(id) + dependants(picks, id, all)
        val current = picks[owner.field].orEmpty()
        return picks + (owner.field to current.filterNot { it in drop })
    }

    /** Replace applies all cross-field removals and the addition in one action. */
    fun replaceAndAdd(
        picks: Map<String, List<String>>,
        id: String,
        all: Map<String, OptionFile>,
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): Map<String, List<String>> {
        val option = all.values.firstNotNullOfOrNull { it.byId(id) } ?: return picks
        val owners = blockers(id, picks, all, crossRules)
        var out = picks
        for ((field, ids) in owners) out = out + (field to out[field].orEmpty().filterNot { it in ids })
        val owner = all.values.firstOrNull { it.byId(id) != null } ?: return out
        val part = owner.part(option.part)
        if (part != null && part.max == 1) {
            out = out + (owner.field to out[owner.field].orEmpty().filterNot { existing ->
                owner.byId(existing)?.part == option.part
            })
        }
        return out + (owner.field to (out[owner.field].orEmpty() + id))
    }

    /** Undo restores the whole action: the exact previous picks map and its ordering. */
    fun undo(previous: Map<String, List<String>>): Map<String, List<String>> = previous

    /** Add "[text]" as a local custom detail in the current question; searches never change selections. */
    fun addCustom(picks: Map<String, List<String>>, field: String, text: String): Map<String, List<String>> {
        val value = text.trim()
        if (value.isEmpty()) return picks
        val id = "custom:$field:$value"
        val current = picks[field].orEmpty()
        if (current.any { it.equals(id, ignoreCase = true) }) return picks
        return picks + (field to (current + id))
    }

    /** The label shown for a saved pick: catalogue label, local custom detail, old generated wording, or the raw id. */
    fun labelOf(id: String, all: Map<String, OptionFile>): String {
        if (id.startsWith("custom:")) return id.substringAfterLast(':').trim().ifBlank { id }
        return OptionRules.find(id, all)?.label ?: id
    }

    /** A saved pick that the current catalogue cannot place, or that now fails a rule: Needs review. */
    fun needsReview(id: String, all: Map<String, OptionFile>, picks: Map<String, List<String>>,
                    age: Int?, relationshipKind: String): Boolean {
        if (id.startsWith("custom:")) return false
        val o = OptionRules.find(id, all) ?: return true
        val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
        val ageOk = age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))
        val needsOk = o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in picks.values.flatten() }
        val kindOk = o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind }
        return !(ageOk && needsOk && kindOk)
    }

    /** View chosen: every saved pick grouped by question, including custom and unresolved imported values. */
    data class ChosenGroup(val field: String, val items: List<ChosenItem>)
    data class ChosenItem(val id: String, val label: String, val review: Boolean)

    fun chosen(
        picks: Map<String, List<String>>, all: Map<String, OptionFile>, age: Int?, relationshipKind: String,
        frequency: Map<String, String> = emptyMap(),
    ): List<ChosenGroup> {
        val fields = (OptionCatalog.FIELDS.filter { it in picks } + picks.keys.filter { it !in OptionCatalog.FIELDS }).distinct()
        return fields.mapNotNull { field ->
            val ids = picks[field].orEmpty()
            if (ids.isEmpty()) null
            else ChosenGroup(field, ids.map { id ->
                var label = labelOf(id, all)
                if (field == "interests") {
                    val key = OptionFit.frequencyOf(picks, frequency, id, all)
                    // An old generated depth id already carries "often/weekly/daily" in its own old label.
                    if (key.isNotBlank() && !id.startsWith(OptionInterest.LEGACY_PREFIX))
                        label += " \u00b7 " + OptionInterest.label(key)
                }
                ChosenItem(id, label, needsReview(id, all, picks, age, relationshipKind))
            })
        }
    }
}
