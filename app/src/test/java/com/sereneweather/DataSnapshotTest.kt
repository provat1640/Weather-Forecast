package com.sereneweather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DataSnapshotTest {
    private val zone = ZoneId.of("Asia/Dhaka")

    @Test
    fun sampleValuesAreNeverPresentedAsCurrent() {
        val snapshot = DataSnapshot("sample", origin = DataOrigin.SAMPLE)

        assertEquals("Offline · sample values (not current)", snapshot.status("weather", zone))
    }

    @Test
    fun loadingStateExplainsWhichSourceIsRefreshing() {
        val snapshot = DataSnapshot("sample", isLoading = true)

        assertEquals("Loading prayer times · sample below is not current", snapshot.status("prayer times", zone))
    }

    @Test
    fun refreshingWithPreviousResultsDoesNotClaimTheyAreNew() {
        val snapshot = DataSnapshot("previous", System.currentTimeMillis(), DataOrigin.LIVE, isLoading = true)

        assertEquals("Refreshing weather · showing previous data", snapshot.status("weather", zone))
    }

    @Test
    fun recentlySavedValuesAreMarkedOffline() {
        val snapshot = DataSnapshot("cached", System.currentTimeMillis(), DataOrigin.SAVED)

        assertTrue(snapshot.status("weather", zone).startsWith("Offline · saved "))
    }

    @Test
    fun oldSavedValuesAreMarkedStale() {
        val updatedAt = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
        val snapshot = DataSnapshot("cached", updatedAt, DataOrigin.SAVED)

        assertTrue(snapshot.status("prayer times", zone).startsWith("Stale · saved "))
    }

    @Test
    fun networkValuesAreMarkedLive() {
        val snapshot = DataSnapshot("current", System.currentTimeMillis(), DataOrigin.LIVE)

        assertTrue(snapshot.status("weather", zone).startsWith("Live · updated "))
    }
}