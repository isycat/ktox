package conformance.enumstringform.astringconversionprintstheentrysnamealoneandinalist

enum class Slot { FIRST, SECOND, THIRD }

fun probe(): String {
    val slot = Slot.THIRD
    return "" + slot + "," + listOf(Slot.FIRST, Slot.SECOND)
}
