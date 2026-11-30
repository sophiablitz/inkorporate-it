package it.inkorporate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Tests for the scoring functions in Guessing.kt, against the design doc's worked example (turnSeconds = 80).
class GuessingTest {
    // --- pointsForGuess ---
    @Test
    fun `first guesser at 9s scores 151`() {
        assertEquals(151, pointsForGuess(rank = 1, secondsTaken = 9, turnSeconds = 80, playerCount = 5))
    }
    @Test
    fun `second guesser at 22s scores 112`() {
        assertEquals(112, pointsForGuess(rank = 2, secondsTaken = 22, turnSeconds = 80, playerCount = 5))
    }
    @Test
    fun `third guesser at 38s rounds 91 point 5 up to 92`() {
        assertEquals(92, pointsForGuess(rank = 3, secondsTaken = 38, turnSeconds = 80, playerCount = 5))
    }
    @Test
    fun `fourth guesser at 61s scores 71`() {
        assertEquals(71, pointsForGuess(rank = 4, secondsTaken = 61, turnSeconds = 80, playerCount = 5))
    }
    @Test
    fun `non-positive turnSeconds scores 0`() {
        assertEquals(0, pointsForGuess(rank = 1, secondsTaken = 9, turnSeconds = 0, playerCount = 5))
        assertEquals(0, pointsForGuess(rank = 1, secondsTaken = 9, turnSeconds = -80, playerCount = 5))
    }
    @Test
    fun `rank below 1 scores 0`() {
        assertEquals(0, pointsForGuess(rank = 0, secondsTaken = 9, turnSeconds = 80, playerCount = 5))
    }
    @Test
    fun `secondsTaken is clamped into the turn`() {
        // Beyond the turn clamps to turnSeconds (T = 0.5); below 0 clamps to 0 (T = 1.0).
        assertEquals(80, pointsForGuess(rank = 1, secondsTaken = 999, turnSeconds = 80, playerCount = 5))
        assertEquals(160, pointsForGuess(rank = 1, secondsTaken = -5, turnSeconds = 80, playerCount = 5))
    }
    // --- pointsForDrawer ---
    @Test
    fun `drawer with four of five guessers scores 159`() {
        assertEquals(159, pointsForDrawer(guessSecondsTaken = listOf(9, 22, 38, 61), turnSeconds = 80, totalGuessers = 5))
    }
    @Test
    fun `drawer with no correct guessers scores 0`() {
        assertEquals(0, pointsForDrawer(guessSecondsTaken = emptyList(), turnSeconds = 80, totalGuessers = 5))
    }
    @Test
    fun `non-positive turnSeconds scores the drawer 0`() {
        assertEquals(0, pointsForDrawer(guessSecondsTaken = listOf(9, 22), turnSeconds = 0, totalGuessers = 5))
    }
    @Test
    fun `non-positive totalGuessers scores the drawer 0`() {
        assertEquals(0, pointsForDrawer(guessSecondsTaken = listOf(9, 22), turnSeconds = 80, totalGuessers = 0))
    }
    @Test
    fun `more correct guessers than total guessers scores 0`() {
        assertEquals(0, pointsForDrawer(guessSecondsTaken = listOf(9, 22, 38), turnSeconds = 80, totalGuessers = 2))
    }
    // --- guess matching ---
    @Test
    fun `exact guess matches`() {
        assertTrue(guessMatches("apple", "apple"))
    }
    @Test
    fun `guess matches ignoring case`() {
        assertTrue(guessMatches("ApPlE", "apple"))
    }
    @Test
    fun `guess matches with leading and trailing spaces`() {
        assertTrue(guessMatches("  apple  ", "apple"))
    }
    @Test
    fun `guess matches with doubled interior spaces`() {
        assertTrue(guessMatches("red  apple", "red apple"))
    }
    @Test
    fun `near miss does not match`() {
        assertFalse(guessMatches("apples", "apple"))
    }
    @Test
    fun `empty guess does not match`() {
        assertFalse(guessMatches("", "apple"))
    }
    @Test
    fun `whitespace-only guess does not match`() {
        assertFalse(guessMatches("   ", "apple"))
    }
    // --- classifyGuess ---
    @Test
    fun `drawer is ignored even when the guess is correct`() {
        assertEquals(
            GuessOutcome.IGNORE,
            classifyGuess(fromDrawer = true, alreadyGuessed = false, guess = "apple", word = "apple"),
        )
    }
    @Test
    fun `repeat guesser is ignored even when correct`() {
        assertEquals(
            GuessOutcome.IGNORE,
            classifyGuess(fromDrawer = false, alreadyGuessed = true, guess = "apple", word = "apple"),
        )
    }
    @Test
    fun `correct guess with different capitals is CORRECT`() {
        assertEquals(
            GuessOutcome.CORRECT,
            classifyGuess(fromDrawer = false, alreadyGuessed = false, guess = "ApPlE", word = "apple"),
        )
    }
    @Test
    fun `near miss is WRONG`() {
        assertEquals(
            GuessOutcome.WRONG,
            classifyGuess(fromDrawer = false, alreadyGuessed = false, guess = "apples", word = "apple"),
        )
    }
    @Test
    fun `drawer check wins over the already-guessed check`() {
        assertEquals(
            GuessOutcome.IGNORE,
            classifyGuess(fromDrawer = true, alreadyGuessed = true, guess = "apple", word = "apple"),
        )
    }
    // --- TurnGuessLog ---
    @Test
    fun `ranks follow record order`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        log.record("b", 22)
        log.record("c", 38)
        assertEquals(1, log.rankOf("a"))
        assertEquals(2, log.rankOf("b"))
        assertEquals(3, log.rankOf("c"))
        assertEquals(listOf("a", "b", "c"), log.correctIds)
    }
    @Test
    fun `recording the same player twice changes nothing`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        log.record("b", 22)
        log.record("a", 70)
        assertEquals(1, log.rankOf("a"))
        assertEquals(9, log.secondsFor("a"))
        assertEquals(listOf("a", "b"), log.correctIds)
        assertEquals(listOf(9, 22), log.secondsInOrder)
    }
    @Test
    fun `rankOf and secondsFor are null for someone absent`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        assertNull(log.rankOf("z"))
        assertNull(log.secondsFor("z"))
    }
    @Test
    fun `clear empties the log`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        log.clear()
        assertEquals(emptyList(), log.correctIds)
        assertEquals(emptyList(), log.secondsInOrder)
        assertNull(log.rankOf("a"))
    }
    // --- everyoneGuessed ---
    @Test
    fun `false when a guesser is missing`() {
        assertFalse(
            everyoneGuessed(playerIds = listOf("d", "a", "b"), drawerId = "d", guessedIds = listOf("a")),
        )
    }
    @Test
    fun `true when all non-drawer players guessed`() {
        assertTrue(
            everyoneGuessed(playerIds = listOf("d", "a", "b"), drawerId = "d", guessedIds = listOf("a", "b")),
        )
    }
    @Test
    fun `drawer id in guessedIds changes nothing`() {
        assertTrue(
            everyoneGuessed(playerIds = listOf("d", "a", "b"), drawerId = "d", guessedIds = listOf("a", "b", "d")),
        )
    }
    @Test
    fun `false when the drawer is alone`() {
        assertFalse(
            everyoneGuessed(playerIds = listOf("d"), drawerId = "d", guessedIds = emptyList()),
        )
    }
    // --- computeTurnScores ---
    @Test
    fun `worked example scores four guessers and the drawer`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        log.record("b", 22)
        log.record("c", 38)
        log.record("e", 61)
        val scores = computeTurnScores(log, turnSeconds = 80, drawerId = "d", totalGuessers = 5)
        assertEquals(151, scores["a"])
        assertEquals(112, scores["b"])
        assertEquals(92, scores["c"])
        assertEquals(71, scores["e"])
        assertEquals(159, scores["d"])
    }
    @Test
    fun `a player who did not guess has no entry`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        val scores = computeTurnScores(log, turnSeconds = 80, drawerId = "d", totalGuessers = 5)
        assertFalse(scores.containsKey("z"))
    }
    @Test
    fun `null drawerId means no drawer entry`() {
        val log = TurnGuessLog()
        log.record("a", 9)
        val scores = computeTurnScores(log, turnSeconds = 80, drawerId = null, totalGuessers = 5)
        assertEquals(setOf("a"), scores.keys)
    }
}
