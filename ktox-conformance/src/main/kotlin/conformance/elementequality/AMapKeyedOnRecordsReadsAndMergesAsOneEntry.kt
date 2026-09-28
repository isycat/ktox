package conformance.elementequality.amapkeyedonrecordsreadsandmergesasoneentry

data class P(val a: Int)

fun probe(): String {
    val read = mapOf(P(1) to "x")[P(1)]
    val hasKey = mapOf(P(1) to "x").containsKey(P(1))
    val merged = mapOf(P(1) to "x", P(1) to "y")
    return "$read/$hasKey/${merged.size}/${merged[P(1)]}"
}
