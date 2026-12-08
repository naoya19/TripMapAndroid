package com.patipan.tripmap

import com.patipan.tripmap.dxf.DxfWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DxfStrictTest {
    private fun sample() = DxfWriter().apply {
        defineLayer("A", 1, "DASHED")
        writeHeader(1.0e7, 2.0, 3.0, 4.0)
        writeTables(); writeEmptyBlocks(); beginEntities()
        writePolyline("A", listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(1.0, 1.0)))
        writeText("A", "บรรทัด1\nบรรทัด2", 0.0, 0.0)
        endEntities(); writeEof()
    }.text()

    @Test fun groupPairsAreWellFormed() {
        val lines = sample().split('\n').dropLast(1)
        assertEquals(0, lines.size % 2)
        lines.chunked(2).forEach { (c, _) -> assertTrue("bad code '$c'", c.trim().toIntOrNull() != null) }
    }

    @Test fun r12Strictness() {
        val t = sample()
        assertFalse(t.contains("INSUNITS"))
        assertFalse(Regex("\\dE[-+]?\\d").containsMatchIn(t)) // no 1.0E7
        assertFalse(t.contains("บรรทัด1\nบรรทัด2"))
        assertTrue(t.contains("\n74\n").not())
    }
}
