package conformance.collectionpluschain.aminusafteramapplusdropsthekey

fun probe(): String {
    val m: Map<String, Int> = mapOf("a" to 1, "z" to 26) + mapOf("d" to 4) - "a"
    return "${m.size}:${m["a"]},${m["d"]}"
}
