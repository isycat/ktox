package conformance.compoundoperators.atoplevelorobjectpropertywithasettertakeswhattheoperatoranswers

// A compound assignment to a top-level property or an object's property with a setter of its own assigns what the
// operator answers and runs the setter once.
var writes = 0

var journal: List<String> = emptyList()
    set(value) {
        field = value
        writes += 1
    }

var heading: String = "log"
    set(value) {
        field = value
        writes += 1
    }

object Ledger {
    var entries: Map<String, Int> = emptyMap()
        set(value) {
            field = value
            writes += 1
        }
    var marks: Set<Char> = emptySet()
        set(value) {
            field = value
            writes += 1
        }

    fun book(name: String) {
        entries += name to name.length
        marks += name.first()
    }
}

fun probe(): String {
    val more = listOf("b", "c")
    journal += "a"
    journal += more
    journal -= "b"
    heading += ':'
    heading += 1.5
    Ledger.entries += "x" to 1
    Ledger.entries += mapOf("y" to 2)
    Ledger.entries -= "x"
    Ledger.marks += 'q'
    Ledger.book("zed")
    return listOf(journal, heading, Ledger.entries, Ledger.marks, writes).joinToString("|")
}
