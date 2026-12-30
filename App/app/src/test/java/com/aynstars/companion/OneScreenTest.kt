package com.aynstars.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The companion on a device with one screen (OneScreen.kt). */
class OneScreenTest {
    @Test fun roomBesideABattle() {
        assertEquals(OneScreenLayout(508, true), OneScreenLayout.of(1920, 1080))
        assertEquals(OneScreenLayout(338, true), OneScreenLayout.of(1280, 720))
        assertEquals(1, OneScreenLayout.of(1920, 1080).mode)
    }

    @Test fun tooNarrowForThat() {
        for ((w, h) in listOf(1280 to 960, 1920 to 1200, 1080 to 1080)) {
            val l = OneScreenLayout.of(w, h)
            assertFalse("$w x $h", l.beside)
            assertEquals(2, l.mode)
        }
        assertEquals(461, OneScreenLayout.of(1280, 960).pane)
    }

    @Test fun theMovedPictureStaysOnScreen() {
        // The picture sits in the middle and moves half a panel to the left.
        for ((w, h) in listOf(1920 to 1080, 2400 to 1080, 3200 to 1080)) {
            val l = OneScreenLayout.of(w, h)
            val picture = 816 * h / 624
            assertTrue("$w x $h", (w - picture) / 2 - l.pane / 2 >= -1)
        }
    }

    @Test fun selectOpensClosesAndBringsBack() {
        val p = PanelState()
        p.toggle()
        assertTrue(p.open.value)
        p.aside.value = true // stepped aside for a message
        p.toggle()
        assertTrue(p.open.value)
        assertFalse(p.aside.value)
        p.toggle()
        assertFalse(p.open.value)
    }
}
