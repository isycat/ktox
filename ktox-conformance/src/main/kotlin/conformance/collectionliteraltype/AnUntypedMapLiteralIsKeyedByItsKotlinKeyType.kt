package conformance.collectionliteraltype.anuntypedmapliteraliskeyedbyitskotlinkeytype

fun probe(): String {
    val ages = mapOf("ada" to 36, "alan" to 41)
    val name = "a" + "da"
    return "" + ages.containsKey(name) + "|" + ages.getOrDefault(name, 0) + "|" + ages.size
}
