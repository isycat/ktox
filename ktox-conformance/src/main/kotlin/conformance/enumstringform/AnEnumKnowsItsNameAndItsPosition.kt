package conformance.enumstringform.anenumknowsitsnameanditsposition

enum class Slot { FIRST, SECOND, THIRD }

fun probe(): String {
    val slot = Slot.SECOND
    return slot.name + "," + slot.ordinal + "," + Slot.THIRD.name + "," + Slot.FIRST.ordinal
}
