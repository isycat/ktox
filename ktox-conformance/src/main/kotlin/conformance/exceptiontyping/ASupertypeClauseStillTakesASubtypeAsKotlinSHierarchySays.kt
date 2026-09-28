package conformance.exceptiontyping.asupertypeclausestilltakesasubtypeaskotlinshierarchysays

fun probe(): String {
    return try {
        throw NumberFormatException("nan")
    } catch (e: IllegalArgumentException) {
        "iae"
    } catch (e: Exception) {
        "exception"
    }
}
