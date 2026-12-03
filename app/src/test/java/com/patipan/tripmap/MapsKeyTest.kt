package com.patipan.tripmap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsKeyTest {
    @Test fun validatesKeyShape() {
        assertTrue(MapsKey.looksValid("AIza" + "a".repeat(35)))
        assertFalse(MapsKey.looksValid("DUMMY_KEY"))
        assertFalse(MapsKey.looksValid(""))
    }
}
