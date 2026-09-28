package conformance.exceptiontyping.acatchclausedoesnottakeakotlinexceptiontypeitdoesnotname

fun probe(): String {
    return try {
        throw IllegalArgumentException("boom")
    } catch (e: IllegalStateException) {
        "ise"
    } catch (e: Exception) {
        "exception"
    }
}
