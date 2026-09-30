package conformance.statementlet.astatementletistheifitmeans

class Tally {
    var total = 0
    var log = ""
    var held: Int? = null
    var count = 0

    fun add(x: Int?) {
        x?.let { total += it }
    }

    fun note(word: String?) {
        word?.let { log += it }
        word?.also { count += 1 }
    }

    fun fromProperty() {
        held?.let { total += it * 10 }
    }

    fun shadowed(x: Int?) {
        x?.let {
            val x = it * 2
            total += x
        }
    }

    fun mutated() {
        var v: Int? = 5
        v?.let {
            v = null
            total += it
        }
        total += v ?: 100
    }

    fun nested(
        a: Int?,
        b: Int?,
    ) {
        a?.let { outer ->
            b?.let { total += outer * it }
        }
    }

    fun inner(xs: List<Int>?) {
        xs?.let { xs.forEach { total += it } }
    }

    fun found(words: List<String>) {
        words.firstOrNull { it.length > 2 }?.let { log += "[" + it + "]" }
    }

    fun chained(x: Int?): Int {
        x?.let { it + 1 }?.let { total += it }
        return total
    }
}

fun probe(): String {
    val t = Tally()
    t.add(3)
    t.add(null)
    t.note("a")
    t.note(null)
    t.note("b")
    t.held = 2
    t.fromProperty()
    t.held = null
    t.fromProperty()
    t.shadowed(4)
    t.mutated()
    t.nested(2, 3)
    t.nested(null, 3)
    t.inner(listOf(1, 2))
    t.inner(null)
    t.found(listOf("a", "bcd", "efgh"))
    t.chained(9)
    t.chained(null)
    return "" + t.total + "|" + t.log + "|" + t.count
}
