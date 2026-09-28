package conformance.emittercalleerule.anextensioninvokethroughalocalistheextensionsfreeface

class Voice2(val n: String)

operator fun Voice2.invoke(x: Int): String = "voice:" + n + ":" + x

class Member {
    operator fun invoke(x: Int): String = "member:" + x
}

fun probe(): String {
    val v = Voice2("a")
    val m = Member()
    val f: (Int) -> String = { "fn:" + it }
    return v(4) + " " + m(5) + " " + f(6)
}
