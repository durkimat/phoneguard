package io.github.durkimat.phoneguard.gallery

import io.github.durkimat.phoneguard.launcher.Key
import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryDeleteTest {
    private fun model() = GalleryModel().also {
        it.setItems(listOf(GItem("a", false, "a", 2, "Camera"), GItem("b", false, "b", 1, "Camera")))
        it.onKey(Key.OK, -1)
    }

    @Test fun askedFirstAndKeptByDefault() {
        val m = model(); assertEquals("Delete", m.leftLabel)
        m.onKey(Key.SOFT_LEFT, -1); assertEquals(GView.CONFIRM, m.view)
        assertEquals(GAction.ShowItem, m.onKey(Key.OK, -1)); assertEquals(GView.VIEWER, m.view)
    }

    @Test fun deletingShowsTheNextThenTheGrid() {
        val m = model()
        m.onKey(Key.SOFT_LEFT, -1); m.onKey(Key.DOWN, -1)
        val a = m.onKey(Key.OK, -1) as GAction.Delete
        assertEquals("a", a.item.uri)
        m.removed(a.item); assertEquals("b", m.current?.uri); assertEquals(GView.VIEWER, m.view)
        m.removed(m.current!!); assertEquals(GView.GRID, m.view); assertEquals(0, m.items.size)
    }

    @Test fun aMessagesPictureIsNotDeletedFromHere() {
        val m = GalleryModel(); m.showOne(GItem("x", false, "", 0, ""), "Mum")
        assertEquals("Colour", m.leftLabel)
    }
}
