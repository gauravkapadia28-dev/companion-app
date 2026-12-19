package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 4, A2.1: the visible order belongs to one visit and never moves under a tap. */
class PickerVisitTest {
    private fun item(id: String, part: String = "p", label: String = id, aka: List<String> = emptyList(),
                     near: List<String> = emptyList(), far: List<String> = emptyList(),
                     whenRule: OptionWhen = OptionWhen(), text: String = "") =
        OptionItem(id = id, part = part, label = label, text = text.ifBlank { "$label sentence." },
            aka = aka, near = near, far = far, whenRule = whenRule)

    private fun file(field: String = "interests", vararg items: OptionItem, partMax: Int = 0) =
        OptionFile(field = field, status = OptionFile.STATUS_COMPLETE,
            parts = listOf(OptionPart("p", "Choices", max = partMax)), options = items.toList())

    @Test fun theVisitShowsEightStableChoicesAndAppendsMoreWithoutMovingAnything() {
        val opts = (1..20).map { item("i$it") }
        val f = file(items = opts.toTypedArray())
        val visit = PickerVisit.start(f, mapOf("interests" to f), emptyMap(), null, "close friend")
        assertEquals((1..8).map { "i$it" }, visit.visible("p"))
        val more = visit.showMore("p")
        assertEquals((1..8).map { "i$it" }, more.visible("p").take(8), "already visible ids never move")
        assertEquals((1..16).map { "i$it" }, more.visible("p"))
        val last = more.showMore("p")
        assertEquals((1..20).map { "i$it" }, last.visible("p"))
        assertTrue(last.exhausted("p"))
        assertFalse(visit.exhausted("p"))
    }

    @Test fun checkingAndUncheckingNeverChangesTheVisibleOrderAndRapidABAEndsWithB() {
        val f = file(field = "appearance", items = arrayOf(item("A", label = "Glasses"), item("B", label = "Freckles")))
        val all = mapOf("appearance" to f)
        val visit = PickerVisit.start(f, all, emptyMap(), null, "close friend")
        assertEquals(listOf("A", "B"), visit.visible("p"))
        // Rapid A, B, A: each tap acts on the current state, so the last A deselects it.
        val afterA = OptionFit.togglePick(emptyMap(), "A", all)
        val afterB = OptionFit.togglePick(afterA, "B", all)
        val afterAgainA = OptionFit.togglePick(afterB, "A", all)
        assertEquals(listOf("B"), afterAgainA["appearance"])
        assertEquals(listOf("A", "B"), visit.visible("p"), "the rendered order did not move")
        val unchecked = OptionFit.togglePick(afterAgainA, "B", all)
        assertTrue(unchecked["appearance"].orEmpty().isEmpty())
        assertEquals("B", visit.visible("p")[1], "second tap deselects in place")
    }

    @Test fun orderIsDirectFactsThenNearThenAuthoredAndNewSuggestionsOnlyAppend() {
        val direct = item("p_direct", label = "Pottery", aka = listOf("ceramics"))
        val near = item("p_near", label = "Clay", near = listOf("p_seen"))
        val seen = item("p_seen", label = "Sketching")
        val other = item("p_other", label = "Chess")
        val f = file(items = arrayOf(other, near, seen, direct))
        val picks = mapOf("interests" to listOf("p_seen"))
        val visit = PickerVisit.start(f, mapOf("interests" to f), picks, null, "close friend", prose = "She loves ceramics")
        assertEquals(listOf("p_direct", "p_near", "p_other", "p_seen"), visit.visible("p"),
            "direct fact match first, then near matches, then authored order; the selected item stays in place")
        assertTrue("p_seen" in visit.visible("p"))
        val dependent = item("p_depth", label = "Weekly", whenRule = OptionWhen(needsAny = listOf("p_seen")))
        val f2 = f.copy(options = f.options + dependent)
        val before = PickerVisit.start(f2, mapOf("interests" to f2), emptyMap(), null, "close friend")
        assertFalse("p_depth" in before.order["p"].orEmpty(), "hard prerequisite hides it before the parent")
        val after = before.withNewEligible(f2, mapOf("interests" to f2), mapOf("interests" to listOf("p_seen")), null, "close friend")
        assertEquals(before.order["p"], after.order["p"].orEmpty().take(before.order["p"]!!.size))
        assertTrue("p_depth" in after.order["p"].orEmpty(), "revealed after the parent is picked")
    }

    @Test fun hardEligibilityIsNeverBypassedAndSelectedDetailsStayVisibleAsNeedsReview() {
        val young = item("p_young", label = "Has young kids", whenRule = OptionWhen(ageMin = 25))
        val normal = item("p_normal", label = "Lives alone")
        val f = file(field = "home", items = arrayOf(young, normal))
        val all = mapOf("home" to f)
        val hidden = PickerVisit.start(f, all, emptyMap(), age = 24, relationshipKind = "close friend")
        assertFalse("p_young" in hidden.visible("p"))
        assertTrue("p_normal" in hidden.visible("p"))
        val picks = mapOf("home" to listOf("p_young"))
        val shown = PickerVisit.start(f, all, picks, age = 24, relationshipKind = "close friend")
        assertTrue("p_young" in shown.visible("p"), "selected detail stays visible in place")
        assertTrue(PickerActions.needsReview("p_young", all, picks, 24, "close friend"))
        val chosen = PickerActions.chosen(picks, all, 24, "close friend").single()
        assertEquals("Has young kids", chosen.items.single().label)
        assertTrue(chosen.items.single().review)
        assertTrue(OptionSearch.results(f, picks, 24, "close friend", "young").isEmpty(),
            "search never bypasses a hard age rule")
    }
}
