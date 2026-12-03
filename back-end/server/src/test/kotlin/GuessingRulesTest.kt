package it.inkorporate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The Guessing class. The matching rule and the scoring math are in GuessingTest. */
class GuessingRulesTest {

    @Test
    fun `a player is only counted once`() {
        val guessing = Guessing()
        guessing.recordCorrect("a", 9)
        guessing.recordCorrect("a", 20)
        assertEquals(listOf("a"), guessing.guessedIds)
    }

    @Test
    fun `turn scores follow the design doc's worked example`() {
        val guessing = Guessing()
        listOf("a" to 9, "b" to 22, "c" to 38, "d" to 61).forEach { (id, s) -> guessing.recordCorrect(id, s) }

        val scores = guessing.turnScores(drawerId = "drawer", guessers = 5, turnSeconds = 80, playerCount = 6)

        assertEquals(mapOf("a" to 151, "b" to 112, "c" to 92, "d" to 71, "drawer" to 159), scores)
    }

    @Test
    fun `nobody guessing gives the drawer 0`() {
        assertEquals(mapOf("drawer" to 0), Guessing().turnScores("drawer", guessers = 3, turnSeconds = 80, playerCount = 4))
    }

    @Test
    fun `a new turn forgets the last one`() {
        val guessing = Guessing()
        guessing.recordCorrect("a", 9)
        guessing.startTurn()
        assertFalse(guessing.hasGuessed("a"))
    }
}
