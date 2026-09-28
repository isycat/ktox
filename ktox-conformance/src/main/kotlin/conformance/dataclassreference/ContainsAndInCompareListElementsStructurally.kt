package conformance.dataclassreference.containsandincomparelistelementsstructurally

data class Tag(val name: String)
fun probe(): String {
    val tags = listOf(Tag("a"), Tag("b"))
    val hit = tags.contains(Tag("a"))
    val miss = Tag("z") in tags
    return "$hit,$miss"
}
