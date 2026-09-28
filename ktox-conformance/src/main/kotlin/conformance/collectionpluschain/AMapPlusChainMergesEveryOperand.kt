package conformance.collectionpluschain.amappluschainmergeseveryoperand

fun probe(): String {
    val m: Map<String, Int> = mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3)
    return "${m.size}:${m["a"]},${m["b"]},${m["c"]}"
}
