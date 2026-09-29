package conformance.enumdispatch.anenumoverridestostring

enum class Level(val n: Int) {
    LOW(1),
    HIGH(2),
    ;

    override fun toString(): String = "level" + n
}

class Holder(val level: Level, val maybe: Level?)

fun probe(): String {
    val holder = Holder(Level.HIGH, null)
    val levels = mapOf(Level.LOW to listOf(Level.HIGH))
    return "" + Level.LOW + "|" + Level.HIGH.toString() + "|" + "${holder.level}${holder.maybe}" + "|" + listOf(Level.LOW, Level.HIGH) +
        "|" + Level.LOW.name + "|" + levels + "|" + (Level.LOW to Level.HIGH) + "|" + Level.entries.joinToString("/")
}
