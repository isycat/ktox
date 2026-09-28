package conformance.directlambdacall.alambdaandareferencecalledwheretheyarewritten

class C(val base: Int = 10) {
    fun f(n: Int): Int = base + n
}

fun probe(): String {
    val direct = { x: Int -> x + 1 }(3)
    val wrapped = ({ x: Int -> x * 2 })(4)
    val unbound = (C::f)(C(), 3)
    val invoked = C::f.invoke(C(20), 4)
    val c = C(30)
    val bound = (c::f)(5)
    val held: (C, Int) -> Int = C::f
    val viaHeld = held(C(40), 6)
    return "${direct}|${wrapped}|${unbound}|${invoked}|${bound}|${viaHeld}"
}
