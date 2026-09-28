package conformance.languageshapes2.whenmixesrangesandtypechecks

fun classify(x: Any): String =
    when (x) {
        in 1..9 -> "digit"
        is Int -> "int"
        is String -> if (x.length > 3) "long" else "short"
        else -> "other"
    }

fun probe(): String = classify(5) + "|" + classify(42) + "|" + classify("hello") + "|" + classify("hi") + "|" + classify(2.5)
