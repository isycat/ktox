package conformance.compoundoperators.anenumentryspropertytakeswhattheoperatoranswers

// A compound assignment to an enum entry's property assigns what the operator answers, to that entry alone.
enum class Rack {
    TOP,
    BOTTOM;

    var items: List<String> = emptyList()
    var tags: Set<Int> = emptySet()
    var label: String = name
    var count = 0
}

fun probe(): String {
    val more = listOf("b", "c")
    val suffix = "!"
    Rack.TOP.items += "a"
    Rack.TOP.items += more
    Rack.TOP.items -= "b"
    Rack.TOP.tags += 1
    Rack.TOP.tags += setOf(1, 2)
    Rack.TOP.label += suffix
    Rack.TOP.label += 3
    Rack.TOP.count += 2
    Rack.TOP.count *= 5
    return listOf(Rack.TOP.items, Rack.TOP.tags, Rack.TOP.label, Rack.TOP.count, Rack.BOTTOM.items, Rack.BOTTOM.label)
        .joinToString("|")
}
