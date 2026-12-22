package conformance.outerreceivers.ablockreadsthereceiveroftheblockaroundit

class A(
    val label: String,
) {
    var count = 0
}

class B(
    val other: String,
)

fun probe(): String {
    val a = A("a")
    val b = B("b")
    var out = ""
    a.apply {
        b.apply {
            out += label + other
            count += 1
        }
    }
    val r = with(a) { with(b) { label + other + count } }
    val s = a.run { b.let { label + it.other } }
    return out + r + s
}
