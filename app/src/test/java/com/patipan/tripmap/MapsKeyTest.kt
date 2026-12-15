package com.patipan.tripmap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsKeyTest {
    @Test fun validatesKeyShape() {
        assertTrue(MapsKey.looksValid("AIza" + "a".repeat(35)))
        assertTrue(MapsKey.looksValid("AQ.Ab8RN6L4LzWUrfsFKoOOs1234"))
        assertFalse(MapsKey.looksValid("DUMMY_KEY"))
        assertFalse(MapsKey.looksValid("AIza has space 1234567890123"))
        assertFalse(MapsKey.looksValid(""))
    }
}
