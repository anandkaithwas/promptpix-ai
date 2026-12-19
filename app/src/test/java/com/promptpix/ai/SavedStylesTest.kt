package com.promptpix.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedStylesTest {
    @Test fun toggleAddsThenRemovesOnlyThatStyle() {
        val added = SavedStyles.toggle(setOf("style_a"), "style_b")
        assertEquals(setOf("style_a", "style_b"), added)
        assertEquals(setOf("style_b"), SavedStyles.toggle(added, "style_a"))
    }
}
