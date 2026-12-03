package it.inkorporate

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Scoring for guessers and the drawer. The task is section 3 of the back-end plan;
 * the formulas and worked example come from the "Scoring" section of the app design doc.
 * The Guessing class that uses these arrives with #105.
 *
 * roundToInt rounds a .5 up (toward positive infinity), which is the design table's
 * round-half-up (for example 91.5 -> 92).
 */

/**
 * Time bonus T for a guess taken in [secondsTaken] of [turnSeconds]: 0.5..1.0, higher when faster.
 * secondsTaken is clamped into 0..turnSeconds so a late or negative value can't push T out of range.
 */
private fun timeBonus(secondsTaken: Int, turnSeconds: Int): Double {
    val taken = secondsTaken.coerceIn(0, turnSeconds)
    val timeLeft = turnSeconds - taken
    return 0.5 + 0.5 * (timeLeft.toDouble() / turnSeconds)
}

/** Points for the guesser who got it [rank]-th (1 = first). Follows the design doc's scoring table. */
fun pointsForGuess(rank: Int, secondsTaken: Int, turnSeconds: Int, playerCount: Int): Int {
    // playerCount is currently unused; kept so callers match the planned signature.
    if (turnSeconds <= 0 || rank < 1) return 0
    val points = (100 + 60.0 / rank) * timeBonus(secondsTaken, turnSeconds)
    return points.roundToInt()
}

/**
 * Points for the drawer: 250, scaled by the share of guessers who got it and their mean time bonus.
 * [guessSecondsTaken] has one entry per correct guesser; an empty list means nobody guessed, so 0.
 */
fun pointsForDrawer(guessSecondsTaken: List<Int>, turnSeconds: Int, totalGuessers: Int): Int {
    if (turnSeconds <= 0 || totalGuessers <= 0 || guessSecondsTaken.isEmpty() || guessSecondsTaken.size > totalGuessers) return 0
    val meanTimeBonus = guessSecondsTaken.map { timeBonus(it, turnSeconds) }.average()
    val points = 250.0 * (guessSecondsTaken.size.toDouble() / totalGuessers) * meanTimeBonus
    return points.roundToInt()
}

/** Normalizes a guess for matching: trim, lowercase, and collapse interior whitespace runs to one space. */
private fun normalizeGuess(guess: String): String =
    guess.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

/** True when [guess] matches [word] once both are normalized, ignoring capitals and extra spaces. */
internal fun guessMatches(guess: String, word: String): Boolean =
    normalizeGuess(guess) == normalizeGuess(word)

/**
 * One turn's guesses: who got the word, in what order, and how fast. Section 3 of the
 * back-end plan. TurnManager owns one and calls it while holding its own lock, so this
 * class isn't thread-safe by itself.
 *
 * It only keeps score. Sending correct_guess, chat and turn_end is TurnManager's job.
 */
class Guessing {
    /** Correct guessers in the order they got it, with how many seconds each one took. */
    private val correct = mutableListOf<Pair<String, Int>>()

    /** The ids of everyone who has guessed this turn, first guesser first. */
    val guessedIds: List<String> get() = correct.map { it.first }

    /** Forget last turn's guesses. */
    fun startTurn() = correct.clear()

    fun hasGuessed(playerId: String): Boolean = correct.any { it.first == playerId }

    /** Records a correct guess, [secondsTaken] after the turn's timer started. */
    fun recordCorrect(playerId: String, secondsTaken: Int) {
        if (!hasGuessed(playerId)) correct += playerId to secondsTaken
    }

    /**
     * Everyone's points for this turn, by playerId: each correct guesser by their rank and
     * time, and the drawer by how many of [guessers] got it and how fast.
     * Players who didn't guess get nothing, and aren't in the map.
     */
    fun turnScores(drawerId: String?, guessers: Int, turnSeconds: Int, playerCount: Int): Map<String, Int> {
        val scores = LinkedHashMap<String, Int>()
        correct.forEachIndexed { index, (playerId, seconds) ->
            scores[playerId] = pointsForGuess(index + 1, seconds, turnSeconds, playerCount)
        }
        if (drawerId != null) {
            // A guesser who got it and then left still counts, so there are never more guessers than players.
            val totalGuessers = maxOf(guessers, correct.size)
            scores[drawerId] = pointsForDrawer(correct.map { it.second }, turnSeconds, totalGuessers)
        }
        return scores
    }
}
