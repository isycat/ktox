package conformance.mapspreadruntime.aspreadofpairsbecomesthemapsentries

fun probe(): String {
    val ps = arrayOf("a" to 1, "b" to 2)
    val m: Map<String, Int> = mapOf(*ps)
    return "${m.size}:${m["a"]},${m["b"]}"
}
