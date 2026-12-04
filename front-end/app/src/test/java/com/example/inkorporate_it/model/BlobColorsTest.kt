package com.example.inkorporate_it.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// Tests for the blob colors in model/BlobColors.kt.
class BlobColorsTest {

    @Test
    fun blobColors_hasNoDuplicates() {
        // toSet() drops duplicates, so the sizes only match if no color is listed twice.
        // Doesn't check the count, so adding a ninth color won't break this test.
        assertEquals(BlobColors.all.size, BlobColors.all.toSet().size)
    }

    @Test
    fun defaultAvatar_usesABlobColor() {
        // A new player's blob (first launch) must be one of the colors the selector shows.
        assertTrue(Avatar().inkColor in BlobColors.all)
    }

    @Test
    fun random_isAlwaysABlobColor() {
        // Seeded, so the test picks the same colors every run.
        val seeded = Random(42)
        repeat(100) { assertTrue(BlobColors.random(seeded) in BlobColors.all) }
    }

    @Test
    fun random_canPickEveryColor() {
        // Over many picks, every color shows up at least once, so no color is left out.
        val seeded = Random(7)
        val picked = List(500) { BlobColors.random(seeded) }.toSet()
        assertEquals(BlobColors.all.toSet(), picked)
    }
}
