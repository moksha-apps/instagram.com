package applet

import org.junit.Assert.*
import org.junit.Test

class StoryArtTest {
    @Test fun drawingCoordinatesStayWithinTheFinalFrame() {
        assertEquals(0, storyPoint(-1f, -2f))
        assertEquals(0xfffff, storyPoint(1.5f, 2f))
        assertEquals(1023, storyPoint(0f, 1f))
        assertEquals(1023 shl 10, storyPoint(1f, 0f))
        assertEquals(storyPoint(100f / 200, 90f / 360), storyPoint(540f / 1080, 480f / 1920))
    }

    @Test fun eachStrokeHasItsOwnColorAndUndoKeepsTheText() {
        val art = StoryArt()
        art.words = "Hello"
        assertFalse(art.add(0, false))
        assertTrue(art.add(7, true, 23))
        assertTrue(art.add(7, false))
        assertTrue(art.add(8, false))
        assertTrue(art.add(9, true, 45))
        assertEquals(listOf(23, 45), art.strokes.map { it.color })
        art.undo()
        assertEquals(listOf(7, 8), art.strokes.single().points.toList())
        assertEquals("Hello", art.words)
    }

    @Test fun drawingIsBoundedAndUndoFreesRoom() {
        val art = StoryArt()
        assertFalse(art.add(-1, true))
        assertFalse(art.add(0x100000, true))
        repeat(64) { assertTrue(art.add(it, true)) }
        assertFalse(art.add(64, true))
        art.undo()
        assertTrue(art.add(64, true))
        repeat(64) { art.undo() }
        repeat(2400) { assertTrue(art.add(it, it == 0)) }
        assertFalse(art.add(2400, false))
        art.undo()
        assertFalse(art.full)
        assertTrue(art.add(0, true))
    }
}
