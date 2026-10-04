package conformance.exceptiontyping.anischecktellsakotlinexceptionbyitstype

class DomainError(message: String) : RuntimeException(message)

// An `is` check and a when-branch `is` against one of Kotlin's own exception types answer by the exception's type and
// its supertypes, as a catch clause does; a value that is no exception is none of them.
fun probe(): String {
    val failures: List<Any?> =
        listOf(
            runCatching { listOf<Int>().first() }.exceptionOrNull(),
            runCatching { "x".toInt() }.exceptionOrNull(),
            runCatching { error("boom") }.exceptionOrNull(),
            runCatching { require(false) }.exceptionOrNull(),
            runCatching { throw UnsupportedOperationException("no") }.exceptionOrNull(),
            runCatching { throw DomainError("domain") }.exceptionOrNull(),
            "text",
            null,
        )
    val bits =
        failures.joinToString("|") { e ->
            listOf(
                e is NoSuchElementException,
                e is NumberFormatException,
                e is IllegalArgumentException,
                e is IllegalStateException,
                e is RuntimeException,
                e is Exception,
                e is Throwable,
                e !is UnsupportedOperationException,
            ).joinToString("") { if (it) "1" else "0" }
        }
    val named =
        failures.joinToString(",") { e ->
            when (e) {
                is NoSuchElementException -> "nse"
                is NumberFormatException -> "nfe"
                is IllegalArgumentException -> "iae"
                is IllegalStateException -> "ise"
                is DomainError -> "domain"
                is RuntimeException -> "rte"
                else -> "none"
            }
        }
    return "$bits|$named"
}
