package conformance.exceptiontyping.asingleclausetakesonlywhatitnamesandletstherestthrough

fun probe(): String {
    return try {
        try {
            throw IllegalStateException("x")
        } catch (e: NumberFormatException) {
            "inner"
        }
    } catch (e: Exception) {
        "outer"
    }
}
