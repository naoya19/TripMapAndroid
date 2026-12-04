package com.patipan.tripmap

import com.patipan.tripmap.osm.OsmJunctionLookup
import com.patipan.tripmap.tracking.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmChunkTest {
    // ทางตรงไปทางตะวันออกราว 9 กม. (0.0001° ≈ 10.8 ม.)
    private val route = (0..830).map { TrackPoint(13.0, 100.0 + it * 0.0001, 0f, 0L, it * 10.8) }

    @Test fun longRouteSplitsIntoSmallChunksThatCoverEverything() {
        val chunks = OsmJunctionLookup.chunkRoute(route)
        assertTrue(chunks.size in 3..5)
        assertEquals(route.first(), chunks.first().first())
        assertEquals(route.last(), chunks.last().last())
    }

    @Test fun shortRouteStaysOneChunk() {
        assertEquals(1, OsmJunctionLookup.chunkRoute(route.take(50)).size)
    }
}
