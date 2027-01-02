package com.ytdsedutech.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePhotoTest {
    @Test fun eachStudentHasTheirOwnPhotoFile() {
        assertNotEquals(profilePhotoFileName("a@example.com"), profilePhotoFileName("b@example.com"))
        assertEquals(profilePhotoFileName("a@example.com"), profilePhotoFileName(" A@Example.com "))
    }

    @Test fun fileNameIsSafeAndDoesNotShowTheEmail() {
        assertTrue(Regex("profile-photo-[0-9a-f]{32}\\.jpg").matches(profilePhotoFileName("../x/a@example.com")))
    }
}
