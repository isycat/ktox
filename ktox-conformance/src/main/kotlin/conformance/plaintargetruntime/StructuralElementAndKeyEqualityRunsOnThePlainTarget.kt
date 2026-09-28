package conformance.plaintargetruntime.structuralelementandkeyequalityrunsontheplaintarget

data class P(val a: Int)

fun probe(): String {
    val set = setOf(P(1), P(1)).size
    val found = P(1) in listOf(P(1))
    val read = mapOf(P(1) to "x")[P(1)]
    val eq = setOf(P(1)) == setOf(P(1))
    return "$set/$found/$read/$eq"
}
