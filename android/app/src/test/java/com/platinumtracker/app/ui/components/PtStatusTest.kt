package com.platinumtracker.app.ui.components

import com.platinumtracker.app.ui.theme.DarkStatuses
import com.platinumtracker.app.ui.theme.LightStatuses
import org.junit.Assert.assertEquals
import org.junit.Test

class PtStatusTest {
    @Test
    fun chipResolvesEachSemanticPairInBothSchemes() {
        for (palette in listOf(DarkStatuses, LightStatuses)) {
            with(palette) {
                assertEquals(unlocked, PtStatus.UNLOCKED.colors(this))
                assertEquals(success, PtStatus.SUCCESS.colors(this))
                assertEquals(warning, PtStatus.WARNING.colors(this))
                assertEquals(error, PtStatus.ERROR.colors(this))
                assertEquals(info, PtStatus.INFO.colors(this))
                assertEquals(unknown, PtStatus.UNKNOWN.colors(this))
            }
        }
    }
}
