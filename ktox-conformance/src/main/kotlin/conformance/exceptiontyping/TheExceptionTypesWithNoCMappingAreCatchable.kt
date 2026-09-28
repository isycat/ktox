package conformance.exceptiontyping.theexceptiontypeswithnocmappingarecatchable

fun probe(): String {
    return try {
        throw NoSuchElementException("missing")
    } catch (e: NoSuchElementException) {
        "caught"
    }
}
