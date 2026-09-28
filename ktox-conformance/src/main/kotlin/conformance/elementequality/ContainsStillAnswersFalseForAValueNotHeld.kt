package conformance.elementequality.containsstillanswersfalseforavaluenotheld

data class P(val a: Int)

fun probe(): String = listOf(P(1), P(2)).contains(P(3)).toString()
