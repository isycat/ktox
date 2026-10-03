package conformance.compoundoperators.anumberorcharwithasettertakeswhattheoperatoranswers

// A compound assignment or a step on a number or a Char with a setter of its own stores what Kotlin's operator answers:
// an Int wraps and divides whole, a Long divides whole, a Double's remainder keeps its fraction, a Char moves by code.
class Gauge {
    var writes = 0
    var count: Int = 7
        set(value) {
            field = value
            writes += 1
        }
    var big: Long = 7L
        set(value) {
            field = value
            writes += 1
        }
    var ratio: Double = 7.5
        set(value) {
            field = value
            writes += 1
        }
    var initial: Char = 'a'
        set(value) {
            field = value
            writes += 1
        }

    fun bump() {
        count += Int.MAX_VALUE
        count += Int.MAX_VALUE
        initial += 1
        initial++
    }
}

fun probe(): String {
    val g = Gauge()
    g.count /= 2
    g.count %= 2
    g.count -= 3
    g.big /= 2L
    g.big *= 5L
    g.ratio %= 2.0
    g.ratio /= 2.0
    g.initial += 2
    g.initial--
    g.bump()
    return listOf(g.count, g.big, g.ratio, g.initial, g.writes).joinToString("|")
}
