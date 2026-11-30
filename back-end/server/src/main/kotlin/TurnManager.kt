package it.inkorporate

/**
 * The TurnManager, owned by Section 2 (#46). These four members are only the ones Section 3 (Guessing)
 * calls; they were added under #105 so Guessing can compile and be tested before the turn logic exists.
 * The Section 2 owner fills in the bodies and adds the rest of the class.
 *
 * isDrawer takes a playerId rather than a PlayerConnection because PlayerConnection is still in PR #173
 * and the protocol merged in #222 is playerId-based throughout. Per the back-end plan, changing any of
 * these signatures means telling the owner on the other side.
 */
class TurnManager(val room: GameRoom) {
    val currentWord: String? get() = TODO("Section 2 (#53)")

    val turnStartedAt: Long get() = TODO("Section 2 (#53)") // ms

    fun isDrawer(playerId: String): Boolean = TODO("Section 2 (#53)")

    suspend fun onEveryoneGuessed(): Unit = TODO("Section 2 (#57)")
}
