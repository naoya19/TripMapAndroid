package com.patipan.tripmap

import com.patipan.tripmap.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckerTest {
    @Test fun parsesBuildTag() {
        assertEquals(131L, UpdateChecker.parseBuild("build-131"))
        assertNull(UpdateChecker.parseBuild("v1.2.3"))
        assertNull(UpdateChecker.parseBuild(null))
    }
}
