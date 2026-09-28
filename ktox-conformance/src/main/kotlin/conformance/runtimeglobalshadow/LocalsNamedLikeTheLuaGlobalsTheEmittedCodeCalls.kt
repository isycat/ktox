package conformance.runtimeglobalshadow.localsnamedliketheluaglobalstheemittedcodecalls

fun shadowed(): String {
    val ipairs = 2
    val type = "t"
    val rawequal = 3
    val table = 4
    val items = listOf("a", "b")
    var joined = ""
    for (item in items) joined += item
    val any: Any = "s"
    val isString = any is String
    val left = items
    val same = left === items
    return "$joined,$isString,$same,${items.joinToString("-")}," +
        "$ipairs,$type,$rawequal,$table"
}

fun probe(): String = shadowed()
