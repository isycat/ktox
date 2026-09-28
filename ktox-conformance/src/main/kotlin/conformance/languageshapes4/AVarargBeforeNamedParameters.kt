package conformance.languageshapes4.avarargbeforenamedparameters

fun join(vararg xs: Int, sep: String = ",", wrap: Boolean = false): String {
    val body = xs.joinToString(sep)
    return if (wrap) "[" + body + "]" else body
}

fun probe(): String = join(1, 2, 3) + "|" + join(1, 2, sep = "-") + "|" + join(9, wrap = true) + "|" + join(sep = ";", wrap = true) + "|" + join(*intArrayOf(4, 5), sep = "+")
