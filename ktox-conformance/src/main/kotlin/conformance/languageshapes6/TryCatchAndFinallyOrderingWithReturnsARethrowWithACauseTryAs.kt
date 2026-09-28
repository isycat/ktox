package conformance.languageshapes6.trycatchandfinallyorderingwithreturnsarethrowwithacausetryas

class AppError(message: String, cause: Throwable? = null) : Exception(message, cause)

fun risky(n: Int, log: MutableList<String>): Int {
    try {
        log.add("try" + n)
        if (n == 0) throw IllegalArgumentException("zero")
        return n * 2
    } catch (e: IllegalArgumentException) {
        log.add("catch:" + e.message)
        return -1
    } finally {
        log.add("finally" + n)
    }
}

fun wrap(): String =
    try {
        try {
            throw IllegalStateException("inner")
        } finally {
        }
    } catch (e: IllegalStateException) {
        try {
            throw AppError("outer", e)
        } catch (a: AppError) {
            a.message + "<-" + (a.cause?.message ?: "none")
        }
    }

fun order(): String {
    val log = mutableListOf<String>()
    val r =
        try {
            log.add("a")
            1
        } finally {
            log.add("b")
        }
    return "" + r + log
}

fun probe(): String {
    val log = mutableListOf<String>()
    val a = risky(3, log)
    val b = risky(0, log)
    val c =
        try {
            (null as String?) ?: throw AppError("elvis")
        } catch (e: AppError) {
            e.message
        }
    return "" + a + b + "|" + log + "|" + wrap() + "|" + order() + "|" + c
}
