package conformance.objectliteralbody.anoverridetakingparametersreturnsitsvalue

interface Adder {
    fun add(a: Int, b: Int): Int
}

fun probe(): String {
    val g = object : Adder {
        override fun add(a: Int, b: Int): Int = a + b
    }
    return g.add(2, 3).toString()
}
