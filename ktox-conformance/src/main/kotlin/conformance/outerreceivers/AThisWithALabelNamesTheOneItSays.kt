package conformance.outerreceivers.athiswithalabelnamestheoneitsays

class A(
    val label: String,
) {
    var n = 0

    fun hi(k: Int) = label + k

    fun viaClass(b: B): String = b.run { other + this@A.label + this@A.hi(1) + ext() }

    fun stored(b: B): String = b.run { fn(2) + other }

    val fn: (Int) -> String = { "f" + it }

    fun self(b: B): A = with(b) { this@A }
}

fun A.ext(): String = "x" + label

class B(
    val other: String,
)

fun A.both(b: B): String = b.run { this@both.label + this@both.hi(3) + other }

fun probe(): String {
    val a = A("a")
    val b = B("b")
    val r = a.run outer@{ b.run { this@outer.label + this@outer.hi(4) + this.other } }
    a.apply first@{
        b.apply {
            n = n + 2
            n += 3
            this@first.n++
            n++
        }
    }
    return a.viaClass(b) + "|" + a.stored(b) + "|" + a.self(b).label + "|" + a.both(b) + "|" + r + "|" + a.n
}
