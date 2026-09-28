package conformance.leadingvararg.probe

fun tag(vararg xs: Int, sep: String = ",", wrap: (String) -> String): String {
    val parts = mutableListOf<String>()
    for (x in xs) parts.add(x.toString())
    return wrap(parts.joinToString(sep))
}

class Picker {
    fun chooses(vararg options: String, tail: String): String {
        var joined = ""
        for (option in options) joined += option + "|"
        return joined + tail + options.size
    }
}

fun sum(vararg xs: Int): Int {
    var s = 0
    for (x in xs) s += x
    return s
}

fun probe(): String =
    tag(1, 2, sep = ";") { "[" + it + "]" } + " " + tag(3) { it } + " " + tag { "(" + it + ")" } + " " +
        Picker().chooses("a", "b", tail = "!") + " " + sum(4, 5)
