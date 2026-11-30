package com.example.worldmap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationFixTest {
    private fun fix(accuracy: Float, time: Long, provider: String) =
        LocationFix(55.0, 49.0, accuracy, time, provider)

    private val gps = fix(5f, 100_000, "gps")

    @Test
    fun firstFixIsAccepted() {
        assertTrue(gps.isBetterThan(null))
    }

    @Test
    fun roughNetworkFixDoesNotReplaceFreshGps() {
        assertFalse(fix(500f, 101_000, "network").isBetterThan(gps))
    }

    @Test
    fun moreAccurateFixWins() {
        assertTrue(fix(3f, 101_000, "network").isBetterThan(gps))
    }

    @Test
    fun sameSourceUpdatesPosition() {
        assertTrue(fix(20f, 102_000, "gps").isBetterThan(gps))
    }

    @Test
    fun staleFixIsReplaced() {
        assertTrue(fix(500f, 200_000, "network").isBetterThan(gps))
    }

    @Test
    fun olderFixIsIgnored() {
        assertFalse(fix(1f, 90_000, "network").isBetterThan(gps))
    }
}
