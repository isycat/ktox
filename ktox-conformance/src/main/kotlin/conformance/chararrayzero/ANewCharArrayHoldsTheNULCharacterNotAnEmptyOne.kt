package conformance.chararrayzero.anewchararrayholdsthenulcharacternotanemptyone

fun probe(): String {
    val slots = CharArray(3)
    slots[1] = 'x'
    return "" + (slots[0] == '\u0000') + "," + slots[0].code + "," + slots[1] + "," + slots.size
}
