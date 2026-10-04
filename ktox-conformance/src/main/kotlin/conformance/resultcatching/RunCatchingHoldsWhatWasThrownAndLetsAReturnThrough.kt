package conformance.resultcatching.runcatchingholdswhatwasthrownandletsareturnthrough

class DomainError(message: String) : RuntimeException(message)

fun firstNegative(xs: List<Int>): Int? {
    runCatching { for (x in xs) if (x < 0) return x }
    return null
}

// runCatching holds the exception its block threw - a program's own class as itself - and a return out of its block
// returns from the function around it, as it does from the inline function Kotlin's runCatching is.
fun probe(): String {
    val failure = runCatching { throw DomainError("domain") }.exceptionOrNull()
    return listOf(
        failure is DomainError,
        failure?.message,
        (failure as? DomainError)?.let { "kept" },
        runCatching { throw DomainError("again") }.fold({ "value" }, { if (it is DomainError) it.message else "other" }),
        firstNegative(listOf(3, -2, -5)),
        firstNegative(listOf(1)),
    ).joinToString("|")
}
