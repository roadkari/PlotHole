package com.app.plothole.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class H3EngineTest {

    @Test
    fun gridDiskAndCellCenterRoundTripRes14() {
        val lat = 19.0728
        val lng = 72.8826
        val centerHex = AiEngine.getH3Hexagon(lat, lng, 14)
        assertEquals(15, centerHex.length)

        // k = 1 returns 1 center + 6 surrounding hexagons = 7 distinct cells
        val disk = AiEngine.getH3GridDisk(centerHex, 1)
        assertEquals(7, disk.size)
        assertTrue(disk.contains(centerHex))
        assertEquals(7, disk.toSet().size)

        // Center coordinates round-trip within Res-14 cell radius (~1 m << 1e-4 deg)
        val centerLatLng = AiEngine.getH3CellCenter(centerHex)
        assertNotNull(centerLatLng)
        assertEquals(lat, centerLatLng!![0], 1e-4)
        assertEquals(lng, centerLatLng[1], 1e-4)

        // Invalid hexes degrade cleanly without crashing
        assertEquals(0, AiEngine.getH3GridDisk("INVALID_H3", 1).size)
        assertNull(AiEngine.getH3CellCenter("INVALID_H3"))
    }
}