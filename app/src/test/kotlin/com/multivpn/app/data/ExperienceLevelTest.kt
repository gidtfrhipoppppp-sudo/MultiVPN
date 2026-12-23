package com.multivpn.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ExperienceLevelTest {

    @Test
    fun acceptsNewAndLegacyIds() {
        assertEquals(ExperienceLevel.BASIC, ExperienceLevel.fromId("basic"))
        assertEquals(ExperienceLevel.STANDARD, ExperienceLevel.fromId("standard"))
        assertEquals(ExperienceLevel.PRO, ExperienceLevel.fromId("pro"))
        assertEquals(ExperienceLevel.STANDARD, ExperienceLevel.fromId("intermediate"))
        assertEquals(ExperienceLevel.PRO, ExperienceLevel.fromId("professional"))
        assertEquals(ExperienceLevel.BASIC, ExperienceLevel.fromId("unknown"))
        assertEquals(ExperienceLevel.BASIC, ExperienceLevel.fromId(null))
    }

    @Test
    fun mapsOrderBackToTiers() {
        assertEquals(ExperienceLevel.BASIC, ExperienceLevel.fromOrder(0))
        assertEquals(ExperienceLevel.STANDARD, ExperienceLevel.fromOrder(1))
        assertEquals(ExperienceLevel.PRO, ExperienceLevel.fromOrder(2))
        assertEquals(ExperienceLevel.BASIC, ExperienceLevel.fromOrder(99))
    }
}
