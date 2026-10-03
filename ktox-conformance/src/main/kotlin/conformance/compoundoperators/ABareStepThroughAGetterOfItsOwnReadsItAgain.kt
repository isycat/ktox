package conformance.compoundoperators.abarestepthroughagetterofitsownreadsitagain

// A step on a property with a getter and a setter of its own, written bare in its class, reads the property through
// its getter and stores it through its setter; a prefix step as a statement reads it once more, as Kotlin does.
class Gauge {
    var writes = 0
    var reads = 0
    var level: Int = 0
        get() {
            reads += 1
            return field
        }
        set(value) {
            field = value
            writes += 1
        }

    fun step(): String {
        ++level
        level++
        val seen = reads
        return "$seen/$writes/$level"
    }
}

fun probe(): String = Gauge().step()
