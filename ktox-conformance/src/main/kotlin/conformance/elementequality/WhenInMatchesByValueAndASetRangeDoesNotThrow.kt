package conformance.elementequality.wheninmatchesbyvalueandasetrangedoesnotthrow

data class P(val a: Int)

fun list(p: P): String = when (p) { in listOf(P(1)) -> "hit"; else -> "miss" }

fun set(p: P): String = when (p) { in setOf(P(2)) -> "hit"; else -> "miss" }

fun probe(): String = list(P(1)) + "/" + set(P(2)) + "/" + set(P(3))
