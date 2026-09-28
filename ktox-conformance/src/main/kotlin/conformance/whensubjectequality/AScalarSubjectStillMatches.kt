package conformance.whensubjectequality.ascalarsubjectstillmatches

fun probe(): String =
    when (2) {
        1 -> "one"
        2 -> "two"
        else -> "other"
    }
