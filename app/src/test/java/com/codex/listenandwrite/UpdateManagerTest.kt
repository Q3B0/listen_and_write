package com.codex.listenandwrite

import com.codex.listenandwrite.update.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun isNewerVersion_detectsPatchMinorMajorUpdates() {
        assertTrue(UpdateManager.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(UpdateManager.isNewerVersion("v1.1.0", "1.0.9"))
        assertTrue(UpdateManager.isNewerVersion("V2.0.0", "1.9.9"))
        assertTrue(UpdateManager.isNewerVersion("1.0.10", "1.0.2"))
    }

    @Test
    fun isNewerVersion_returnsFalseForSameOrOlder() {
        assertFalse(UpdateManager.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(UpdateManager.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(UpdateManager.isNewerVersion("1.0.0", "1.0.1"))
        assertFalse(UpdateManager.isNewerVersion("0.9.9", "1.0.0"))
    }

    @Test
    fun normalizeVersion_stripsPrefixAndWhitespace() {
        assertEquals("1.2.3", UpdateManager.normalizeVersion("  v1.2.3 "))
        assertEquals("2.0.0", UpdateManager.normalizeVersion("V2.0.0"))
    }
}
