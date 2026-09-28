package conformance.nothingelvis.anelvisdefaultingtoerrorthrowsandiscaughtbyitskotlintype

fun probe(): String {
    return try {
        val missing: Int? = null
        val v: Int = missing ?: error("no value")
        "" + v
    } catch (e: IllegalStateException) {
        "ise"
    }
}
