package conformance.addallputall.putallreplacesthevalueofakeythemapalreadyholds

fun probe(): String {
    val m = mutableMapOf<String, Int>()
    m["a"] = 1
    m["b"] = 2
    m.putAll(mapOf<String, Int>("a" to 9, "c" to 3))
    var order = ""
    for ((k, v) in m) order = order + k + "=" + v + ","
    return "" + m.size + "|" + m["a"] + "|" + m["c"] + "|" + order
}
