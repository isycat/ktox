package conformance.scopetemporary.letonalistliteralandonanarithmeticresult

fun probe(): String = "" + listOf(1, 2, 3).let { it.size } + "," + (4 + 5).let { it * 2 }
