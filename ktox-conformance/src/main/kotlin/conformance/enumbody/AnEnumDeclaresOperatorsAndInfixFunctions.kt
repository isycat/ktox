package conformance.enumbody.anenumdeclaresoperatorsandinfixfunctions

enum class Level {
    LOW,
    MID,
    HIGH,
    ;

    operator fun plus(steps: Int): Level = entries[(ordinal + steps).coerceAtMost(entries.size - 1)]

    operator fun unaryMinus(): Level = entries[entries.size - 1 - ordinal]

    operator fun contains(other: Level): Boolean = other.ordinal <= ordinal

    operator fun invoke(tag: String): String = tag + name

    operator fun get(index: Int): Char = name[index]

    infix fun beats(other: Level): Boolean = ordinal > other.ordinal
}

fun probe(): String {
    var level = Level.LOW
    level += 1
    return "" + (Level.LOW + 1) + (Level.LOW + 5) + (-Level.LOW) + (Level.LOW in Level.MID) + (Level.HIGH in Level.MID) +
        Level.MID("x") + Level.HIGH[1] + (Level.HIGH beats Level.LOW) + (Level.LOW beats Level.LOW) + level
}
