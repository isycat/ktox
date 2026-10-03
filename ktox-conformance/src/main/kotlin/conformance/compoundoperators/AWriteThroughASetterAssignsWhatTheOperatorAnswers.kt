package conformance.compoundoperators.awritethroughasetterassignswhattheoperatoranswers

// A compound assignment to a property with a setter of its own assigns what the operator answers: a list, a set or a
// map with the element, the elements or the pair added or taken away, and a String joined to any value.
class Shelf {
    var writes = 0
    var items: List<String> = emptyList()
        set(value) {
            field = value
            writes += 1
        }
    var tags: Set<String> = emptySet()
        set(value) {
            field = value
            writes += 1
        }
    var counts: Map<String, Int> = emptyMap()
        set(value) {
            field = value
            writes += 1
        }
    var label: String = "shelf"
        set(value) {
            field = value
            writes += 1
        }

    fun stock(name: String) {
        items += name
        tags += name
        counts += name to name.length
        label += name.length
    }
}

fun probe(): String {
    val shelf = Shelf()
    val more = listOf("c", "d")
    val suffix = "!"
    shelf.items += "a"
    shelf.items += listOf("b")
    shelf.items += more
    shelf.items -= "c"
    shelf.items -= listOf("d", "z")
    shelf.tags += "x"
    shelf.tags += setOf("x", "y")
    shelf.tags -= "x"
    shelf.counts += "k" to 1
    shelf.counts += mapOf("j" to 2)
    shelf.counts += listOf("i" to 3)
    shelf.counts -= "k"
    shelf.label += suffix
    shelf.label += 5
    shelf.stock("e")
    return listOf(shelf.items, shelf.tags, shelf.counts, shelf.label, shelf.writes).joinToString("|")
}
