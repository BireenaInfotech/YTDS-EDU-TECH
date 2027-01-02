package com.ytdsedutech.app

import com.ytdsedutech.app.ui.viewmodel.PracticeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeRoutingTest {
    @Test
    fun eachConnectedCategoryOpensItsOwnBackendSection() {
        PracticeKind.entries.forEach { kind ->
            assertTrue(kind.category, learningCategories.any { it.id == kind.category })
            assertEquals(kind, practiceKindFor(kind.category, "Practice Test"))
            // Study Materials come straight from the Admin Panel.
            assertNull(practiceKindFor(kind.category, "Study Materials"))
        }
        assertEquals(PracticeKind.entries.size, PracticeKind.entries.map { it.section }.toSet().size)
        assertEquals(PracticeKind.REASONING, practiceKindFor("Reasoning", "Start Learning"))
        assertNull(practiceKindFor("Exam Test", "Start Learning"))
        assertNull(practiceKindFor("Daily Quiz", "Start Learning"))
        // Only lists of files, no tests.
        assertNull(practiceKindFor("Free PDFs", "Practice Test"))
    }
}
