package conformance.enumdispatch.anentrybodyanswersaninterfacemember

interface Operation {
    fun apply(a: Int, b: Int): Int
}

enum class Op(val sign: String) : Operation {
    ADD("+") {
        override fun apply(a: Int, b: Int): Int = a + b
    },
    MUL("*") {
        override fun apply(a: Int, b: Int): Int = a * b
    },
}

fun run(operation: Operation): Int = operation.apply(3, 4)

fun probe(): String = Op.entries.joinToString(",") { it.sign + run(it) + ":" + it.apply(2, 5) }
