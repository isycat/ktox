package conformance.languageshapes4.alateinitreadbeforeitsassignmentthrows

class Holder {
    lateinit var name: String

    fun describe(): String =
        try {
            name
        } catch (e: UninitializedPropertyAccessException) {
            e.message ?: "?"
        }
}

fun probe(): String {
    val h = Holder()
    val before = h.describe()
    h.name = "ann"
    val outside =
        try {
            Holder().name
        } catch (e: UninitializedPropertyAccessException) {
            "none"
        }
    return before + "|" + h.describe() + "|" + h.name.length + "|" + outside
}
