package com.patipan.tripmap

import com.patipan.tripmap.tracking.TrackPoint
import com.patipan.tripmap.tracking.headingOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeadingTest {
    private fun p(lat: Double, lng: Double) = TrackPoint(lat, lng, 3f, 0L, 0.0)

    @Test fun north() = assertEquals(0f, headingOf(listOf(p(13.0, 100.0), p(13.001, 100.0)))!!, 0.5f)
    @Test fun east() = assertEquals(90f, headingOf(listOf(p(13.0, 100.0), p(13.0, 100.001)))!!, 0.5f)
    @Test fun southWest() = assertEquals(225f, headingOf(listOf(p(13.001, 100.001), p(13.0, 100.0)))!!, 1f)
    @Test fun tooShortOrEmpty() {
        assertNull(headingOf(emptyList()))
        assertNull(headingOf(listOf(p(13.0, 100.0), p(13.00002, 100.0)))) // ~2 ม.
    }
}
