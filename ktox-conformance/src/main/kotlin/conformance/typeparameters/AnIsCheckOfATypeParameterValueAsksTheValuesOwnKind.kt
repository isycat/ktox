package conformance.typeparameters.anischeckofatypeparametervalueasksthevaluesownkind

// `x is List<*>`, `x is String`, `when (x) { is Int -> }`, `x as String` and `x as? String` on a value typed by a type
// parameter: the type says nothing of the value's own kind, which the value answers - and the narrowed reads that follow
// (`x.size`, `x + 1`, `a.n`) read the value as what it was found to be. The Kotlin-written runtime's deep array
// functions ask the same of each element (`element is Array<*>`).

private fun <T> kindOf(x: T): String =
    if (x is List<*>) {
        "list of " + x.size
    } else if (x is String) {
        "text of " + x.length
    } else if (x is Int) {
        "int " + (x + 1)
    } else {
        "other " + x.toString()
    }

private fun <T> describe(x: T): String =
    when (x) {
        is Int -> "i" + x
        is String -> "s" + x.uppercase()
        is List<*> -> "l" + x.joinToString("+")
        else -> "?"
    }

private fun <T> asText(x: T): String =
    try {
        x as String
    } catch (e: ClassCastException) {
        "not a String"
    }

private fun <T> textOrNull(x: T): String = (x as? String) ?: "none"

private data class Box(val n: Int)

private fun <T> sameBox(a: T, b: T): Boolean = a is Box && b is Box && a.n == b.n

fun probe(): String {
    val lines = mutableListOf<String>()
    lines.add(kindOf(listOf(1, 2, 3)))
    lines.add(kindOf("abc"))
    lines.add(kindOf(41))
    lines.add(kindOf(2.5))
    lines.add(describe(7))
    lines.add(describe("ok"))
    lines.add(describe(listOf("a", "b")))
    lines.add(describe(true))
    lines.add(asText("plain"))
    lines.add(asText(12))
    lines.add(textOrNull("t"))
    lines.add(textOrNull(3))
    lines.add(sameBox(Box(1), Box(1)).toString())
    lines.add(sameBox(Box(1), Box(2)).toString())
    lines.add(sameBox(1, 1).toString())
    lines.add(arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepToString())
    lines.add(arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(3))).toString())
    lines.add(arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(4))).toString())
    lines.add((arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode() == arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode()).toString())
    return lines.joinToString("|")
}
