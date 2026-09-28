package conformance.exceptiontyping.auserclassextendinganexceptionisstillcaughtbyitsownname

class DomainError(
    message: String,
) : RuntimeException(message)

fun probe(): String {
    return try {
        throw DomainError("d")
    } catch (e: DomainError) {
        "domain"
    } catch (e: Exception) {
        "other"
    }
}
