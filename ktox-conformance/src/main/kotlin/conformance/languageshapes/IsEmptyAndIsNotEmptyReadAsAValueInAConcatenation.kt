package conformance.languageshapes.isemptyandisnotemptyreadasavalueinaconcatenation

fun probe(): String =
    "" + listOf(1).isEmpty() + "|" + listOf<Int>().isNotEmpty() + "|" + "".isEmpty() + "|" + mapOf("a" to 1).isEmpty() + "|" + setOf(1).isNotEmpty()
