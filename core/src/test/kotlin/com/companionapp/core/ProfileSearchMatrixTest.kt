package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ProfileSearchMatrixTest {
    private var card = CharacterCard(name = "Mina")
    private val details = ProfileDetails

    private fun folder(id: String, label: String) { card = details.addField(card, id, label) }
    private fun put(id: String, text: String, folderId: String = "") {
        card = details.add(card, id, text, fieldId = folderId)
    }
    private fun move(id: String, folderId: String) { card = details.move(card, id, folderId) }
    private fun tag(id: String, value: String) { card = details.tag(card, id, value) }
    private fun untag(id: String, value: String) { card = details.untag(card, id, value) }
    private fun attach(id: String, person: String) {
        card = details.link(card, id, ProfileLink(LinkKind.PERSON, person))
    }
    private fun detach(id: String, person: String) {
        card = details.unlink(card, id, ProfileLink(LinkKind.PERSON, person))
    }
    private fun rename(folderId: String, label: String, typo: Boolean = false) {
        card = details.renameField(card, folderId, label, typo)
    }

    private fun ids(
        q: String = "", tag: String = "", person: String = "",
        aliases: List<String> = emptyList(), loose: Boolean = false,
    ): List<String> {
        val filter = ProfileSearch.Filter(
            tag = tag, personId = person, alsoPersonIds = aliases, unfiledOnly = loose,
        )
        return ProfileSearch.search(card, q, filter)
            .filterIsInstance<ProfileSearch.Hit.Detail>().map { it.entryId }.sorted()
    }

    @Test
    fun personFilterIncludesAliasesAfterOneLinkIsDetached() {
        folder("f1", "Keep")
        folder("f2", "Noise")
        put("n2", "beta", "f1")
        put("n1", "alpha", "f1")
        put("n3", "control", "f2")
        put("n4", "noise", "f2")
        tag("n1", "keep")
        tag("n2", "keep")
        tag("n3", "keep")
        tag("n4", "other")
        attach("n1", "p1")
        attach("n1", "p2")
        attach("n2", "p1")
        attach("n3", "p3")
        attach("n4", "p1")
        assertEquals(listOf("n1", "n2"), ids(person = "p1", aliases = listOf("p2"), tag = "keep"))
        detach("n1", "p1")
        assertEquals(listOf("n2"), ids(person = "p1", tag = "keep"))
        assertEquals(listOf("n1"), ids(person = "p2", tag = "keep"))
        assertEquals(listOf("n1", "n2"), ids(person = "p1", aliases = listOf("p2"), tag = "keep"))
        assertEquals(listOf("n3"), ids(person = "p3", tag = "keep"))
    }

    @Test
    fun tagPrefixAndRemoval() {
        folder("work", "Work")
        folder("red-folder", "Redroom")
        put("n1", "alpha", "work")
        put("n2", "redwood", "work")
        put("n3", "beta", "red-folder")
        tag("n1", "Redline")

        assertEquals(listOf("n1", "n2", "n3"), ids("ReD", ""))
        assertEquals(emptyList<String>(), ids("", "Red"))
        untag("n1", "Redline")
        assertEquals(listOf("n2", "n3"), ids("ReD", ""))
    }

    @Test
    fun folderRenameAliasesFollowMovesAndExcludeTypoAliases() {
        folder("f1", "desk")
        folder("f2", "storage")
        put("n1", "A", "f1")
        put("n2", "B", "f1")
        put("n3", "C", "f1")

        rename("f1", "alpha", false)
        rename("f2", "reciept", false)
        rename("f2", "receipt", true)

        assertEquals(listOf("n1", "n2", "n3"), ids("desk"))
        assertEquals(listOf("n1", "n2", "n3"), ids("alp"))

        move("n1", "f2")

        assertEquals(listOf("n2", "n3"), ids("desk"))
        assertEquals(listOf("n2", "n3"), ids("alp"))
        assertEquals(listOf("n1"), ids("rece"))
        assertEquals(emptyList<String>(), ids("reci"))
    }

    @Test
    fun movingNoteIntoFolderKeepsLooseSibling() {
        folder("f1", "Archive")
        put("n1", "groceries milk")
        put("n2", "groceries milk")
        put("n3", "groceries milk")
        put("n4", "groceries bread")
        attach("n1", "ada")
        attach("n2", "ada")
        attach("n3", "bob")
        attach("n4", "ada")

        assertEquals(listOf("n1", "n2"), ids("groceries milk", person = "ada", loose = true))
        assertEquals(listOf("n1", "n2"), ids("groceries milk", person = "ada", loose = false))

        move("n1", "f1")

        assertEquals(listOf("n2"), ids("groceries milk", person = "ada", loose = true))
        assertEquals(listOf("n1", "n2"), ids("groceries milk", person = "ada", loose = false))
        assertEquals(listOf("n3"), ids("groceries milk", person = "bob", loose = true))
    }

    @Test
    fun movingAcrossDuplicateLabelsDropsFormerFolderScope() {
        folder("fHist", "Alpha Old")
        folder("fDupA", "Shared")
        folder("fDupB", "Shared")
        folder("fTypo", "Reciept")
        put("n1", "memo", "fHist")
        put("n2", "memo", "fDupA")
        put("n3", "memo", "fDupB")
        put("n4", "memo", "fTypo")
        put("n5", "memo")
        rename("fHist", "Shared")
        assertEquals(listOf("n1"), ids("old"))
        move("n1", "fDupA")
        assertEquals(emptyList<String>(), ids("old"))
        assertEquals(listOf("n1", "n2", "n3"), ids("shared"))
        assertEquals(listOf("n1", "n2", "n3", "n4", "n5"), ids("memo"))
        rename("fTypo", "Receipt", true)
        assertEquals(emptyList<String>(), ids("reciept"))
        assertEquals(listOf("n4"), ids("receipt"))
    }

    @Test
    fun losingOldFolderLabelsKeepsFiltersConjunctive() {
        folder("f1", "Alpha Lab")
        folder("f2", "Alpha Vault")
        put("n1", "gamma widget")
        move("n1", "f1")
        rename("f1", "Orchid Lab")
        tag("n1", "gamma")
        attach("n1", "u7")
        put("n2", "gamma widget")
        tag("n2", "gamma")
        attach("n2", "seven")
        put("n3", "gamma widget")
        move("n3", "f2")
        tag("n3", "gamma")
        attach("n3", "u7")
        put("n4", "alpha beta")
        tag("n4", "gamma-extra")
        attach("n4", "u7")
        put("n5", "alpha beta")
        tag("n5", "gamma")
        attach("n5", "u8")
        assertEquals(listOf("n1", "n3"), ids(q = "alpha gam", tag = "gamma", person = "u7", loose = false))
        move("n1", "")
        assertEquals(listOf("n3"), ids(q = "alpha gam", tag = "gamma", person = "u7", loose = false))
        assertEquals(emptyList<String>(), ids(q = "alpha gam", tag = "gamma", person = "u7", aliases = listOf("seven"), loose = true))
        assertEquals(listOf("n1", "n2"), ids(q = "gamma", tag = "gamma", person = "u7", aliases = listOf("seven"), loose = true))
        assertEquals(listOf("n1", "n2", "n3"), ids(q = "gamma", tag = "gamma", person = "u7", aliases = listOf("seven"), loose = false))
    }

    @Test
    fun movedNoteDropsOldFolderLabelsButKeepsCurrentFolderHistory() {
        folder("f-old", "Old/Fin-Alpha")
        folder("f-new", "Desk")
        rename("f-new", "Archive/Beta", false)
        put("n-a", "Beta;gamma.", "f-old")
        put("n-b", "ALPHA;gamma.", "f-old")
        put("n-c", "gamma", "f-new")
        tag("n-a", "Delta-9")
        tag("n-b", "Delta")

        assertEquals(listOf("n-a", "n-b"), ids(q = "al ga"))
        move("n-a", "f-new")
        assertEquals(listOf("n-b"), ids(q = "al ga"))
        assertEquals(listOf("n-a", "n-c"), ids(q = "des ga"))
        assertEquals(listOf("n-a"), ids(q = "be ga del"))
        assertEquals(listOf("n-b"), ids(tag = "Delta"))
        untag("n-a", "Delta-9")
        assertEquals(emptyList<String>(), ids(q = "be ga del"))
    }

    private fun bookmarkFolder(id: String) = ProfileSearch.Ref(ProfileSearch.Kind.CUSTOM_FIELD, id).encode()
    private fun bookmarkNote(id: String) = ProfileSearch.Ref(ProfileSearch.Kind.SAVED_ENTRY, id).encode()
    private fun open(encoded: String): String? =
        ProfileSearch.open(card, emptyList(), assertNotNull(ProfileSearch.Ref.decode(encoded)))?.full
    private fun delete(id: String) { card = details.delete(card, id) }
    private fun removeFolder(id: String) { card = details.removeField(card, id) }

    @Test
    fun bookmarksTrackFolderNoteIdentityAcrossDeleteAndRecreate() {
        folder("shared", "Inbox")
        put("shared", "Hello", "shared")
        val folderMark = bookmarkFolder("shared")
        val noteMark = bookmarkNote("shared")

        delete("shared")
        assertEquals("Inbox", open(folderMark))
        assertNull(open(noteMark))

        put("replacement", "Hello", "shared")
        val replacementMark = bookmarkNote("replacement")
        assertEquals("Inbox\nHello", open(folderMark))
        assertNull(open(noteMark))
        assertEquals("Hello", open(replacementMark))
    }

    @Test
    fun originalBookmarksFollowMoveAndRename() {
        folder("folder-source", "Shared")
        folder("folder-destination", "Shared")
        put("note-one", "draft", "folder-source")

        val sourceBookmark = bookmarkFolder("folder-source")
        val destinationBookmark = bookmarkFolder("folder-destination")
        val noteBookmark = bookmarkNote("note-one")

        move("note-one", "folder-destination")
        rename("folder-destination", "Archive", false)

        assertEquals("Shared", open(sourceBookmark))
        assertEquals("Archive\ndraft", open(destinationBookmark))
        assertEquals("draft", open(noteBookmark))
    }

    @Test
    fun staleFolderBookmarksDoNotRetargetOrLoseDisplacedNote() {
        folder("old", "Work")
        folder("sibling", "Work")
        put("alpha", "Alpha note", "old")
        put("beta", "Beta note", "sibling")

        val originalFolder = bookmarkFolder("old")
        val siblingFolder = bookmarkFolder("sibling")
        val displacedNote = bookmarkNote("alpha")

        removeFolder("old")
        folder("recreated", "Work")
        val recreatedFolder = bookmarkFolder("recreated")
        put("gamma", "Gamma note", "recreated")

        assertNull(open(originalFolder))
        assertEquals("Alpha note", open(displacedNote))
        assertEquals("Work\nBeta note", open(siblingFolder))
        assertEquals("Work\nGamma note", open(recreatedFolder))
    }
}
