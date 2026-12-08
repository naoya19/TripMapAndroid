package com.patipan.tripmap

import com.patipan.tripmap.ui.liveChainage
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveChainageTest {
    @Test fun typingDigits() {
        assertEquals("1", liveChainage("1"))
        assertEquals("100", liveChainage("100"))
        assertEquals("1+000", liveChainage("1000"))
        assertEquals("2+500", liveChainage("2500"))
        assertEquals("12+500", liveChainage("12500"))
    }

    @Test fun keepsGrowingAfterFormatting() = assertEquals("10+000", liveChainage("1+0000"))

    @Test fun backspaceAndManualPlus() {
        assertEquals("10+00", liveChainage("10+00"))
        assertEquals("1+", liveChainage("1+"))
        assertEquals("1+50", liveChainage("1+50"))
        assertEquals("1+500", liveChainage("1+500"))
        assertEquals("", liveChainage(""))
    }
}
