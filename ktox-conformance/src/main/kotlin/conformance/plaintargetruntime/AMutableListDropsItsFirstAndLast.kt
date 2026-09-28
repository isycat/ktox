package conformance.plaintargetruntime.amutablelistdropsitsfirstandlast

fun probe(): String {
    val xs = mutableListOf(1, 2, 3)
    xs.removeFirst()
    xs.removeLast()
    return xs.joinToString(",")
}
