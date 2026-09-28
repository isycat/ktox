package conformance.languageshapes7.parameterdefaultsonereadinganotherparameteralistliteralsskip

fun mk(a: Int, b: Int = a * 2): Int = a + b

fun total(a: Int, xs: List<Int> = listOf(1, 2)): Int = a + xs.sum()

fun greet(name: String, punctuation: String = "!", times: Int = 2): String = (name + punctuation).repeat(times)

fun probe(): String =
    "" + mk(3) + mk(3, 1) + "|" + total(0) + total(1, listOf(5)) + "|" + greet("a") + greet("b", "?") + greet("c", times = 1)
