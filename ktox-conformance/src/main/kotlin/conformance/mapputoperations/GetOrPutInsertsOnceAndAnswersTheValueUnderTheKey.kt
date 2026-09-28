package conformance.mapputoperations.getorputinsertsonceandanswersthevalueunderthekey

fun probe(): String {
    val m = mutableMapOf("a" to 1)
    val fresh = m.getOrPut("b") { 9 }
    val existing = m.getOrPut("a") { 99 }
    var order = ""
    for ((k, v) in m) order = order + k + "=" + v + ","
    return "" + fresh + "|" + existing + "|" + m.size + "|" + order
}
