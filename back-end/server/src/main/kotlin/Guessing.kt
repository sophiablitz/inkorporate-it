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

/** What a chat message turns into, as a decision for #93/#96 to act on: ignored, wrong, or correct. */
internal enum class GuessOutcome { IGNORE, WRONG, CORRECT }

/**
 * The chat decision rules from #93/#94/#96/#97, with no sending. Order is significant: the drawer and
 * anyone who already guessed are ignored before matching, so a late correct guess from them stays IGNORE.
 */
internal fun classifyGuess(fromDrawer: Boolean, alreadyGuessed: Boolean, guess: String, word: String): GuessOutcome =
    when {
        fromDrawer -> GuessOutcome.IGNORE
        alreadyGuessed -> GuessOutcome.IGNORE
        guessMatches(guess, word) -> GuessOutcome.CORRECT
        else -> GuessOutcome.WRONG
    }

/**
 * One turn's correct guesses in record order (#98). Insertion order is the rank order, so a
 * LinkedHashMap backs it; a repeat playerId is ignored so the first correct guess keeps its rank.
 */
internal class TurnGuessLog {
    private val secondsByPlayer = LinkedHashMap<String, Int>()

    /** Record [playerId]'s first correct guess at [secondsTaken]; a repeat playerId is ignored. */
    fun record(playerId: String, secondsTaken: Int) {
        secondsByPlayer.putIfAbsent(playerId, secondsTaken)
    }

    /** 1-based rank of [playerId] in guess order, or null if they never guessed correctly. */
    fun rankOf(playerId: String): Int? {
        val index = correctIds.indexOf(playerId)
        return if (index < 0) null else index + 1
    }

    /** Seconds taken by [playerId]'s correct guess, or null if they never guessed correctly. */
    fun secondsFor(playerId: String): Int? = secondsByPlayer[playerId]

    /** Correct guessers in guess order, as a copy of the backing map. */
    val correctIds: List<String> get() = secondsByPlayer.keys.toList()

    /** Seconds taken in the same order as [correctIds], as a copy of the backing map. */
    val secondsInOrder: List<Int> get() = secondsByPlayer.values.toList()

    /** Forget this turn's guesses, for a Guessing.startTurn() to call. */
    fun clear() = secondsByPlayer.clear()
}

/**
 * The #99 end-of-turn condition: true when every player except the drawer has guessed. Returns false
 * when there are no guessers at all (the drawer alone in the room) so an empty room never looks finished.
 */
internal fun everyoneGuessed(playerIds: List<String>, drawerId: String?, guessedIds: Collection<String>): Boolean {
    val guessers = playerIds.filter { it != drawerId }
    if (guessers.isEmpty()) return false
    return guessers.all { it in guessedIds }
}

/**
 * The #100 turn scoring: each correct guesser's pointsForGuess by rank, plus the drawer's pointsForDrawer
 * when [drawerId] isn't null. Players who didn't guess are absent; a LinkedHashMap keeps the order stable.
 */
internal fun computeTurnScores(log: TurnGuessLog, turnSeconds: Int, drawerId: String?, totalGuessers: Int): Map<String, Int> {
    val scores = LinkedHashMap<String, Int>()
    log.correctIds.forEachIndexed { index, playerId ->
        val seconds = log.secondsFor(playerId) ?: return@forEachIndexed
        scores[playerId] = pointsForGuess(index + 1, seconds, turnSeconds, totalGuessers)
    }
    if (drawerId != null) {
        scores[drawerId] = pointsForDrawer(log.secondsInOrder, turnSeconds, totalGuessers)
    }
    return scores
}
