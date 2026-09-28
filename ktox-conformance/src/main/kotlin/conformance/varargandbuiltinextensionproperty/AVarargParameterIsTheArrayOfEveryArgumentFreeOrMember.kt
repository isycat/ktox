package conformance.varargandbuiltinextensionproperty.avarargparameteristhearrayofeveryargumentfreeormember

fun sum(vararg xs: Int): Int {
    var s = 0
    for (x in xs) s += x
    return s
}

class Picker {
    fun chooses(vararg options: String): String {
        val rows = mutableListOf<String>()
        for (option in options) rows.add(option)
        return rows.joinToString("|") + ":" + options.size
    }
}

fun probe(): String = sum(1, 2, 3).toString() + " " + Picker().chooses("a", "b") + " " + sum()
