package conformance.valueconversions.listsbecomearraysandpairscomparebyvalue

// A list becomes the primitive array of its element type; a Pair and a Triple are equal when their values are; a
// Comparator built from a lambda orders and compares.
fun probe(): String {
    val p = Pair(1, "a")
    val t = Triple(1, "a", 2.0)
    val byLength = Comparator<String> { a, b -> a.length - b.length }
    // Each printed through its own type: a whole-number Float held as Any prints as an Int on a target with one number
    // type at run time (documented), which is not what this program is about.
    return listOf(
        listOf(1, 2, 300).map { it.toByte() }.toByteArray().toList().toString(),
        listOf<Short>(1, 2).toShortArray().toList().toString(),
        listOf(1.5f, 2f).toFloatArray().toList().toString(),
        p == Pair(1, "a"),
        p.equals(Pair(2, "a")),
        t == Triple(1, "a", 2.0),
        t.equals(Triple(1, "b", 2.0)),
        listOf("ccc", "a", "bb").sortedWith(byLength),
        byLength.compare("a", "bb") < 0,
    ).joinToString("|")
}
