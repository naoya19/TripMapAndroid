package com.patipan.tripmap

import com.patipan.tripmap.share.safeFileName
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceNameTest {
    @Test fun provinceAndDistrictOnly() {
        // placeLabel เป็น internal ในโมดูลเดียวกัน เรียกผ่านชื่อเต็มได้
        assertEquals("นครปฐม พุทธมณฑล", com.patipan.tripmap.share.placeLabel("จังหวัดนครปฐม", "อำเภอพุทธมณฑล"))
        assertEquals("กรุงเทพมหานคร บางกะปิ", com.patipan.tripmap.share.placeLabel("กรุงเทพมหานคร", "เขตบางกะปิ"))
        assertEquals("นครปฐม เมือง", com.patipan.tripmap.share.placeLabel("นครปฐม", null, "เมือง"))
        assertEquals("", com.patipan.tripmap.share.placeLabel(null, null))
    }

    @Test fun fileNameKeepsThai() {
        assertEquals("นครปฐม_พุทธมณฑล_2026-12-04_04.22", safeFileName("นครปฐม พุทธมณฑล 2026-12-04 04.22"))
        assertEquals("a_b_c", safeFileName("a/b:c"))
        assertEquals("trip-route", safeFileName("///"))
    }
}
