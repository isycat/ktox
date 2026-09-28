package conformance.mapreference.amapiteratesintheorderitskeyswerefirstput

fun probe(): String {
    val m = mutableMapOf<String, Int>()
    m["zebra"] = 1
    m["apple"] = 2
    m["mango"] = 3
    m["kiwi"] = 4
    m["banana"] = 5
    m["cherry"] = 6
    m["apple"] = 7
    var order = ""
    for ((k, v) in m) order = order + k + "=" + v + ","
    val keys = m.keys.joinToString(",")
    val grouped = listOf("ccc", "a", "bb", "dd", "e", "fff").groupBy { it.length }
    var groups = ""
    for ((k, v) in grouped) groups = groups + k + ":" + v.size + ","
    return order + "|" + keys + "|" + groups
}
