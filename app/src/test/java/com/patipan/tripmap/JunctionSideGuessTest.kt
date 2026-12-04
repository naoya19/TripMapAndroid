package com.patipan.tripmap

import com.patipan.tripmap.tracking.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JunctionSideGuessTest {
    // เดินทางไปทางตะวันออก (lon เพิ่ม) ที่ละติจูด 13
    private val route = (0..10).map { TrackPoint(13.0, 100.0 + it * 0.0001, 0f, 0L, it * 10.8) }

    @Test fun northIsLeftWhenHeadingEast() {
        assertEquals(JunctionSide.LEFT, guessJunctionSide(route, 13.0003, 100.0005)) // ~33 ม. ทางเหนือ
    }
    @Test fun southIsRightWhenHeadingEast() {
        assertEquals(JunctionSide.RIGHT, guessJunctionSide(route, 12.9997, 100.0005))
    }
    @Test fun tapOnRouteGivesNoGuess() {
        assertNull(guessJunctionSide(route, 13.00001, 100.0005)) // ~1 ม.
    }
}
