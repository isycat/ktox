package conformance.stringsurface.astringsmapfiltercountandany

fun probe(): String {
    return "abc".map { it.code }.joinToString(",") + "|" + "a1b2".filter { it.isDigit() } + "|" + "hello".count { it == 'l' } + "|" + "abc".any { it == 'b' }
}
