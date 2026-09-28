package conformance.memberoverloadfaces.anoverridewithrootsofdifferentemittednamesanswerstoeveryroot

interface A {
    fun f(x: Int): String

    fun f(s: String): String
}

interface B {
    fun f(x: Int): String
}

class C : A, B {
    override fun f(x: Int): String = "int:" + x

    override fun f(s: String): String = "str:" + s
}

fun probe(): String {
    val a: A = C()
    val b: B = C()
    val c = C()
    return a.f(1) + " " + a.f("x") + " " + b.f(2) + " " + c.f(3) + " " + c.f("y")
}
