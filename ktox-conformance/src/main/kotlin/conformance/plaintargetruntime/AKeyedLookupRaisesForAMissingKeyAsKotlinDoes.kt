package conformance.plaintargetruntime.akeyedlookupraisesforamissingkeyaskotlindoes

fun probe(): String {
    try {
        return mapOf("a" to 1).getValue("b").toString()
    } catch (e: Exception) {
        return "threw"
    }
}
