package com.isycat.ktox.lua.fixtures

/**
 * A data class on the CLASSPATH holding an engine enum — a shape ktox emits nothing for, so its `toString` stays
 * whatever the jar compiled, printing the engine's number where Kotlin prints the entry's name. A string conversion
 * of one is refused; the same data class declared in the sources is rewritten instead.
 */
data class TeamPick(
    val team: EngineTeam,
    val rank: Int,
)
