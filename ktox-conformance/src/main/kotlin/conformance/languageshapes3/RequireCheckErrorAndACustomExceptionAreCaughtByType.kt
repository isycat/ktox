package conformance.languageshapes3.requirecheckerrorandacustomexceptionarecaughtbytype

class BadInput(message: String) : Exception(message)

fun parseAge(s: String): Int {
    val n = s.toIntOrNull() ?: throw BadInput("not a number: " + s)
    require(n >= 0) { "negative: " + n }
    check(n < 150) { "too old: " + n }
    if (n == 42) error("no answer")
    return n
}

fun attempt(s: String): String =
    try {
        "ok " + parseAge(s)
    } catch (e: BadInput) {
        "bad " + e.message
    } catch (e: IllegalArgumentException) {
        "arg " + e.message
    } catch (e: IllegalStateException) {
        "state " + e.message
    }

fun probe(): String {
    val steps = mutableListOf<String>()
    val r =
        try {
            steps.add("t")
            parseAge("7")
        } catch (e: Exception) {
            steps.add("c")
            -1
        } finally {
            steps.add("f")
        }
    return attempt("7") + "|" + attempt("x") + "|" + attempt("-1") + "|" + attempt("200") + "|" + attempt("42") + "|" + r + steps.joinToString("")
}
