package conformance.languageshapes8.funinterfacessamlambdasagenericfuninterfacevarargsofthemcomp

fun interface Transformer {
    fun apply(x: Int): Int
}

fun interface Check<T> {
    fun test(value: T): Boolean
}

fun runAll(x: Int, vararg ts: Transformer): Int = ts.fold(x) { acc, t -> t.apply(acc) }

fun probe(): String {
    val double = Transformer { it * 2 }
    val inc = Transformer { x -> x + 1 }
    val r = runAll(3, double, inc, double)
    val isEven = Check<Int> { it % 2 == 0 }
    val evens = (1..6).filter { isEven.test(it) }
    val composed = Transformer { double.apply(inc.apply(it)) }
    val obj =
        object : Transformer {
            override fun apply(x: Int): Int = x - 1
        }
    return "" + r + evens + composed.apply(4) + obj.apply(10) + listOf(double, inc).map { it.apply(10) }
}
