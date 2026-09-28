package conformance.elementequality.theinoperatoragreeswithcontains

data class P(val a: Int)

fun probe(): String = (P(1) in listOf(P(1))).toString()
