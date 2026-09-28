package conformance.languageshapes10.lazystaticsacompanionsanobjectsandatoplevelvalbylazyreadfrom

object Counter {
    var built = 0
}

val TOP by lazy { Counter.built++; listOf("focus", "cheer") }

class Move(val name: String) {
    fun kinds(): Int = SHARPENERS.size

    companion object {
        val SHARPENERS by lazy { Counter.built++; listOf("focus", "cheer", "focus") }

        fun count(): Int = SHARPENERS.size
    }
}

object Registry {
    val kinds by lazy { Counter.built++; listOf("cheer") }

    fun describe(): String = "" + kinds.size
}

fun probe(): String {
    val before = Counter.built
    val a = Move("x").kinds()
    val b = Move.count()
    val c = Move.SHARPENERS.size
    val d = Registry.describe() + Registry.kinds.size
    val e = TOP.size + TOP.size
    return "" + before + "|" + a + b + c + "|" + d + "|" + e + "|" + Counter.built
}
