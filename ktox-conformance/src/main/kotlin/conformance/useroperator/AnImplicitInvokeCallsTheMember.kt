package conformance.useroperator.animplicitinvokecallsthemember

class Doubler {
    operator fun invoke(n: Int): Int = n * 2
}

fun probe(): String {
    val d = Doubler()
    return "" + d(3) + d.invoke(4)
}
