package conformance.inferredreceiverindex.aninferredmapkeepsitskeysverbatim

fun probe(): String {
    val m = mapOf("k" to "v")
    return m["k"] ?: "none"
}
