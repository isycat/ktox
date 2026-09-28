package conformance.propertydelegation.amapbackedpropertyreadsthevalueandamissraises

class Mapped(private val src: Map<String, String>) {
    val mapped: String by src
}

class Missing(private val src: Map<String, String>) {
    val absent: String by src
}

fun probe(): String {
    val hit = Mapped(mapOf("mapped" to "m")).mapped
    var missed = "?"
    try {
        missed = Missing(mapOf("other" to "x")).absent
    } catch (e: Exception) {
        missed = "THREW"
    }
    return hit + "/" + missed
}
