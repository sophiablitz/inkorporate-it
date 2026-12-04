package com.example.inkorporate_it.model

import kotlin.random.Random

/*
 * The names a new player can be given on first launch, picked at random.
 * Each one is an ink/drawing pun on a team member's name. Add more to `all`,
 * keeping each at 16 characters or fewer (MAX_NAME_LENGTH in shared/).
 *
 * `object` = one shared set of values, used like DefaultNames.all.
 */
object DefaultNames {
    val all = listOf(
        "Alejandraw",
        "Jerrybrush",
        "Jorgel Pen",
        "Inksmael",
        "Sophsplat",
        "Crayonstian",
        "Nathanquill",
        "Gabristle",
        "Samblob",
    )

    // One name from `all`. `random` can be swapped in tests so the result is predictable.
    fun random(random: Random = Random): String = all.random(random)
}
