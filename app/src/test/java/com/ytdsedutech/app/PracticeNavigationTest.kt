package com.ytdsedutech.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PracticeNavigationTest {
    @Test fun movesForwardEvenWhenFlaggedOrSkipped() {
        assertEquals(1, nextQuestion(intArrayOf(-1, -1, -1), 0))
        assertEquals(2, nextQuestion(intArrayOf(2, 1, 0), 1))
    }

    @Test fun lastQuestionReturnsToFirstUnanswered() {
        assertEquals(0, nextQuestion(intArrayOf(-1, 1, 2), 2))
        assertEquals(2, nextQuestion(intArrayOf(3, 1, -1), 2))
    }

    @Test fun onlyAllowsSubmissionAfterAnsweringEverything() {
        assertEquals(-1, nextQuestion(intArrayOf(0, 2, 1), 2))
    }
}
