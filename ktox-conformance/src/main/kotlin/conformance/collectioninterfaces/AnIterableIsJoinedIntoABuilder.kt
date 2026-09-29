package conformance.collectioninterfaces.aniterableisjoinedintoabuilder

private val xs = listOf(3, 1, 2)

fun probe(): String =
    xs.joinTo(StringBuilder()).toString() + xs.joinTo(StringBuilder("a"), "-", "<", ">").toString() +
        xs.joinTo(StringBuilder(), limit = 2).toString() + xs.joinTo(StringBuilder(), separator = "|") { "n" + it }.toString() +
        listOf<Int>().joinTo(StringBuilder(), prefix = "[", postfix = "]")
