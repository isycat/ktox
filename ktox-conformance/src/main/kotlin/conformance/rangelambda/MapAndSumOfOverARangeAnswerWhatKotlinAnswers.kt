package conformance.rangelambda.mapandsumofoverarangeanswerwhatkotlinanswers

fun probe(): String {
    val doubled = (1..5).map { it * 2 }
    val total = (1..5).sumOf { it }
    val labels = (1..3).map { "" + it + "!" }
    return doubled.joinToString(",") + "|" + total + "|" + labels.joinToString(",")
}
