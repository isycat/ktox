package conformance.objectsupertype.awhenbranchthatanswersunitemitsanoopnotabarename

fun label(x: Int?): String {
    var out = "none"
    when (x) {
        1 -> out = "one"
        null -> Unit
        else -> out = "many"
    }
    return out
}

fun probe(): String = label(1) + "/" + label(null) + "/" + label(5)
