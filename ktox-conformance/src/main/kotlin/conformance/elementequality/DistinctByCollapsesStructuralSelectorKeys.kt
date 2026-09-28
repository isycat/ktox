package conformance.elementequality.distinctbycollapsesstructuralselectorkeys

data class P(val a: Int)

fun probe(): String = listOf("a", "b", "cc").distinctBy { P(it.length) }.size.toString()
