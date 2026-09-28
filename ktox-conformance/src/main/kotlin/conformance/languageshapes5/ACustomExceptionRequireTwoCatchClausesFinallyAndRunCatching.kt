package conformance.languageshapes5.acustomexceptionrequiretwocatchclausesfinallyandruncatching

class ValidationException(message: String, val code: Int) : Exception(message)

fun validate(n: Int): Int {
    require(n >= 0) { "negative: " + n }
    if (n > 100) throw ValidationException("too big", 42)
    return n
}

fun attempt(n: Int): String {
    var log = ""
    try {
        log += validate(n)
    } catch (e: ValidationException) {
        log += "v" + e.code + ":" + e.message
    } catch (e: IllegalArgumentException) {
        log += "i:" + e.message
    } finally {
        log += "."
    }
    return log
}

fun probe(): String {
    val r1 = runCatching { validate(5) }.getOrDefault(-1)
    val r2 = runCatching { validate(500) }.getOrNull()
    val r3 = runCatching { validate(-1) }.exceptionOrNull()?.message
    val r4 = runCatching { validate(7) }.map { it * 2 }.getOrThrow()
    return attempt(3) + "|" + attempt(200) + "|" + attempt(-2) + "|" + r1 + "," + r2 + "," + r3 + "," + r4
}
