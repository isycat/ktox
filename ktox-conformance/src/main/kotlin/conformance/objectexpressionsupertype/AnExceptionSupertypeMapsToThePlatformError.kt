package conformance.objectexpressionsupertype.anexceptionsupertypemapstotheplatformerror

fun probe(): String {
    val e: Any = object : Exception("boom") {}
    return "ok"
}
