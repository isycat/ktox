package conformance.setteronlycompoundassign.abaremembercompoundwritereadsthefieldandrunsthesetter

class Graph {
    var writes: Int = 0

    var points: Int = 0
        set(value) {
            field = value
            writes += 1
        }

    fun spend() {
        points -= 1
    }
}

fun probe(): String {
    val g = Graph()
    g.points = 5
    g.spend()
    return "${g.points}/${g.writes}"
}
