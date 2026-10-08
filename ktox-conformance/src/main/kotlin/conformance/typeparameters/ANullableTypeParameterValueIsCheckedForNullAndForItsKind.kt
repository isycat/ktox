package conformance.typeparameters.anullabletypeparametervalueischeckedfornullandforitskind

// A `T?` value: `x == null`, `x is List<*>` and a `when` with a `null` branch each ask the value, whatever T was
// instantiated with - a nullable instantiation, a list, a plain value.

private fun <T> nullableKind(x: T?): String =
    if (x == null) {
        "null"
    } else if (x is List<*>) {
        "list " + x.size
    } else {
        "value " + x.toString()
    }

private fun <T> branch(x: T?): String =
    when (x) {
        null -> "none"
        is String -> "text " + x.length
        else -> "some"
    }

fun probe(): String {
    val lines = mutableListOf<String>()
    lines.add(nullableKind<List<Int>>(null))
    lines.add(nullableKind(listOf(1)))
    lines.add(nullableKind(9))
    lines.add(nullableKind<String?>(null))
    lines.add(branch<Int>(null))
    lines.add(branch("ab"))
    lines.add(branch(4))
    return lines.joinToString("|")
}
