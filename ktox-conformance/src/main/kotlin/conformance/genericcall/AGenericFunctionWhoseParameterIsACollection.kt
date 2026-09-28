package conformance.genericcall.agenericfunctionwhoseparameterisacollection

fun <T> countOf(values: List<T>): Int = values.size

fun probe(): String = "${countOf(listOf(4, 5))},${countOf(listOf<String>())}"
