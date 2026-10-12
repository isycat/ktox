package conformance.std.apackagesegmentnamedlikethehostnamespacestillreachesit

// A package with a segment spelled like the host language's own namespace (`std`: C++'s `std::string`, `std::shared_ptr`)
// still reaches it from inside the package - the twin of conformance.ktox's program for the runtime's namespace.
data class Tag(val name: String, val weight: Int)

fun heaviest(tags: List<Tag>): Tag? = tags.maxByOrNull { it.weight }

fun probe(): String {
    val tags = listOf(Tag("a", 2), Tag("bb", 7), Tag("c", 5))
    val names = tags.map { it.name }.joinToString("+")
    val text = StringBuilder().append(names).append('=').append(tags.sumOf { it.weight }).toString()
    return listOf(text, heaviest(tags)?.name ?: "-", tags.sortedBy { it.name.length }.last().weight, tags.toSet().size).joinToString("|")
}
