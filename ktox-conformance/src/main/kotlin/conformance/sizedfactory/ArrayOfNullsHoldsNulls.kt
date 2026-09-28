package conformance.sizedfactory.arrayofnullsholdsnulls

fun probe(): String {
    val slots = arrayOfNulls<String>(2)
    slots[1] = "b"
    return "" + (slots[0] == null) + "," + slots[1] + "," + slots.size
}
