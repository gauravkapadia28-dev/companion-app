package com.companionapp.core

/** A find taken away, with the unsent messages that would have used it, so Undo can put both back. */
class ForgottenFind(val find: Find, val openings: List<Opening>)

/** Forgets one find and any pending use of it. A message already delivered stays where it was. */
fun CompanionEngine.forgetFind(id: String): ForgottenFind? = store.transaction {
    val find = scout.finds().firstOrNull { it.id == id } ?: return@transaction null
    val marks = listOfNotNull(find.url, find.image, find.title).filter { it.isNotBlank() }
    val uses = outreach.pending().filter { o ->
        (o.bubbles + o.topic + o.why).any { text -> marks.any { text.contains(it, ignoreCase = true) } }
    }
    uses.forEach { outreach.saveOpening(it.copy(status = "dropped", note = "what it was about was forgotten")) }
    scout.deleteFind(id)
    ForgottenFind(find, uses)
}

fun CompanionEngine.undoForgetFind(forgotten: ForgottenFind) = store.transaction {
    scout.saveFind(forgotten.find)
    forgotten.openings.forEach { outreach.saveOpening(it) }
}
