package conformance.labelledtrailinglambda.alabelledtrailinglambdaispassedonce

fun calls(extra: String = "none", block: () -> Int): String = "$extra:${block()}"

fun probe(): String {
    val plain = calls { 1 }
    val labelled = calls tag@{ return@tag 2 }
    return "$plain|$labelled"
}
