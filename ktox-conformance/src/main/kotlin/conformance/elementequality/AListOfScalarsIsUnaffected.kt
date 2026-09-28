package conformance.elementequality.alistofscalarsisunaffected

fun probe(): String =
    listOf(1, 2).contains(2).toString() + "/" + listOf(1, 1, 2).distinct().size.toString()
