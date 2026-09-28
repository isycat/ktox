package conformance.constructorparameterinitializer.aninitblockreadsapropertytheconstructorassigned

class Ordered(n: Int) {
    val label: String = "w" + n
    var seen: String = ""

    init {
        seen = "saw " + label
    }
}

fun probe(): String = Ordered(3).seen
