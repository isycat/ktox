package conformance.sizeisanint.subtractingtwolengthsgoesnegative

fun probe(): String {
    val short = "ab"
    val long = "abcd"
    val empty = ""
    return "" + (short.length - long.length) + "," + (long.length - short.length) + "," + (empty.length - 1)
}
