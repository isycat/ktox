package conformance.languageshapes9.exceptionsacustomexceptionwithacausetryasanexpressionfinally

class ValidationError(message: String, cause: Throwable? = null) : Exception(message, cause)

fun parsePositive(s: String): Int {
    val n = s.toIntOrNull() ?: throw ValidationError("not a number: " + s)
    if (n <= 0) throw ValidationError("not positive: " + n, IllegalArgumentException("sign"))
    return n
}

fun probe(): String {
    val log = mutableListOf<String>()
    val a =
        try {
            parsePositive("12")
        } catch (e: ValidationError) {
            -1
        }
    val b =
        try {
            parsePositive("x")
        } catch (e: ValidationError) {
            log.add(e.message ?: "?")
            -2
        }
    val c =
        try {
            parsePositive("-3")
        } catch (e: ValidationError) {
            log.add(e.cause?.message ?: "none")
            -3
        } finally {
            log.add("finally")
        }
    val nested =
        try {
            try {
                error("inner")
            } catch (e: IllegalStateException) {
                throw RuntimeException("outer:" + e.message)
            }
        } catch (e: RuntimeException) {
            e.message
        }
    val r = runCatching { require(false) { "req" } }.exceptionOrNull()?.message
    val k = runCatching { check(1 > 2) { "chk" } }.onFailure { log.add("failed") }.isFailure
    val typed =
        try {
            listOf(1).elementAt(5)
            "no"
        } catch (e: IndexOutOfBoundsException) {
            "ioobe"
        }
    return "" + a + b + c + "|" + nested + r + k + typed + "|" + log
}
