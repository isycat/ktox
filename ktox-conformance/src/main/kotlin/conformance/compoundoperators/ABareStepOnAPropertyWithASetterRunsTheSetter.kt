package conformance.compoundoperators.abaresteponapropertywithasetterrunsthesetter

// A step on a property with a setter of its own, written bare in its class, its companion or its object, runs the
// setter once and answers what Kotlin's step answers: the value before it for a postfix step, after it for a prefix.
class Counter {
    var writes = 0
    var count: Int = 0
        set(value) {
            field = value
            writes += 1
        }

    fun stepAll(): String {
        count++
        ++count
        val old = count++
        val new = ++count
        count--
        return "$old/$new/$count"
    }

    companion object {
        var log = ""
        var made = 0
            set(value) {
                field = value
                log += "m$value"
            }

        fun make(): Counter {
            made++
            return Counter()
        }
    }
}

object Tally {
    var hits = 0
    var total = 10
        set(value) {
            field = value
            hits += 1
        }

    fun bump(): Int {
        total--
        return total++
    }
}

fun probe(): String {
    val c = Counter.make()
    Counter.make()
    val steps = c.stepAll()
    val bumped = Tally.bump()
    return listOf(steps, c.count, c.writes, Counter.made, Counter.log, bumped, Tally.total, Tally.hits).joinToString("|")
}
