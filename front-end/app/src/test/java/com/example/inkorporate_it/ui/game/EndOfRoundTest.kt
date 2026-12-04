package com.example.inkorporate_it.ui.game

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** End of Round's layout math. The screen itself is checked in the previews and on the emulator. */
class EndOfRoundTest {

    @Test
    fun rowsShrinkSoEightPlayersFit() {
        // 379dp: 3dp of shadow and 7 gaps of 8dp (56dp) leave 320dp, so 8 rows of 40dp.
        assertEquals(40.dp, endOfRoundRowHeight(379.dp))
    }

    @Test
    fun midRoundOrdersByTheTurnsPoints() {
        val leader = GamePlayer("Mia", score = 900, pointsThisTurn = 0, pointsThisRound = 300)
        val guesser = GamePlayer("Sam", score = 100, pointsThisTurn = 150, pointsThisRound = 150)
        assertEquals(listOf(guesser, leader), endOfRoundOrder(listOf(leader, guesser), roundIsOver = false))
    }

    @Test
    fun lastTurnOfTheRoundOrdersByTheRoundsPoints() {
        val leader = GamePlayer("Mia", score = 900, pointsThisTurn = 0, pointsThisRound = 300)
        val guesser = GamePlayer("Sam", score = 100, pointsThisTurn = 150, pointsThisRound = 150)
        val tied = GamePlayer("Leo", score = 50, pointsThisTurn = 10, pointsThisRound = 150)
        // Sam and Leo tie on the round: Sam joined first, so Sam stays ahead.
        val joinOrder = listOf(guesser, tied, leader)
        assertEquals(listOf(leader, guesser, tied), endOfRoundOrder(joinOrder, roundIsOver = true))
    }

    @Test
    fun rowsStayBetween30And46dp() {
        assertEquals(30.dp, endOfRoundRowHeight(150.dp)) // too short: rows stay readable, the list scrolls
        assertEquals(46.dp, endOfRoundRowHeight(800.dp)) // tall phones: rows don't get chunky
    }
}
