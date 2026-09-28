package conformance.useroperator.aplainfunctioncallisuntouched

fun twice(n: Int): Int = n * 2

fun probe(): String = twice(3).toString()
