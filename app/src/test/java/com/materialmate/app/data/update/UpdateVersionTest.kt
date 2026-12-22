package com.materialmate.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun normalizeAcceptsReleaseTagsAndCanonicalizesLeadingZeroes() {
        assertEquals("5.7", UpdateVersion.normalize("v5.7"))
        assertEquals("5.7", UpdateVersion.normalize(" V5.07 "))
        assertEquals("1.11.1", UpdateVersion.normalize("1.11.1"))
        assertEquals("5.7.0.1", UpdateVersion.normalize("v5.7.0.1"))
        assertNull(UpdateVersion.normalize(""))
        assertNull(UpdateVersion.normalize("5"))
        assertNull(UpdateVersion.normalize("v5.7-beta"))
        assertNull(UpdateVersion.normalize("v5.7.debug"))
        assertNull(UpdateVersion.normalize("v5.7.8.9.10"))
        assertNull(UpdateVersion.normalize("v5.1234567890"))
    }

    @Test
    fun compareUsesNumericSegmentsInsteadOfStringOrder() {
        assertTrue(UpdateVersion.isNewer("5.10", "5.6"))
        assertTrue(UpdateVersion.isNewer("5.7", "5.6"))
        assertTrue(UpdateVersion.isNewer("1.11.1", "1.11"))
        assertTrue(UpdateVersion.isNewer("5.7.1", "5.7"))
        assertFalse(UpdateVersion.isNewer("5.6", "5.6.0"))
        assertFalse(UpdateVersion.isNewer("5.5", "5.6"))
        assertEquals(0, UpdateVersion.compare("v5.7.0", "5.07"))
        assertEquals(-1, UpdateVersion.compare("5.6", "5.7"))
        assertTrue(UpdateVersion.sameVersion("5.7", "v5.7.0"))
    }

    @Test
    fun invalidVersionsNeverCountAsNewer() {
        assertNull(UpdateVersion.compare("next", "5.6"))
        assertFalse(UpdateVersion.isNewer("latest", "5.6"))
        assertFalse(UpdateVersion.isNewer("5.7", "dev"))
        assertFalse(UpdateVersion.sameVersion("5.7-rc1", "5.7"))
    }
}
