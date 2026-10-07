package conformance.enumdispatch.anentryprintsbythetostringitsenumdeclares

// An entry prints by the toString its enum declares however it becomes a String - called, concatenated, in a
// template, in a list, a map and a pair - and its name stays its name.
enum class Level(val n: Int) {
    LOW(1),
    HIGH(2),
    ;

    override fun toString(): String = "level" + n
}

class Holder(val level: Level)

fun probe(): String {
    val holder = Holder(Level.HIGH)
    return "" + Level.LOW + "|" + Level.HIGH.toString() + "|" + "${holder.level}" + "|" + listOf(Level.LOW, Level.HIGH) +
        "|" + Level.LOW.name + "|" + mapOf(Level.LOW to listOf(Level.HIGH)) + "|" + (Level.LOW to Level.HIGH) + "|" +
        Level.entries.joinToString("/")
}
