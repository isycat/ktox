package conformance.languageshapes5.anobjectwithstateacompanionwithaconstandafactorytoplevelstat

object Counter {
    var count = 0

    fun next(): Int {
        count += 1
        return count
    }
}

class Config private constructor(val level: Int) {
    companion object {
        const val MAX = 3
        val DEFAULT = Config(1)

        fun of(level: Int): Config = if (level > MAX) DEFAULT else Config(level)
    }
}

val greeting = "hello"
val computed = greeting.length * 2
var mutable = 0

fun bump(): Int {
    mutable += 5
    return mutable
}

enum class Color(val hex: String) {
    RED("ff0000"),
    GREEN("00ff00"),
    ;

    companion object {
        fun byHex(h: String): Color? = entries.firstOrNull { it.hex == h }
    }
}

fun probe(): String {
    Counter.next()
    Counter.next()
    return "" + Counter.next() + "|" + Config.of(9).level + Config.of(2).level + Config.MAX + "|" + computed + "|" + bump() + bump() + "|" + Color.byHex("00ff00") + "," + Color.byHex("x") + "|" + Color.entries.size + Color.valueOf("RED").ordinal + Color.GREEN.name
}
