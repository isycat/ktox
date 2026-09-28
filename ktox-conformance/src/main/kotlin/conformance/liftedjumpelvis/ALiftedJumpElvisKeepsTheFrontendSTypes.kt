package conformance.liftedjumpelvis.aliftedjumpelviskeepsthefrontendstypes

var calls = 0

fun f(x: Int?): Int? {
    calls++
    return x
}

fun g(n: Int): String = "g" + n

fun lifted(x: Int?): String {
    calls = 0
    return g(f(x) ?: return "E/" + calls)
}

fun probe(): String = lifted(5) + "|" + lifted(null)
