package conformance.languageshapes8.resultruncatchinggetordefaultfoldmapisfailureexceptionornull

fun parse(s: String): Result<Int> = runCatching { s.toInt() }

fun probe(): String {
    val ok = parse("12").getOrDefault(0)
    val bad = parse("x").getOrDefault(-1)
    val folded = parse("7").fold({ it * 2 }, { -1 })
    val folded2 = parse("q").fold({ it * 2 }, { -2 })
    val mapped = parse("5").map { it + 1 }.getOrNull()
    val failed = parse("z").isFailure
    val msg = parse("z").exceptionOrNull()?.message
    val recovered = parse("bad").recover { 0 }.getOrThrow()
    val chained = runCatching { error("boom") }.getOrElse { e -> e.message ?: "?" }
    return "" + ok + bad + folded + folded2 + mapped + failed + "|" + msg + "|" + recovered + chained
}
