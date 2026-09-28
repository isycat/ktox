package conformance.mapreference.plusandminusleavethemaptheyreadaloneandmapscompareinanyorder

fun probe(): String {
    val m = mutableMapOf<String, Int>("a" to 1, "b" to 2)
    val more = m + ("c" to 3)
    val less = m - "a"
    val same = mapOf<String, Int>("x" to 1, "y" to 2) == mapOf<String, Int>("y" to 2, "x" to 1)
    return "" + m.size + "|" + more.size + "|" + less.size + "|" + same
}
