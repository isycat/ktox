package conformance.languageshapes4.enumentrieswithbodiesanabstractmemberandentries

enum class Op(val symbol: String) {
    ADD("+") {
        override fun apply(a: Int, b: Int): Int = a + b
    },
    MUL("*") {
        override fun apply(a: Int, b: Int): Int = a * b
    };

    abstract fun apply(a: Int, b: Int): Int

    fun describe(a: Int, b: Int): String = "" + a + symbol + b + "=" + apply(a, b)
}

fun probe(): String = Op.ADD.describe(2, 3) + "|" + Op.MUL.describe(2, 3) + "|" + Op.entries.joinToString(",") { it.symbol } + "|" + Op.valueOf("MUL").apply(4, 5)
