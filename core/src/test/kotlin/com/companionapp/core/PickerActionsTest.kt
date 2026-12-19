package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Round 4, A2.2: ambiguous taps are whole actions with Undo; custom and unresolved picks stay visible. */
class PickerActionsTest {
    private fun item(id: String, part: String = "p", label: String = id, aka: List<String> = emptyList(),
                     near: List<String> = emptyList(), far: List<String> = emptyList(),
                     whenRule: OptionWhen = OptionWhen(), text: String = "") =
        OptionItem(id = id, part = part, label = label, text = text.ifBlank { "$label sentence." },
            aka = aka, near = near, far = far, whenRule = whenRule)

    private fun file(field: String = "interests", vararg items: OptionItem, partMax: Int = 0) =
        OptionFile(field = field, status = OptionFile.STATUS_COMPLETE,
            parts = listOf(OptionPart("p", "Choices", max = partMax)), options = items.toList())

    @Test fun ambiguousTapsAreResolvedAsWholeActionsWithUndo() {
        val all = repoBehaviour().options
        val guitar = "interests_music_guitar"
        val detail = "interests_depth_guitar_weekly"
        val picks = mapOf("interests" to listOf(guitar, detail), "home" to listOf("home_lives_alone_only"))
        assertEquals(listOf(detail), PickerActions.dependants(picks, guitar, all))
        val removed = PickerActions.removeTogether(picks, guitar, all)
        assertTrue(removed["interests"].orEmpty().isEmpty())
        assertEquals(picks, PickerActions.undo(picks), "Undo restores the whole action")
        // Round 4, A4: only a true exclusive state blocks; exact blockers are grouped by the field that owns them.
        val blockers = PickerActions.blockers("home_with_partner", picks, all)
        assertEquals(setOf("home"), blockers.keys)
        assertEquals(listOf("home_lives_alone_only"), blockers["home"])
        val replaced = PickerActions.replaceAndAdd(picks, "home_with_partner", all)
        assertTrue("home_lives_alone_only" !in replaced["home"].orEmpty())
        assertTrue("home_with_partner" in replaced["home"].orEmpty())
        assertEquals(picks, PickerActions.undo(picks))
        // A legacy far edge is not a blocker any more.
        val hinted = PickerActions.blockers("work_setup_nine_to_five", mapOf("work" to listOf("work_setup_night_shifts")), all)
        assertTrue(hinted.isEmpty())
    }

    @Test fun customAndUnresolvedPicksAppearInViewChosenWithRemoveAvailable() {
        val f = file(field = "appearance", items = arrayOf(item("glasses", label = "Glasses")))
        val all = mapOf("appearance" to f)
        val picks = PickerActions.addCustom(mapOf("appearance" to listOf("glasses")), "appearance", "Silver ear cuff")
        assertEquals(listOf("glasses", "custom:appearance:Silver ear cuff"), picks["appearance"])
        assertEquals("Silver ear cuff", PickerActions.labelOf("custom:appearance:Silver ear cuff", all))
        assertEquals("imported_unknown_7", PickerActions.labelOf("imported_unknown_7", all))
        assertTrue(PickerActions.needsReview("imported_unknown_7", all, picks, null, "close friend"))
        val chosen = PickerActions.chosen(picks + ("home" to listOf("imported_unknown_7")), all, null, "close friend")
        assertEquals(listOf("home", "appearance"), chosen.map { it.field }, "questions keep their catalogue order")
        assertEquals(2, chosen.last().items.size)
        assertTrue(chosen.first().items.single().review)
    }

    @Test fun searchRanksLabelThenAliasThenTextPagesAndHasNoHiddenCeiling() {
        val label = item("a", label = "Night baker")
        val alias = item("b", label = "Early riser", aka = listOf("night owl"))
        val text = item("c", label = "Quiet", text = "Works the night shift.")
        val many = (1..120).map { item("n$it", label = "Night idea $it") }
        val f = file(items = (listOf(label, alias, text) + many).toTypedArray())
        val hits = OptionSearch.results(f, emptyMap(), null, "close friend", "  NIGHT ")
        // Labels (label plus 120 "Night idea" labels) come first, then the alias, then the text match.
        assertEquals(label.id, hits.first().option.id)
        assertEquals(OptionSearch.MatchKind.LABEL, hits.first().kind)
        assertEquals(121, hits.count { it.kind == OptionSearch.MatchKind.LABEL })
        assertEquals(OptionSearch.MatchKind.ALIAS, hits.first { it.option.id == alias.id }.kind)
        assertEquals(OptionSearch.MatchKind.TEXT, hits.first { it.option.id == text.id }.kind)
        val aliasIndex = hits.indexOfFirst { it.option.id == alias.id }
        val textIndex = hits.indexOfFirst { it.option.id == text.id }
        assertTrue(aliasIndex < textIndex && aliasIndex == 121 && textIndex == 122)
        assertEquals(123, hits.size, "no hidden 100-result ceiling")
        val page0 = OptionSearch.page(hits, 0)
        val page1 = OptionSearch.page(hits, 1)
        assertEquals(8, page0.size)
        assertTrue(OptionSearch.hasMore(hits, 0))
        assertTrue(page0.none { it.option.id in page1.map { p -> p.option.id } }, "paged results are stable and disjoint")
        val grouped = OptionSearch.grouped(f, hits.take(8))
        assertEquals("p", grouped.single().part.id)
        assertTrue(OptionSearch.results(f, emptyMap(), null, "close friend", "   ").isEmpty())
    }
}
