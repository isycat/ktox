package conformance.runtimeglobalshadow.apropertynamedlikealuaglobalkeepsitsname

enum class Kind { FIRST, SECOND }

data class Node(val type: Kind, val error: Int) {
    fun describe(): String = "$type/$error"
}

fun probe(): String = Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2)
