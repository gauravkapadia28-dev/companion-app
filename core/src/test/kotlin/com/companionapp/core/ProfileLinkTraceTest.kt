package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ProfileLinkTraceTest {
    // Each row gives the operation, surviving IDs and directed links after that step.
    private fun replay(trace: String) {
        var card = CharacterCard(name = "Mina")
        for (id in "abcd") card = ProfileDetails.add(card, id.toString(), "Rain")
        fun change(op: String) {
            val owner = op[1].toString()
            val target = ProfileLink(LinkKind.ENTRY, op.drop(2))
            card = when (op.first()) {
                '+' -> ProfileDetails.link(card, owner, target)
                '-' -> ProfileDetails.unlink(card, owner, target)
                '!' -> ProfileDetails.delete(card, owner)
                else -> error(op)
            }
        }
        listOf("+ab", "+ac", "+ba", "+cb", "+db").forEach(::change)
        for (row in trace.trimIndent().lines()) {
            val (op, ids, edges) = row.split(" ", limit = 3)
            change(op)
            val entries = card.profileEntries
            assertEquals(ids, entries.map { it.id }.sorted().joinToString(""), row)
            val actual = entries.flatMap { entry ->
                entry.links.map { link ->
                    assertEquals(LinkKind.ENTRY, link.kind, row)
                    entry.id + link.targetId
                }
            }
            assertEquals(edges.split(" "), actual.sorted(), row)
        }
    }

    @Test fun unlinkTrace() = replay("""
        -ab abcd ac ba cb db
        -ab abcd ac ba cb db
        +ab abcd ab ac ba cb db
        -ba abcd ab ac cb db
        +cb abcd ab ac cb db
    """)

    @Test fun deleteTrace() = replay("""
        +bc abcd ab ac ba bc cb db
        !b acd ac
        !b acd ac
        +da acd ac da
        -ac acd da
    """)

    @Test fun chainTrace() = replay("""
        +cd abcd ab ac ba cb cd db
        +dc abcd ab ac ba cb cd db dc
        !c abd ab ba db
        +ad abd ab ad ba db
        !a bd db
    """)
}
