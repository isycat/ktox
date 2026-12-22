package conformance.outerreceivers.anobjectoralocalfunctionreachesthereceiveraroundit

interface Named {
    fun name(): String
}

class A(
    val label: String,
) {
    fun hi(k: Int) = label + k
}

fun A.named(): Named =
    object : Named {
        override fun name(): String = hi(1) + label
    }

val A.shown: String
    get() = with(StringBuilder()) {
        append(label)
        append(hi(5))
        toString()
    }

fun A.localFun(): String {
    fun inner(n: Int): String = hi(n) + label + this.label
    return inner(6)
}

fun probe(): String {
    val a = A("a")
    val inLambda =
        a.run {
            object : Named {
                override fun name(): String = hi(2) + label
            }
        }
    val local =
        a.run {
            fun g(n: Int): String = hi(n) + label + this.label

            g(3)
        }
    return a.named().name() + "|" + inLambda.name() + "|" + local + "|" + a.shown + "|" + a.localFun()
}
