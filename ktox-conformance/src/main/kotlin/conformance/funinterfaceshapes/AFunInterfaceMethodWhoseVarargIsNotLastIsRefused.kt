package conformance.funinterfaceshapes.afuninterfacemethodwhosevarargisnotlastisrefused

fun interface Joiner {
    fun join(vararg parts: String, sep: String): String
}

fun use(j: Joiner): String = j.join("a", "b", sep = "-")

fun probe(): String = use { parts, sep -> parts.joinToString(sep) }
