package com.cripta.app.ui.components

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    private val notices = Notices()
    private val undone = mutableListOf<String>()

    private fun moved(vararg ids: String, to: String = "A") = notices.change(
        "moved", ids.toList(), { "${it.items} moved" + if (it.sameContext) " to $to" else "" }, context = to,
    ) { undone += ids.joinToString("+") }

    private fun shown() = notices.visible?.text
    private fun tapUndo() = runBlocking { notices.carryOut(notices.take(notices.visible!!.id)!!) }
    private fun timeOver() = notices.expire(notices.visible!!.id)

    @Test
    fun changesOfOneKindAreSummedAndUndoneNewestFirst() {
        moved("a")
        val id = notices.visible!!.id
        moved("b", "c")
        assertEquals("3 moved to A", shown())
        assertEquals("the same notice, not a new one", id, notices.visible!!.id)
        tapUndo()
        assertEquals(listOf("b+c", "a"), undone)
        assertNull(shown())
    }

    @Test
    fun anItemChangedTwiceCountsOnceAndDifferentContextsAreNotNamed() {
        moved("a", to = "A")
        moved("a", "b", to = "B")
        assertEquals("2 moved", shown())
    }

    @Test
    fun aSumStartsOverOnceItsNoticeIsGone() {
        moved("a")
        timeOver()
        moved("b")
        assertEquals("1 moved to A", shown())
        tapUndo()
        assertEquals(listOf("b"), undone)
    }

    @Test
    fun anotherChangeTakesThePlaceOfTheOldUndo() {
        moved("a")
        notices.change("renamed") { undone += "rename" }
        assertEquals("renamed", shown())
        tapUndo()
        assertEquals(listOf("rename"), undone)
        assertNull(shown())
    }

    @Test
    fun aPlainNoticeWaitsForTheUndo() {
        moved("a")
        notices.say("folder created")
        notices.say("folder created")
        assertEquals("1 moved to A", shown())
        tapUndo()
        assertEquals("folder created", shown())
        timeOver()
        assertNull("said twice in a row, shown once", shown())
    }

    @Test
    fun aPlainNoticeOnScreenGivesWayToAChangeForGood() {
        notices.say("started")
        notices.say("queued")
        moved("a")
        timeOver()
        assertEquals("queued", shown())
    }

    @Test
    fun anErrorGoesFirstAndTheUndoComesBack() {
        moved("a")
        notices.error("save failed")
        assertEquals("save failed", shown())
        moved("b")
        assertEquals("save failed", shown())
        timeOver()
        assertEquals("2 moved to A", shown())
    }

    @Test
    fun aDroppedUndoCannotBeTaken() {
        moved("a")
        val id = notices.visible!!.id
        notices.dropUndo()
        assertNull(notices.take(id))
        assertFalse(notices.holdsUndo)
    }

    @Test
    fun whatCouldNotBeUndoneStaysOnOffer() {
        var fail = true
        var said = ""
        notices.change("k", listOf(1), { "one" }, onUndoFailed = { said = it.message!! }) {
            if (fail) error("disk full")
            undone += "first"
        }
        notices.change("k", listOf(2), { "two" }, onUndoFailed = { said = it.message!! }) { undone += "second" }
        tapUndo()
        assertEquals(listOf("second"), undone)
        assertEquals("disk full", said)
        assertTrue(notices.holdsUndo)
        fail = false
        tapUndo()
        assertEquals(listOf("second", "first"), undone)
        assertFalse(notices.holdsUndo)
    }
}
