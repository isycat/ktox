package conformance.stdlibedge.amapentryskeyandvaluereadaskotlinreadsthem

fun probe(): String {
    val m = mapOf("b" to 2, "a" to 1)
    val joined = m.entries.joinToString(",") { it.key + "=" + it.value }
    val firstKey = m.entries.first().key
    val total = m.entries.sumOf { it.value }
    var walked = ""
    for (entry in m.entries) walked += entry.key + entry.value
    val mutable = mutableMapOf("x" to 10)
    val valueOfX = mutable.entries.first().value
    return "${joined}|${firstKey}|${total}|${walked}|${valueOfX}"
}
