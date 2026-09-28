package conformance.collectionpluschain.amapchaintakesatrailingpair

fun probe(): String {
    val m: Map<String, Int> = mapOf("a" to 1) + mapOf("b" to 2) + ("d" to 4)
    return "${m.size}:${m["d"]}"
}
