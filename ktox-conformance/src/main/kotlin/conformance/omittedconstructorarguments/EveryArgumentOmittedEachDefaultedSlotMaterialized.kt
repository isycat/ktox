package conformance.omittedconstructorarguments.everyargumentomittedeachdefaultedslotmaterialized

class C(val base: Int = 10) {
    fun f(n: Int): Int = base + n
}

class P(val x: Int = 1, val y: String = "s")

fun take(c: C, n: Int): Int = c.f(n)

fun probe(): String {
    val z = C()
    val a = take(C(), 1)
    val b = C().f(2)
    val held: (C, Int) -> Int = { c, n -> c.f(n) }
    val d = held(C(), 3)
    val p = P()
    val q = P(5)
    val r = P(y = "t")
    return "${z.base}|${a}|${b}|${d}|${p.x}${p.y}|${q.x}${q.y}|${r.x}${r.y}"
}
