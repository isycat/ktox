package conformance.exceptiontyping.acatchclausedoesnottakeadifferentkotlintypethatsharesitscmap

fun probe(): String {
    return try {
        throw ArithmeticException("boom")
    } catch (e: NullPointerException) {
        "npe"
    } catch (e: Exception) {
        "exception"
    }
}
