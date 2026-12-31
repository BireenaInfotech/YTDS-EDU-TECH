package com.ytdsedutech.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublishedMaterialsTest {
    private val id = "123e4567-e89b-12d3-a456-426614174000"
    private val path = "/api/materials/$id/file"

    @Test fun acceptsOnlyMatchingPublicFilePath() {
        assertEquals(path, publishedFilePath(id, path))
        assertNull(publishedFilePath(id, "https://example.com$path"))
        assertNull(publishedFilePath(id, "/api/admin/materials/$id/file"))
        assertNull(publishedFilePath(id, "/api/materials/other/file"))
    }

    @Test fun rejectsMalformedIds() {
        assertNull(publishedFilePath("invalid", "/api/materials/invalid/file"))
        assertNull(publishedFilePath("1-1-1-1-1", "/api/materials/1-1-1-1-1/file"))
    }
}
