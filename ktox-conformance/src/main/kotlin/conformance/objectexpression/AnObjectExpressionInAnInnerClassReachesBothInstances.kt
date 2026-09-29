package conformance.objectexpression.anobjectexpressioninaninnerclassreachesbothinstances

interface Reader {
    fun read(): String
}

class Outer(val name: String) {
    var reads = 0

    fun hit(): Int {
        reads += 1
        return reads
    }

    inner class Inner(val tag: String) {
        var seen = 0

        fun reader(): Reader =
            object : Reader {
                override fun read(): String {
                    seen += 1
                    val hits = hit()
                    return name + ":" + tag + ":" + seen + ":" + hits + ":" + this@Outer.reads + ":" + this@Inner.seen
                }
            }
    }
}

fun probe(): String {
    val outer = Outer("o")
    val reader = outer.Inner("i").reader()
    return reader.read() + "," + reader.read() + "," + outer.reads
}
