package conformance.mapasiterable.amapsasiterableisitsentries

fun probe(): String {
    val m = mapOf("a" to 1, "b" to 2)
    val first = m.asIterable().first()
    val keys = m.asIterable().map { it.key }
    val total = m.asIterable().sumOf { it.value }
    val joined = m.asIterable().joinToString { "${it.key}=${it.value}" }
    var walked = ""
    for (e in m.asIterable()) walked += e.key
    for ((k, v) in m.asIterable()) walked += "$k$v"
    val held: Iterable<Map.Entry<String, Int>> = m.asIterable()
    return "" + first.key + first.value + keys + total + joined + walked + m.asIterable().count() + held.last().value
}
