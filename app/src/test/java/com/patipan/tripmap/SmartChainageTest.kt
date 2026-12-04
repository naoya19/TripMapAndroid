package com.patipan.tripmap

import com.patipan.tripmap.ui.smartChainage
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartChainageTest {
    @Test fun parses() {
        assertEquals(1000, smartChainage("1"))
        assertEquals(12000, smartChainage("12"))
        assertEquals(2500, smartChainage("2500"))
        assertEquals(12500, smartChainage("12500"))
        assertEquals(1500, smartChainage("1+500"))
        assertEquals(0, smartChainage(""))
    }
}
