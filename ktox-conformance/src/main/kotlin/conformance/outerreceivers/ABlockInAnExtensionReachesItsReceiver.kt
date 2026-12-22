package conformance.outerreceivers.ablockinanextensionreachesitsreceiver

class A(
    val label: String,
) {
    fun hi(n: Int) = label + n
}

class B(
    val other: String,
)

fun A.both(b: B): String = b.run { hi(1) + label + other }

fun probe(): String = A("a").both(B("b"))
