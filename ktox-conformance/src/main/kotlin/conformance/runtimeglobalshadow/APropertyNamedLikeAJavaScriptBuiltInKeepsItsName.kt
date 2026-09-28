package conformance.runtimeglobalshadow.apropertynamedlikeajavascriptbuiltinkeepsitsname

enum class Kind { FIRST, SECOND }

data class Node(val Map: Kind, val Number: Int) {
    fun describe(): String = "$Map/$Number"
}

fun probe(): String = Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2)
