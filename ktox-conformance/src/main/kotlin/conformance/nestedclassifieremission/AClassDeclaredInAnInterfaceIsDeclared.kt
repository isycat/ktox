package conformance.nestedclassifieremission.aclassdeclaredinaninterfaceisdeclared

interface Contract {
    fun describe(): String

    class Impl(val v: Int) : Contract {
        override fun describe(): String = "impl" + v
    }

    object Default : Contract {
        override fun describe(): String = "default"
    }

    interface Marked {
        fun mark(): String = "marked"
    }
}

class Both(val tag: String) : Contract, Contract.Marked {
    override fun describe(): String = tag + mark()
}

@JvmInline
value class Wrapped(val raw: Int) {
    class Step(val by: Int) {
        fun from(wrapped: Wrapped): Int = wrapped.raw + by
    }
}

fun probe(): String {
    val made: Contract = Contract.Impl(3)
    return "" + Contract.Impl(2).v + "," + made.describe() + "," + Contract.Default.describe() + "," + Both("b").describe() + "," +
        (made is Contract.Impl) + "," + Wrapped.Step(2).from(Wrapped(5))
}
