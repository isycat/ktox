package conformance.outerreceivers.ablockcallsamemberoftheblockaroundit

class A(
    val label: String,
) {
    fun hello(n: Int): String = label + n
}

class B(
    val other: String,
)

fun probe(): String {
    val a = A("a")
    val b = B("b")
    val r = with(a) { with(b) { hello(1) + other } }
    val s = a.run { b.run { hello(2) + this@run.other } }
    return r + s
}
