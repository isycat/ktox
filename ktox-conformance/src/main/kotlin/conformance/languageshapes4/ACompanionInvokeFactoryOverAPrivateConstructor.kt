package conformance.languageshapes4.acompanioninvokefactoryoveraprivateconstructor

class Money private constructor(val cents: Int) {
    companion object {
        operator fun invoke(euros: Int): Money = Money(euros * 100)

        fun zero(): Money = Money(0)
    }

    override fun toString(): String = "" + cents + "c"
}

fun probe(): String = "" + Money(3) + "|" + Money.zero() + "|" + Money(1).cents
