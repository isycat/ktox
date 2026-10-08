package conformance.nullelements.requirenonullsanswersthecollectionitselforthrows

// `requireNoNulls` answers the collection it was given, its elements no longer nullable, and throws Kotlin's
// IllegalArgumentException naming the collection where one is null - on a list, a set read as an Iterable, and a list
// of a type the program declares.

private data class Tag(val name: String)

fun probe(): String {
    val lines = mutableListOf<String>()
    val ints: List<Int?> = listOf(1, 2, 3)
    val checked: List<Int> = ints.requireNoNulls()
    lines.add(checked.sum().toString() + " " + checked)
    val holed: List<Int?> = listOf(1, null, 3)
    lines.add(
        try {
            holed.requireNoNulls().toString()
        } catch (e: IllegalArgumentException) {
            "threw " + e.message
        },
    )
    val tags: Set<Tag?> = setOf(Tag("a"), Tag("b"))
    val asIterable: Iterable<Tag?> = tags
    lines.add(asIterable.requireNoNulls().map { it.name }.toString())
    val holedTags: Iterable<Tag?> = listOf(Tag("x"), null)
    lines.add(
        try {
            holedTags.requireNoNulls().toString()
        } catch (e: IllegalArgumentException) {
            "threw " + e.message
        },
    )
    lines.add(holed.filterNotNull().requireNoNulls().toString())
    return lines.joinToString("|")
}
